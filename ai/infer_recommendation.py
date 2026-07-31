import json
import sys
import os
from typing import Dict, List

import numpy as np
import torch
import torch.nn as nn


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


def main():
    import argparse
    ap = argparse.ArgumentParser()
    ap.add_argument("--model", required=True)
    args, _ = ap.parse_known_args()

    model_dir = args.model
    with open(f"{model_dir}/cf_neighbors.json", "r", encoding="utf-8") as f:
        cf: Dict[str, List[List]] = json.load(f)
    with open(f"{model_dir}/item_vectors.json", "r", encoding="utf-8") as f:
        vectors: Dict[str, List[float]] = json.load(f)

    mlp = WideDeepMLP(input_dim=768)
    state = torch.load(os.path.join(model_dir, "wd_mlp.pt"), map_location="cpu", weights_only=True)
    mlp.load_state_dict(state, strict=False)
    mlp.eval()

    req = json.loads(sys.stdin.read())
    user_hist = [str(x) for x in req.get("history_article_ids", [])]
    candidates = [str(x) for x in req.get("candidate_article_ids", [])]

    def cf_score(candidate: str) -> float:
        best = 0.0
        for h in user_hist:
            for nb, s in cf.get(h, []):
                if nb == candidate:
                    best = max(best, float(s))
        return best

    out = []
    for c in candidates:
        v = torch.tensor(vectors[c], dtype=torch.float32).unsqueeze(0)
        with torch.no_grad():
            logit = mlp(v).squeeze(0).item()
        p = float(torch.sigmoid(torch.tensor(logit)).item())
        s = p + 0.75 * cf_score(c)
        out.append((c, s, p, cf_score(c)))

    out.sort(key=lambda x: x[1], reverse=True)
    print(json.dumps({"ranked": [{"articleId": int(x[0]), "score": x[1], "wideDeep": x[2], "cf": x[3]} for x in out]}, ensure_ascii=False))


if __name__ == "__main__":
    main()
