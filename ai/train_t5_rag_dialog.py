import argparse
import json
import os
from dataclasses import dataclass
from typing import Dict, List, Optional

import torch
from datasets import Dataset
from peft import LoraConfig, TaskType, get_peft_model
from transformers import AutoModelForSeq2SeqLM, AutoTokenizer, DataCollatorForSeq2Seq, Seq2SeqTrainer, Seq2SeqTrainingArguments


def read_jsonl(path: str) -> List[dict]:
    rows = []
    with open(path, "r", encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if not line:
                continue
            rows.append(json.loads(line))
    return rows


@dataclass
class Row:
    prompt: str
    target: str


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--train", required=True, help="JSONL with fields: prompt(dict/json), target(str/json object with question)")
    ap.add_argument("--base_model", default="langboat/mengzi-t5-base")
    ap.add_argument("--out_dir", required=True)
    ap.add_argument("--epochs", type=int, default=2)
    ap.add_argument("--batch", type=int, default=4)
    ap.add_argument("--lr", type=float, default=2e-4)
    ap.add_argument("--max_input", type=int, default=1024)
    ap.add_argument("--max_target", type=int, default=128)
    args = ap.parse_args()

    os.makedirs(args.out_dir, exist_ok=True)
    rows = read_jsonl(args.train)
    if not rows:
        raise SystemExit("empty train")

    parsed: List[Row] = []
    for r in rows:
        p = r["prompt"]
        if isinstance(p, dict):
            p_str = json.dumps(p, ensure_ascii=False)
        else:
            p_str = str(p)
        t = r["target"]
        if isinstance(t, dict):
            t_str = json.dumps(t, ensure_ascii=False)
        else:
            t_str = str(t)
        parsed.append(Row(prompt=p_str, target=t_str))

    tokenizer = AutoTokenizer.from_pretrained(args.base_model, use_fast=True)
    model = AutoModelForSeq2SeqLM.from_pretrained(args.base_model)

    peft_cfg = LoraConfig(
        task_type=TaskType.SEQ_2_SEQ_LM,
        r=16,
        lora_alpha=32,
        lora_dropout=0.05,
        bias="none",
        target_modules=["q", "v"],
    )
    model = get_peft_model(model, peft_cfg)

    def tokenize_batch(batch):
        model_inputs = tokenizer(
            batch["prompt"],
            max_length=args.max_input,
            truncation=True,
        )
        labels = tokenizer(
            text_target=batch["target"],
            max_length=args.max_target,
            truncation=True,
        )
        model_inputs["labels"] = labels["input_ids"]
        return model_inputs

    ds = Dataset.from_dict({"prompt": [x.prompt for x in parsed], "target": [x.target for x in parsed]})
    tokenized = ds.map(tokenize_batch, batched=True, remove_columns=ds.column_names)

    collator = DataCollatorForSeq2Seq(tokenizer, model=model)

    training_args = Seq2SeqTrainingArguments(
        output_dir=args.out_dir,
        learning_rate=args.lr,
        per_device_train_batch_size=args.batch,
        num_train_epochs=args.epochs,
        logging_steps=20,
        save_strategy="no",
        predict_with_generate=False,
        fp16=torch.cuda.is_available(),
        report_to=[],
    )

    trainer = Seq2SeqTrainer(
        model=model,
        args=training_args,
        train_dataset=tokenized,
        tokenizer=tokenizer,
        data_collator=collator,
    )
    trainer.train()

    model.save_pretrained(args.out_dir)
    tokenizer.save_pretrained(args.out_dir)
    with open(os.path.join(args.out_dir, "t5_train_meta.json"), "w", encoding="utf-8") as f:
        json.dump({"base_model": args.base_model}, f, ensure_ascii=False, indent=2)


if __name__ == "__main__":
    main()
