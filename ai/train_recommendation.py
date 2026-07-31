import argparse
import csv
import json
import os
from collections import defaultdict
from typing import Dict, List, Tuple

import torch
import torch.nn as nn
import numpy as np
from torch.utils.data import Dataset, DataLoader
from transformers import AutoTokenizer, BertModel


class WideDeepMLP(nn.Module):
    def __init__(self, input_dim: int = 768):
        super().__init__()
        # Wide 路径：广义线性模型，直接记忆原始特征的共现模式
        self.wide = nn.Linear(input_dim, 1)
        # Deep 路径：多层 MLP 学习高阶特征交叉（命名保持兼容旧 checkpoint）
        self.net = nn.Sequential(
            nn.Linear(input_dim, 256),
            nn.ReLU(),
            nn.Dropout(0.2),
            nn.Linear(256, 64),
            nn.ReLU(),
            nn.Dropout(0.2),
            nn.Linear(64, 1),
        )

    def forward(self, x):
        # Wide（记忆）+ Deep（泛化），输出 raw logit
        return self.wide(x) + self.net(x)


class EmbeddingDataset(Dataset):
    def __init__(self, embeddings: np.ndarray, labels: List[int]):
        self.X = torch.tensor(embeddings, dtype=torch.float32)
        self.y = torch.tensor(labels, dtype=torch.float32)

    def __len__(self):
        return len(self.y)

    def __getitem__(self, idx):
        return self.X[idx], self.y[idx]


def read_events_csv(path: str) -> List[Tuple[str, int, str]]:
    rows = []
    with open(path, "r", encoding="utf-8") as f:
        reader = csv.DictReader(f)
        for r in reader:
            rows.append((r["user_id"], int(r["article_id"]), r["event_type"]))
    return rows


def read_articles_jsonl(path: str) -> Dict[int, dict]:
    m = {}
    with open(path, "r", encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if not line:
                continue
            obj = json.loads(line)
            m[int(obj["id"])] = obj
    return m


def build_cf_neighbors(user_items: Dict[str, List[int]], topk: int = 50) -> Dict[str, List[Tuple[str, float]]]:
    item_users: Dict[int, List[str]] = defaultdict(list)
    for u, items in user_items.items():
        for it in set(items):
            item_users[it].append(u)

    neighbors: Dict[str, List[Tuple[str, float]]] = {}
    items = list(item_users.keys())
    for i in items:
        users_i = set(item_users[i])
        scores = []
        for j in items:
            if j == i:
                continue
            inter = len(users_i & set(item_users[j]))
            union = len(users_i | set(item_users[j]))
            if inter == 0:
                continue
            scores.append((str(j), inter / union))
        scores.sort(key=lambda x: x[1], reverse=True)
        neighbors[str(i)] = scores[:topk]
    return neighbors


@torch.no_grad()
def embed_texts(model_name: str, texts: List[str], batch_size: int = 8) -> np.ndarray:
    tok = AutoTokenizer.from_pretrained(model_name, use_fast=True)
    mdl = BertModel.from_pretrained(model_name)
    mdl.eval()
    embs = []
    for i in range(0, len(texts), batch_size):
        batch = texts[i: i + batch_size]
        enc = tok(batch, padding=True, truncation=True, max_length=256, return_tensors="pt")
        out = mdl(**enc).last_hidden_state
        mask = enc["attention_mask"].unsqueeze(-1)
        summed = (out * mask).sum(dim=1) / mask.sum(dim=1).clamp(min=1e-6)
        embs.append(summed.cpu().numpy())
    return np.concatenate(embs, axis=0)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--events_csv", required=True)
    ap.add_argument("--articles_jsonl", required=True)
    ap.add_argument("--bert_model", default="hfl/chinese-bert-wwm-ext")
    ap.add_argument("--out_dir", required=True)
    ap.add_argument("--epochs", type=int, default=20)
    ap.add_argument("--batch", type=int, default=32)
    ap.add_argument("--lr", type=float, default=1e-3)
    args = ap.parse_args()

    os.makedirs(args.out_dir, exist_ok=True)

    events = read_events_csv(args.events_csv)
    articles = read_articles_jsonl(args.articles_jsonl)
    if not events or not articles:
        raise SystemExit("empty inputs")

    user_items: Dict[str, List[int]] = defaultdict(list)
    pos_pairs = set()
    for u, aid, et in events:
        user_items[u].append(aid)
        if et.upper() == "CLICK":
            pos_pairs.add((u, aid))

    ids = sorted(articles.keys())
    id2row = {i: k for k, i in enumerate(ids)}
    texts = [articles[i]["title"] + "\n" + articles[i]["content"] for i in ids]

    # Step 1: precompute BERT-wwm embeddings (frozen, inference-only)
    print("Generating BERT-wwm embeddings...", flush=True)
    E = embed_texts(args.bert_model, texts, batch_size=8)
    vec_map = {str(i): E[id2row[i]].tolist() for i in ids}
    with open(os.path.join(args.out_dir, "item_vectors.json"), "w", encoding="utf-8") as f:
        json.dump(vec_map, f, ensure_ascii=False)

    cf = build_cf_neighbors(user_items, topk=50)
    with open(os.path.join(args.out_dir, "cf_neighbors.json"), "w", encoding="utf-8") as f:
        json.dump(cf, f, ensure_ascii=False)

    # Step 2: build training pairs
    X = []
    y = []
    all_items_set = set(ids)
    rng = np.random.default_rng(42)
    for u, aid in sorted(pos_pairs):
        ui = set(user_items[u])
        xi = E[id2row[aid]]
        X.append(xi)
        y.append(1)
        candidates = list(all_items_set - ui)
        if len(candidates) < 5:
            continue
        negs = rng.choice(candidates, size=min(5, len(candidates)), replace=False)
        for neg in negs:
            xn = E[id2row[int(neg)]]
            X.append(xn)
            y.append(0)

    X = np.stack(X, axis=0)
    y = np.array(y, dtype=np.int64)

    # Step 3: train MLP on frozen embeddings (fast, ~seconds on CPU)
    device = torch.device("cuda" if torch.cuda.is_available() else "cpu")
    ds = EmbeddingDataset(X, y)
    loader = DataLoader(ds, batch_size=args.batch, shuffle=True)
    mlp = WideDeepMLP(X.shape[1]).to(device)
    optimizer = torch.optim.AdamW(mlp.parameters(), lr=args.lr)
    criterion = nn.BCEWithLogitsLoss()

    mlp.train()
    for epoch in range(args.epochs):
        total_loss = 0.0
        for Xb, yb in loader:
            Xb, yb = Xb.to(device), yb.to(device)
            optimizer.zero_grad()
            logits = mlp(Xb).squeeze(-1)
            loss = criterion(logits, yb)
            loss.backward()
            optimizer.step()
            total_loss += loss.item()
        print(f"Epoch {epoch+1}/{args.epochs}  loss={total_loss/len(loader):.4f}", flush=True)

    torch.save(mlp.state_dict(), os.path.join(args.out_dir, "wd_mlp.pt"))

    meta = {"bert_model": args.bert_model, "dim": int(E.shape[1]), "mlp_input_dim": 768}
    with open(os.path.join(args.out_dir, "rec_meta.json"), "w", encoding="utf-8") as f:
        json.dump(meta, f, ensure_ascii=False, indent=2)


if __name__ == "__main__":
    main()
