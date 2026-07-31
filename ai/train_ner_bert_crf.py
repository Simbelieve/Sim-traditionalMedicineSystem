import argparse
import json
import os
from dataclasses import dataclass
from typing import Dict, List, Tuple

import torch
import torch.nn as nn
from torch.utils.data import Dataset
from torchcrf import CRF
from transformers import AutoTokenizer, BertModel, TrainingArguments, Trainer
from peft import LoraConfig, get_peft_model, TaskType


def read_jsonl(path: str) -> List[dict]:
    rows = []
    with open(path, "r", encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if not line:
                continue
            rows.append(json.loads(line))
    return rows


def build_label_set(rows: List[dict]) -> Dict[str, int]:
    labels = set()
    for r in rows:
        for t in r["labels"]:
            labels.add(str(t))
    # stable order: O first, then sorted
    sorted_labels = ["O"] + sorted([x for x in labels if x != "O"])
    return {lab: i for i, lab in enumerate(sorted_labels)}


class NerJsonlDataset(Dataset):
    def __init__(self, rows: List[dict], tokenizer, label2id: Dict[str, int], max_len: int):
        self.rows = rows
        self.tokenizer = tokenizer
        self.label2id = label2id
        self.max_len = max_len

    def __len__(self):
        return len(self.rows)

    def __getitem__(self, idx: int):
        r = self.rows[idx]
        tokens: List[str] = r["tokens"]
        labels: List[str] = r["labels"]
        if len(tokens) != len(labels):
            raise ValueError("tokens/labels length mismatch")

        # encode tokens is_split_into_words=True keeps alignment via word_ids
        enc = self.tokenizer(
            tokens,
            is_split_into_words=True,
            truncation=True,
            max_length=self.max_len,
            padding=False,
            return_tensors="pt",
        )

        word_ids = enc.word_ids(batch_index=0)
        label_ids = []
        prev_word_id = None
        for wid in word_ids:
            if wid is None:
                label_ids.append(-100)
            elif wid != prev_word_id:
                label_ids.append(self.label2id[labels[wid]])
            else:
                # subword continuation: mask out (standard for HF token classification)
                label_ids.append(-100)
            prev_word_id = wid

        item = {k: v.squeeze(0) for k, v in enc.items()}
        item["labels"] = torch.tensor(label_ids, dtype=torch.long)
        return item


@dataclass
class Collator:
    pad_token_id: int

    def __call__(self, features: List[dict]) -> dict:
        max_len = max(f["input_ids"].shape[0] for f in features)
        batch_input_ids = []
        batch_attention = []
        batch_labels = []
        for f in features:
            cur = f["input_ids"].shape[0]
            pad_len = max_len - cur
            input_ids = torch.cat([f["input_ids"], torch.full((pad_len,), self.pad_token_id, dtype=torch.long)], dim=0)
            attention = torch.cat([f["attention_mask"], torch.zeros(pad_len, dtype=torch.long)], dim=0)
            labels = torch.cat([f["labels"], torch.full((pad_len,), -100, dtype=torch.long)], dim=0)
            batch_input_ids.append(input_ids)
            batch_attention.append(attention)
            batch_labels.append(labels)

        return {
            "input_ids": torch.stack(batch_input_ids, dim=0),
            "attention_mask": torch.stack(batch_attention, dim=0),
            "labels": torch.stack(batch_labels, dim=0),
        }


class BertCrfNer(nn.Module):
    def __init__(self, model_name: str, num_labels: int, id2label: Dict[int, str], lora_r: int, lora_alpha: int, lora_dropout: float):
        super().__init__()
        self.bert = BertModel.from_pretrained(model_name)
        self.dropout = nn.Dropout(0.1)
        self.proj = nn.Linear(self.bert.config.hidden_size, num_labels)
        self.crf = CRF(num_tags=num_labels, batch_first=True)

        peft_cfg = LoraConfig(
            task_type=TaskType.FEATURE_EXTRACTION,
            r=lora_r,
            lora_alpha=lora_alpha,
            lora_dropout=lora_dropout,
            bias="none",
            target_modules=["query", "value"],
        )
        self.bert = get_peft_model(self.bert, peft_cfg)

        self.num_labels = num_labels
        self.id2label = id2label

    def forward(self, input_ids, attention_mask, labels=None):
        out = self.bert(input_ids=input_ids, attention_mask=attention_mask)
        x = self.dropout(out.last_hidden_state)
        emissions = self.proj(x)  # [B,T,C]

        mask = attention_mask.bool()
        if labels is not None:
            crf_tags = labels.clone()
            crf_tags[labels == -100] = 0
            loss = -self.crf(emissions, crf_tags, mask=mask, reduction="mean")
            return loss, emissions
        return emissions


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--train", required=True, help="Train JSONL path (tokens+labels+BIO)")
    ap.add_argument("--eval", required=False, help="Eval JSONL path")
    ap.add_argument("--model_name", default="hfl/chinese-bert-wwm-ext")
    ap.add_argument("--out_dir", required=True)
    ap.add_argument("--epochs", type=int, default=3)
    ap.add_argument("--batch", type=int, default=8)
    ap.add_argument("--lr", type=float, default=3e-5)
    ap.add_argument("--max_len", type=int, default=256)
    ap.add_argument("--lora_r", type=int, default=8)
    ap.add_argument("--lora_alpha", type=int, default=16)
    ap.add_argument("--lora_dropout", type=float, default=0.05)
    args = ap.parse_args()

    os.makedirs(args.out_dir, exist_ok=True)

    train_rows = read_jsonl(args.train)
    if len(train_rows) == 0:
        raise SystemExit("train file is empty")

    label2id = build_label_set(train_rows)
    id2label = {i: l for l, i in label2id.items()}

    tokenizer = AutoTokenizer.from_pretrained(args.model_name, use_fast=True)
    train_ds = NerJsonlDataset(train_rows, tokenizer, label2id, args.max_len)

    eval_ds = None
    if args.eval:
        eval_rows = read_jsonl(args.eval)
        eval_ds = NerJsonlDataset(eval_rows, tokenizer, label2id, args.max_len)

    collator = Collator(pad_token_id=tokenizer.pad_token_id)

    torch_model = BertCrfNer(
        model_name=args.model_name,
        num_labels=len(label2id),
        id2label=id2label,
        lora_r=args.lora_r,
        lora_alpha=args.lora_alpha,
        lora_dropout=args.lora_dropout,
    )

    class CRFTrainer(Trainer):
        def compute_loss(self, model, inputs, return_outputs=False, **kwargs):
            labels = inputs.pop("labels")
            loss, emissions = model(**inputs, labels=labels)
            return (loss, {"emissions": emissions}) if return_outputs else loss

    training_args = TrainingArguments(
        output_dir=args.out_dir,
        learning_rate=args.lr,
        per_device_train_batch_size=args.batch,
        per_device_eval_batch_size=args.batch,
        num_train_epochs=args.epochs,
        logging_steps=20,
        save_strategy="no",
        report_to=[],
    )

    trainer = CRFTrainer(
        model=torch_model,
        args=training_args,
        train_dataset=train_ds,
        eval_dataset=eval_ds,
        data_collator=collator,
    )

    trainer.train()

    # save artifacts for Java inference bridge
    torch.save(torch_model.state_dict(), os.path.join(args.out_dir, "ner_crf.pt"))
    tokenizer.save_pretrained(args.out_dir)
    with open(os.path.join(args.out_dir, "label2id.json"), "w", encoding="utf-8") as f:
        json.dump(label2id, f, ensure_ascii=False, indent=2)
    meta = {
        "model_name": args.model_name,
        "num_labels": len(label2id),
    }
    with open(os.path.join(args.out_dir, "train_meta.json"), "w", encoding="utf-8") as f:
        json.dump(meta, f, ensure_ascii=False, indent=2)

    # optional torch.save of bert config
    torch_model.bert.config.save_pretrained(args.out_dir)


if __name__ == "__main__":
    main()
