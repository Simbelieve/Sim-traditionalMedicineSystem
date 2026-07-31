import argparse
import json
import os
import sys

import torch
import torch.nn as nn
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


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--model", required=True, help="Model directory")
    args = ap.parse_args()

    model_dir = args.model

    with open(os.path.join(model_dir, "train_meta.json"), "r", encoding="utf-8") as f:
        meta = json.load(f)
    with open(os.path.join(model_dir, "id2syndrome.json"), "r", encoding="utf-8") as f:
        id2syndrome = json.load(f)

    tokenizer = AutoTokenizer.from_pretrained(model_dir, use_fast=True)
    model = BertCnnClassifier(meta["model_name"], meta["num_classes"])
    state = torch.load(os.path.join(model_dir, "syndrome_classifier.pt"), map_location="cpu", weights_only=True)
    model.load_state_dict(state, strict=False)
    model.eval()

    raw = sys.stdin.buffer.read().decode("utf-8")
    payload = json.loads(raw)
    symptoms = payload.get("symptoms", [])
    top_k = payload.get("top_k", 5)

    if not symptoms:
        sys.stdout.buffer.write((json.dumps({"syndromes": []}, ensure_ascii=True) + "\n").encode("utf-8"))
        return

    text = "，".join(symptoms)
    inputs = tokenizer(text, return_tensors="pt", truncation=True, max_length=64)
    with torch.no_grad():
        logits = model(inputs["input_ids"], inputs["attention_mask"])
    probs = torch.sigmoid(logits).squeeze(0)

    top_indices = probs.topk(min(top_k, len(probs))).indices.tolist()
    results = []
    for idx in top_indices:
        results.append({
            "syndrome": id2syndrome[str(idx)],
            "confidence": round(float(probs[idx]), 4)
        })

    output = json.dumps({"syndromes": results}, ensure_ascii=False) + "\n"
    sys.stdout.buffer.write(output.encode("utf-8"))


if __name__ == "__main__":
    main()
