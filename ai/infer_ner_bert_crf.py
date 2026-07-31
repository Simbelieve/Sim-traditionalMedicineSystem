import argparse
import json
import sys
import os

import torch
import torch.nn as nn
from torchcrf import CRF
from transformers import AutoTokenizer, BertModel
from peft import LoraConfig, get_peft_model, TaskType

SYMPTOMS = {
    "低热", "盗汗", "出汗异常", "多梦", "恶风", "恶寒", "发热", "乏力", "烦躁", "高热",
    "汗多", "汗少", "健忘", "焦虑", "局部水肿", "倦怠", "困倦", "疲劳", "全身浮肿",
    "失眠", "嗜睡", "水肿", "体重下降", "体重增加", "畏寒", "抑郁", "易怒", "易醒", "自汗",
    "头痛", "头晕", "头胀", "头重", "眼花", "耳鸣", "口干", "口苦", "咽痛", "鼻塞",
    "咳嗽", "胸闷", "胸痛", "气短", "心悸", "心慌", "腹痛", "腹胀", "腹泻", "便秘",
    "恶心", "呕吐", "腰痛", "关节痛", "肌肉酸痛", "四肢麻木", "手脚冰凉", "手脚发热",
    "皮疹", "瘙痒", "面色苍白", "面色潮红", "面色萎黄", "唇甲青紫", "指甲苍白"
}

SYMPTOM_ALIASES = {
    "头疼": "头痛", "头昏": "头晕",
    "拉肚子": "腹泻", "肚子疼": "腹痛", "肚子胀": "腹胀",
    "睡不着": "失眠", "睡不好": "失眠", "没力气": "乏力", "疲倦": "乏力",
    "喘": "气短", "心口": "心悸", "心跳": "心悸",
    "痒": "瘙痒", "皮肤痒": "瘙痒",
}


class BertCrfNer(nn.Module):
    def __init__(self, model_name, num_labels, id2label, lora_r=8, lora_alpha=16, lora_dropout=0.05):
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

    def forward(self, input_ids, attention_mask, labels=None, **kwargs):
        out = self.bert(input_ids=input_ids, attention_mask=attention_mask)
        x = self.dropout(out.last_hidden_state)
        emissions = self.proj(x)
        mask = attention_mask.bool()
        if labels is not None:
            crf_tags = labels.clone()
            crf_tags[labels == -100] = 0
            loss = -self.crf(emissions, crf_tags, mask=mask, reduction="mean")
            return loss, emissions
        return emissions


def bio_spans_from_tokens(tokens, labels, id2label):
    entities = []
    current_entity = []
    current_label = None

    for token, label_id in zip(tokens, labels):
        if token in ["[CLS]", "[SEP]", "[PAD]"]:
            continue
        label = id2label.get(int(label_id), "O")
        if label.startswith("B-"):
            if current_entity:
                text = "".join(current_entity).replace("##", "")
                entities.append({"text": text, "label": current_label.replace("B-", ""), "start": -1, "end": -1})
            current_entity = [token.replace("##", "")]
            current_label = label
        elif label.startswith("I-") and current_label and label[2:] == current_label[2:]:
            current_entity.append(token.replace("##", ""))
        else:
            if current_entity:
                text = "".join(current_entity)
                entities.append({"text": text, "label": current_label.replace("B-", ""), "start": -1, "end": -1})
            current_entity = []
            current_label = None

    if current_entity:
        text = "".join(current_entity)
        entities.append({"text": text, "label": current_label.replace("B-", ""), "start": -1, "end": -1})

    return entities


def find_symptoms(text):
    results = []
    for alias, standard in SYMPTOM_ALIASES.items():
        if alias in text:
            idx = text.find(alias)
            results.append({"text": standard, "label": "SYMPTOM", "start": idx, "end": idx + len(alias)})
    for symptom in SYMPTOMS:
        idx = text.find(symptom)
        if idx != -1:
            results.append({"text": symptom, "label": "SYMPTOM", "start": idx, "end": idx + len(symptom)})
    unique = []
    seen = set()
    for r in results:
        key = r["text"]
        if key not in seen:
            seen.add(key)
            unique.append(r)
    return unique


def load_model(model_dir):
    with open(os.path.join(model_dir, "train_meta.json"), "r", encoding="utf-8") as f:
        meta = json.load(f)
    with open(os.path.join(model_dir, "label2id.json"), "r", encoding="utf-8") as f:
        label2id = json.load(f)
    id2label = {int(v): k for k, v in label2id.items()}

    tokenizer = AutoTokenizer.from_pretrained(model_dir)
    model = BertCrfNer(
        model_name=meta["model_name"],
        num_labels=meta["num_labels"],
        id2label=id2label,
    )

    ckpt_path = os.path.join(model_dir, "ner_crf.pt")
    if os.path.exists(ckpt_path):
        state = torch.load(ckpt_path, map_location="cpu", weights_only=True)
        model.load_state_dict(state, strict=False)
        model.eval()
        return model, tokenizer, id2label

    return None, tokenizer, id2label


def predict_with_model(model, tokenizer, text):
    inputs = tokenizer(text, return_tensors="pt", truncation=True, max_length=128)
    with torch.no_grad():
        emissions = model(**inputs)
    preds = torch.argmax(emissions, dim=-1)[0].tolist()
    tokens = tokenizer.convert_ids_to_tokens(inputs["input_ids"][0])
    return bio_spans_from_tokens(tokens, preds, model.id2label)


def main():
    raw = sys.stdin.buffer.read().decode("utf-8")
    ap = argparse.ArgumentParser()
    ap.add_argument("--model", required=True, help="Model directory")
    args = ap.parse_args()

    model_dir = args.model
    payload = json.loads(raw)
    text = payload.get("text", "")

    if not text:
        sys.stdout.buffer.write((json.dumps({"entities": []}, ensure_ascii=True) + "\n").encode("utf-8"))
        return

    model, tokenizer, id2label = load_model(model_dir)

    model_entities = []
    if model is not None:
        try:
            model_entities = predict_with_model(model, tokenizer, text)
        except Exception as e:
            print(f"Model inference failed: {e}", file=sys.stderr)

    rule_entities = find_symptoms(text)

    seen_texts = set(e["text"] for e in model_entities)
    merged = list(model_entities)
    for e in rule_entities:
        if e["text"] not in seen_texts:
            merged.append(e)
            seen_texts.add(e["text"])

    sys.stdout.buffer.write((json.dumps({"entities": merged}, ensure_ascii=True) + "\n").encode("utf-8"))


if __name__ == "__main__":
    main()
