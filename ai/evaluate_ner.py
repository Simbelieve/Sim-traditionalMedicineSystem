import json
import sys
import os
from collections import defaultdict

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from infer_ner_bert_crf import load_model, predict_with_model, find_symptoms


def load_jsonl(path):
    rows = []
    with open(path, "r", encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if line:
                rows.append(json.loads(line))
    return rows


def extract_entities_from_labels(tokens, labels):
    entities = []
    current = []
    current_label = None
    for t, l in zip(tokens, labels):
        if l.startswith("B-"):
            if current:
                entities.append(("".join(current), current_label))
            current = [t]
            current_label = l[2:]
        elif l.startswith("I-") and current_label and l[2:] == current_label:
            current.append(t)
        else:
            if current:
                entities.append(("".join(current), current_label))
            current = []
            current_label = None
    if current:
        entities.append(("".join(current), current_label))
    return entities


def evaluate():
    data_path = os.path.join(os.path.dirname(__file__), "../data/graph/anonymous_dialogs.jsonl")
    model_dir = os.path.join(os.path.dirname(__file__), "artifacts/ner_lora")

    rows = load_jsonl(data_path)
    split = int(len(rows) * 0.8)
    train_rows = rows[:split]
    eval_rows = rows[split:]
    print(f"Train: {len(train_rows)}, Eval: {len(eval_rows)}")

    model, tokenizer, id2label = load_model(model_dir)
    use_model = model is not None

    tp_by_type = defaultdict(int)
    fp_by_type = defaultdict(int)
    fn_by_type = defaultdict(int)

    for row in eval_rows:
        text = "".join(row["tokens"])
        gold_entities = extract_entities_from_labels(row["tokens"], row["labels"])

        if use_model:
            pred_entities_raw = predict_with_model(model, tokenizer, text)
            pred_entities = [(e["text"], e["label"]) for e in pred_entities_raw]
        else:
            pred_entities_raw = find_symptoms(text)
            pred_entities = [(e["text"], e["label"]) for e in pred_entities_raw]

        gold_set = set(gold_entities)
        pred_set = set(pred_entities)

        for g_text, g_label in gold_entities:
            if (g_text, g_label) in pred_set:
                tp_by_type[g_label] += 1
            else:
                fn_by_type[g_label] += 1

        for p_text, p_label in pred_entities:
            if (p_text, p_label) not in gold_set:
                fp_by_type[p_label] += 1

    all_types = set(list(tp_by_type.keys()) + list(fp_by_type.keys()) + list(fn_by_type.keys()))
    total_tp = sum(tp_by_type.values())
    total_fp = sum(fp_by_type.values())
    total_fn = sum(fn_by_type.values())

    print()
    print("=== NER Evaluation Results ===")
    print(f"Method: {'Model + Rule' if use_model else 'Rule only'}")
    print()
    for t in sorted(all_types):
        tp = tp_by_type.get(t, 0)
        fp = fp_by_type.get(t, 0)
        fn = fn_by_type.get(t, 0)
        p = tp / (tp + fp) if (tp + fp) > 0 else 0
        r = tp / (tp + fn) if (tp + fn) > 0 else 0
        f1 = 2 * p * r / (p + r) if (p + r) > 0 else 0
        print(f"  {t:15s}  P={p:.3f}  R={r:.3f}  F1={f1:.3f}  (tp={tp}, fp={fp}, fn={fn})")

    p_micro = total_tp / (total_tp + total_fp) if (total_tp + total_fp) > 0 else 0
    r_micro = total_tp / (total_tp + total_fn) if (total_tp + total_fn) > 0 else 0
    f1_micro = 2 * p_micro * r_micro / (p_micro + r_micro) if (p_micro + r_micro) > 0 else 0
    print(f"  {'Micro AVG':15s}  P={p_micro:.3f}  R={r_micro:.3f}  F1={f1_micro:.3f}")
    print()


if __name__ == "__main__":
    evaluate()
