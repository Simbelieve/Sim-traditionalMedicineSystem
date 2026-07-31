import argparse
import json
import os
import csv
import sys
from collections import defaultdict

import torch
import torch.nn as nn
import numpy as np
from torch.utils.data import Dataset
from transformers import AutoTokenizer, BertModel


class BertCnnClassifier(nn.Module):
    def __init__(self, model_name, num_classes, kernel_sizes=(3, 4, 5), num_filters=128):
        super().__init__()
        self.bert = BertModel.from_pretrained(model_name)
        self.dropout = nn.Dropout(0.2)
        self.convs = nn.ModuleList([
            nn.Conv1d(in_channels=self.bert.config.hidden_size, out_channels=num_filters, kernel_size=k, padding=k // 2)
            for k in kernel_sizes
        ])
        self.fc = nn.Linear(len(kernel_sizes) * num_filters, num_classes)

    def forward(self, input_ids, attention_mask):
        out = self.bert(input_ids=input_ids, attention_mask=attention_mask)
        x = out.last_hidden_state.permute(0, 2, 1)
        conv_outs = []
        for conv in self.convs:
            h = torch.relu(conv(x))
            h = h.max(dim=-1).values
            conv_outs.append(h)
        x = torch.cat(conv_outs, dim=-1)
        x = self.dropout(x)
        return self.fc(x)


class SyndromeDataset(Dataset):
    def __init__(self, symptoms, labels, tokenizer, max_len=64):
        self.symptoms = symptoms
        self.labels = labels
        self.tokenizer = tokenizer
        self.max_len = max_len

    def __len__(self):
        return len(self.symptoms)

    def __getitem__(self, idx):
        enc = self.tokenizer(
            self.symptoms[idx], truncation=True, max_length=self.max_len,
            padding='max_length', return_tensors='pt'
        )
        return {
            'input_ids': enc['input_ids'].squeeze(0),
            'attention_mask': enc['attention_mask'].squeeze(0),
            'labels': torch.tensor(self.labels[idx], dtype=torch.float),
        }


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--quadruples_csv", required=True)
    ap.add_argument("--model_name", default="hfl/chinese-bert-wwm-ext")
    ap.add_argument("--out_dir", required=True)
    ap.add_argument("--epochs", type=int, default=20)
    ap.add_argument("--batch", type=int, default=16)
    ap.add_argument("--lr", type=float, default=2e-5)
    args = ap.parse_args()

    os.makedirs(args.out_dir, exist_ok=True)

    rows = list(csv.DictReader(open(args.quadruples_csv, 'r', encoding='utf-8')))
    symptom_to_syndromes = defaultdict(set)
    for r in rows:
        symptom_to_syndromes[r['symptom'].strip()].add(r['syndrome'].strip())

    all_syndromes = sorted(set().union(*symptom_to_syndromes.values()))
    syndrome2id = {s: i for i, s in enumerate(all_syndromes)}
    id2syndrome = {i: s for s, i in syndrome2id.items()}

    symptoms = []
    labels = []
    for symptom, syns in symptom_to_syndromes.items():
        symptoms.append(symptom)
        label = [0] * len(all_syndromes)
        for s in syns:
            label[syndrome2id[s]] = 1
        labels.append(label)

    n = len(symptoms)
    split = int(n * 0.8)
    indices = np.random.RandomState(42).permutation(n)
    train_idx = indices[:split]
    val_idx = indices[split:]

    tokenizer = AutoTokenizer.from_pretrained(args.model_name, use_fast=True)
    train_ds = SyndromeDataset([symptoms[i] for i in train_idx], [labels[i] for i in train_idx], tokenizer)
    val_ds = SyndromeDataset([symptoms[i] for i in val_idx], [labels[i] for i in val_idx], tokenizer)

    device = torch.device('cuda' if torch.cuda.is_available() else 'cpu')
    model = BertCnnClassifier(args.model_name, len(all_syndromes)).to(device)
    optimizer = torch.optim.AdamW(model.parameters(), lr=args.lr)
    criterion = nn.BCEWithLogitsLoss()

    train_loader = torch.utils.data.DataLoader(train_ds, batch_size=args.batch, shuffle=True)
    val_loader = torch.utils.data.DataLoader(val_ds, batch_size=args.batch)

    best_f1 = 0.0
    for epoch in range(args.epochs):
        model.train()
        total_loss = 0
        for batch in train_loader:
            ids = batch['input_ids'].to(device)
            mask = batch['attention_mask'].to(device)
            lbl = batch['labels'].to(device)
            optimizer.zero_grad()
            out = model(ids, mask)
            loss = criterion(out, lbl)
            loss.backward()
            torch.nn.utils.clip_grad_norm_(model.parameters(), 1.0)
            optimizer.step()
            total_loss += loss.item()

        model.eval()
        all_preds, all_true = [], []
        with torch.no_grad():
            for batch in val_loader:
                ids = batch['input_ids'].to(device)
                mask = batch['attention_mask'].to(device)
                lbl = batch['labels'].to(device)
                out = model(ids, mask)
                preds = (torch.sigmoid(out) > 0.5).int()
                all_preds.append(preds.cpu())
                all_true.append(lbl.cpu())

        preds = torch.cat(all_preds)
        true = torch.cat(all_true)
        tp = (preds * true).sum().item()
        fp = (preds * (1 - true)).sum().item()
        fn = ((1 - preds) * true).sum().item()
        p = tp / (tp + fp) if (tp + fp) > 0 else 0
        r = tp / (tp + fn) if (tp + fn) > 0 else 0
        f1 = 2 * p * r / (p + r) if (p + r) > 0 else 0

        print(f"Epoch {epoch+1}/{args.epochs}  loss={total_loss/len(train_loader):.4f}  val P={p:.3f} R={r:.3f} F1={f1:.3f}", file=sys.stderr)

        if f1 > best_f1:
            best_f1 = f1
            torch.save(model.state_dict(), os.path.join(args.out_dir, "syndrome_classifier.pt"))
            tokenizer.save_pretrained(args.out_dir)
            with open(os.path.join(args.out_dir, "syndrome2id.json"), "w", encoding="utf-8") as f:
                json.dump(syndrome2id, f, ensure_ascii=False, indent=2)
            with open(os.path.join(args.out_dir, "id2syndrome.json"), "w", encoding="utf-8") as f:
                json.dump(id2syndrome, f, ensure_ascii=False, indent=2)
            meta = {"model_name": args.model_name, "num_classes": len(all_syndromes), "best_val_f1": best_f1}
            with open(os.path.join(args.out_dir, "train_meta.json"), "w", encoding="utf-8") as f:
                json.dump(meta, f, ensure_ascii=False, indent=2)

    print(f"\nBest val F1: {best_f1:.3f}", file=sys.stderr)


if __name__ == "__main__":
    main()
