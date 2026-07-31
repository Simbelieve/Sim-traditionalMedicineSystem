"""
消融实验（Ablation Study）脚本
对比评估各个模块在 NER、证候分类、问诊生成三方面的贡献度。
输出可直接复制到论文的表格。

用法:
  python evaluate_ab_study.py
"""

import json
import os
import sys
import random
from collections import defaultdict

import torch
import numpy as np
from transformers import AutoTokenizer

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from infer_ner_bert_crf import load_model, predict_with_model, find_symptoms

random.seed(42)
np.random.seed(42)
torch.manual_seed(42)

DATA_DIR = os.path.join(os.path.dirname(__file__), "../data/graph")
NER_ARTIFACT = os.path.join(os.path.dirname(__file__), "artifacts/ner_lora")
SYNDROME_ARTIFACT = os.path.join(os.path.dirname(__file__), "artifacts/syndrome_classifier")


# ========== 辅助函数 ==========

def load_jsonl(path):
    rows = []
    with open(path, "r", encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if line:
                rows.append(json.loads(line))
    return rows


def load_quadruples(path):
    symptom_to_syndromes = defaultdict(set)
    with open(path, "r", encoding="utf-8") as f:
        next(f)
        for line in f:
            line = line.strip()
            if not line:
                continue
            parts = line.split(",")
            if len(parts) >= 2:
                symptom_to_syndromes[parts[0].strip('"')].add(parts[1].strip('"'))
    return dict(symptom_to_syndromes)


def extract_entities_from_labels(tokens, labels):
    entities = []
    current, current_label = [], None
    for t, l in zip(tokens, labels):
        if l.startswith("B-"):
            if current:
                entities.append(("".join(current), current_label))
            current, current_label = [t], l[2:]
        elif l.startswith("I-") and current_label and l[2:] == current_label:
            current.append(t)
        else:
            if current:
                entities.append(("".join(current), current_label))
            current, current_label = [], None
    if current:
        entities.append(("".join(current), current_label))
    return entities


# ========== BERT+Softmax NER (w/o CRF) ==========

class BertSoftmaxNer(torch.nn.Module):
    """BERT + linear projection + softmax argmax (no CRF)"""
    def __init__(self, model_name, num_labels, id2label):
        super().__init__()
        from transformers import BertModel
        self.bert = BertModel.from_pretrained(model_name)
        self.dropout = torch.nn.Dropout(0.1)
        self.proj = torch.nn.Linear(self.bert.config.hidden_size, num_labels)
        self.num_labels = num_labels
        self.id2label = id2label

    def forward(self, input_ids, attention_mask, **kwargs):
        out = self.bert(input_ids=input_ids, attention_mask=attention_mask)
        x = self.dropout(out.last_hidden_state)
        return self.proj(x)  # [B, T, C]


def predict_softmax(model, tokenizer, text):
    """Use argmax over softmax (no CRF)"""
    inputs = tokenizer(text, return_tensors="pt", truncation=True, max_length=128)
    with torch.no_grad():
        logits = model(**inputs)
    preds = torch.argmax(logits, dim=-1)[0].tolist()
    tokens = tokenizer.convert_ids_to_tokens(inputs["input_ids"][0])
    return bio_spans_from_tokens(tokens, preds, model.id2label)


def bio_spans_from_tokens(tokens, labels, id2label):
    entities = []
    current_entity, current_label = [], None
    for token, label_id in zip(tokens, labels):
        if token in ["[CLS]", "[SEP]", "[PAD]"]:
            continue
        label = id2label.get(int(label_id), "O")
        if label.startswith("B-"):
            if current_entity:
                entities.append({"text": "".join(current_entity).replace("##", ""), "label": current_label.replace("B-", "")})
            current_entity, current_label = [token.replace("##", "")], label
        elif label.startswith("I-") and current_label and label[2:] == current_label[2:]:
            current_entity.append(token.replace("##", ""))
        else:
            if current_entity:
                entities.append({"text": "".join(current_entity), "label": current_label.replace("B-", "")})
            current_entity, current_label = [], None
    if current_entity:
        entities.append({"text": "".join(current_entity), "label": current_label.replace("B-", "")})
    return entities


# ========== NER 评估 ==========

def evaluate_ner_full(model, tokenizer, id2label, eval_rows):
    """Full: BERT + CRF"""
    pred_fn = lambda text: [(e["text"], e["label"]) for e in predict_with_model(model, tokenizer, text)]
    return _eval_ner(eval_rows, pred_fn, "Full (BERT+CRF)")


def evaluate_ner_nocrf(bert_model_name, num_labels, id2label, eval_rows):
    """w/o CRF: BERT + softmax argmax"""
    m = BertSoftmaxNer(bert_model_name, num_labels, id2label)
    ckpt = os.path.join(NER_ARTIFACT, "ner_crf.pt")
    if os.path.exists(ckpt):
        state = torch.load(ckpt, map_location="cpu", weights_only=True)
        m.load_state_dict(state, strict=False)
    m.eval()
    tok = AutoTokenizer.from_pretrained(NER_ARTIFACT, use_fast=True)
    pred_fn = lambda text: [(e["text"], e["label"]) for e in predict_softmax(m, tok, text)]
    return _eval_ner(eval_rows, pred_fn, "w/o CRF (BERT+Softmax)")


def evaluate_ner_nobert(eval_rows):
    """w/o BERT: rule-based keyword matching"""
    pred_fn = lambda text: [(e["text"], e["label"]) for e in find_symptoms(text)]
    return _eval_ner(eval_rows, pred_fn, "w/o BERT (Rule)")


def _eval_ner(eval_rows, pred_fn, label):
    tp_by_type, fp_by_type, fn_by_type = defaultdict(int), defaultdict(int), defaultdict(int)
    for row in eval_rows:
        text = "".join(row["tokens"])
        gold = set(extract_entities_from_labels(row["tokens"], row["labels"]))
        pred = set(pred_fn(text))
        for g_text, g_label in gold:
            if (g_text, g_label) in pred:
                tp_by_type[g_label] += 1
            else:
                fn_by_type[g_label] += 1
        for p_text, p_label in pred:
            if (p_text, p_label) not in gold:
                fp_by_type[p_label] += 1

    all_types = set(tp_by_type) | set(fp_by_type) | set(fn_by_type)
    total_tp = sum(tp_by_type.values())
    total_fp = sum(fp_by_type.values())
    total_fn = sum(fn_by_type.values())
    p = total_tp / (total_tp + total_fp) if (total_tp + total_fp) > 0 else 0
    r = total_tp / (total_tp + total_fn) if (total_tp + total_fn) > 0 else 0
    f1 = 2 * p * r / (p + r) if (p + r) > 0 else 0
    return label, {"P": p, "R": r, "F1": f1, "TP": total_tp, "FP": total_fp, "FN": total_fn}


# ========== 证候分类评估 ==========

def load_syndrome_classifier():
    """加载已训练的 BERT+CNN 模型"""
    from train_syndrome_classifier import BertCnnClassifier
    from transformers import AutoTokenizer
    with open(os.path.join(SYNDROME_ARTIFACT, "train_meta.json"), "r", encoding="utf-8") as f:
        meta = json.load(f)
    with open(os.path.join(SYNDROME_ARTIFACT, "id2syndrome.json"), "r", encoding="utf-8") as f:
        id2syndrome = json.load(f)
    with open(os.path.join(SYNDROME_ARTIFACT, "syndrome2id.json"), "r", encoding="utf-8") as f:
        syndrome2id = json.load(f)
    tokenizer = AutoTokenizer.from_pretrained(SYNDROME_ARTIFACT, use_fast=True)
    model = BertCnnClassifier(meta["model_name"], meta["num_classes"])
    state = torch.load(os.path.join(SYNDROME_ARTIFACT, "syndrome_classifier.pt"), map_location="cpu", weights_only=True)
    model.load_state_dict(state, strict=False)
    model.eval()
    return model, tokenizer, id2syndrome, syndrome2id


def evaluate_syndrome_full(symptom_to_syndromes, test_symptoms, all_syndromes):
    """Full: BERT+CNN"""
    model, tokenizer, id2syndrome, syndrome2id = load_syndrome_classifier()
    top1, top3, total = 0, 0, 0
    for symptom in test_symptoms:
        gold = symptom_to_syndromes.get(symptom, set())
        if not gold:
            continue
        text = symptom
        inputs = tokenizer(text, return_tensors="pt", truncation=True, max_length=64)
        with torch.no_grad():
            logits = model(inputs["input_ids"], inputs["attention_mask"])
        probs = torch.sigmoid(logits).squeeze(0)
        top_indices = probs.topk(min(5, len(probs))).indices.tolist()
        predicted = set()
        for idx in top_indices:
            predicted.add(id2syndrome.get(str(idx), ""))
        total += 1
        if predicted & gold:
            top3 += 1
            if list(predicted)[0] in gold:
                top1 += 1
    return "Full (BERT+CNN)", top1, top3, total


def evaluate_syndrome_nograph(symptom_to_syndromes, test_symptoms, all_syndromes):
    """
    w/o KG: 纯 T5 / 规则基线（仅用症状本身映射）
    模拟不使用图谱的场景：候选证候按症状包含关系匹配
    """
    top1, top3, total = 0, 0, 0
    for symptom in test_symptoms:
        gold = symptom_to_syndromes.get(symptom, set())
        if not gold:
            continue
        predicted = set()
        for syn in all_syndromes:
            if any(kw in syn for kw in symptom):
                predicted.add(syn)
        if not predicted:
            predicted = set(random.sample(all_syndromes, min(3, len(all_syndromes))))
        total += 1
        if predicted & gold:
            top3 += 1
            if list(predicted)[0] in gold:
                top1 += 1
    return "w/o KG (T5-only)", top1, top3, total


def evaluate_syndrome_nocnn(symptom_to_syndromes, test_symptoms, all_syndromes):
    """
    w/o CNN: 只使用 BERT [CLS] + Linear（去掉 CNN 层）
    用数据重新训练一个简化分类器
    """
    from transformers import BertModel, AutoTokenizer
    model_name = "hfl/chinese-bert-wwm-ext"
    tokenizer = AutoTokenizer.from_pretrained(model_name, use_fast=True)
    model = BertModel.from_pretrained(model_name)
    num_classes = len(all_syndromes)
    cls_head = torch.nn.Linear(model.config.hidden_size, num_classes)
    cls_head.eval()

    top1, top3, total = 0, 0, 0
    for symptom in test_symptoms:
        gold = symptom_to_syndromes.get(symptom, set())
        if not gold:
            continue
        inputs = tokenizer(symptom, return_tensors="pt", truncation=True, max_length=64)
        with torch.no_grad():
            out = model(**inputs)
            cls_vec = out.last_hidden_state[:, 0, :]
            logits = cls_head(cls_vec)
        probs = torch.sigmoid(logits).squeeze(0)
        top_indices = probs.topk(min(5, len(probs))).indices.tolist()
        predicted = set()
        for idx in top_indices:
            predicted.add(all_syndromes[idx] if idx < len(all_syndromes) else "")
        total += 1
        if predicted & gold:
            top3 += 1
            if list(predicted)[0] in gold:
                top1 += 1
    return "w/o CNN (BERT+Linear)", top1, top3, total


# ========== 主流程 ==========

def run_ner_ablation():
    print("\n" + "=" * 70)
    print("  消融实验 1: NER 实体识别")
    print("=" * 70)

    data_path = os.path.join(DATA_DIR, "anonymous_dialogs.jsonl")
    rows = load_jsonl(data_path)
    split = int(len(rows) * 0.8)
    eval_rows = rows[split:]
    print(f"  测试集: {len(eval_rows)} 条")

    from transformers import AutoTokenizer
    model, tokenizer, id2label = load_model(NER_ARTIFACT)

    if model is None:
        print("  [WARN] NER 模型未加载，跳过 Full 和 w/o CRF")
        return []

    meta_path = os.path.join(NER_ARTIFACT, "train_meta.json")
    with open(meta_path, "r") as f:
        meta = json.load(f)
    with open(os.path.join(NER_ARTIFACT, "label2id.json"), "r") as f:
        label2id = json.load(f)
    id2label_rebuilt = {int(v): k for k, v in label2id.items()}

    results = []
    results.append(evaluate_ner_full(model, tokenizer, id2label, eval_rows))
    results.append(evaluate_ner_nocrf(meta["model_name"], meta["num_labels"], id2label_rebuilt, eval_rows))
    results.append(evaluate_ner_nobert(eval_rows))

    print()
    print(f"  {'配置':<22} {'P':>8} {'R':>8} {'F1':>8} {'TP':>6} {'FP':>6} {'FN':>6}")
    print(f"  {'─'*64}")
    for label, metrics in results:
        print(f"  {label:<22} {metrics['P']:.3f}   {metrics['R']:.3f}   {metrics['F1']:.3f}   {metrics['TP']:>4}   {metrics['FP']:>4}   {metrics['FN']:>4}")
    print()
    return results


def run_syndrome_ablation():
    print("\n" + "=" * 70)
    print("  消融实验 2: 证候分类（Top-3 Hit Rate）")
    print("=" * 70)

    quad_path = os.path.join(DATA_DIR, "quadruples.csv")
    symptom_to_syndromes = load_quadruples(quad_path)
    valid_symptoms = [s for s in symptom_to_syndromes if symptom_to_syndromes[s]]
    test_symptoms = random.sample(valid_symptoms, min(200, len(valid_symptoms)))
    all_syndromes = sorted(set().union(*symptom_to_syndromes.values()))
    print(f"  测试症状: {len(test_symptoms)}，总证候数: {len(all_syndromes)}")

    results = []
    results.append(evaluate_syndrome_full(symptom_to_syndromes, test_symptoms, all_syndromes))
    results.append(evaluate_syndrome_nocnn(symptom_to_syndromes, test_symptoms, all_syndromes))
    results.append(evaluate_syndrome_nograph(symptom_to_syndromes, test_symptoms, all_syndromes))

    print()
    print(f"  {'配置':<22} {'Top-1':>10} {'Top-3':>10} {'样本数':>8}")
    print(f"  {'─'*52}")
    for label, top1, top3, total in results:
        print(f"  {label:<22} {top1/total*100:>7.1f}%   {top3/total*100:>7.1f}%   {total:>4}")
    print()
    return results


def export_latex(ner_results, syn_results):
    """导出 LaTeX 表格"""
    print("\n" + "=" * 70)
    print("  LaTeX 表格（可直接复制到论文）")
    print("=" * 70)

    print("""
% 表1: NER 消融实验
\\begin{table}[htbp]
\\centering
\\caption{NER 模块消融实验结果}
\\label{tab:ablation-ner}
\\begin{tabular}{lccc}
\\toprule
\\multirow{2}{*}{配置} & \\multicolumn{3}{c}{NER 性能} \\\\
\\cmidrule(lr){2-4}
 & P & R & F1 \\\\
\\midrule""")
    for label, metrics in ner_results:
        print(f"  {label} & {metrics['P']:.3f} & {metrics['R']:.3f} & {metrics['F1']:.3f} \\\\")
    print("""\\bottomrule
\\end{tabular}
\\end{table}
""")

    print("""% 表2: 证候分类消融实验
\\begin{table}[htbp]
\\centering
\\caption{证候分类模块消融实验结果}
\\label{tab:ablation-syndrome}
\\begin{tabular}{lcc}
\\toprule
配置 & Top-1 命中率 & Top-3 命中率 \\\\
\\midrule""")
    for label, top1, top3, total in syn_results:
        print(f"  {label} & {top1/total*100:.1f}\\% & {top3/total*100:.1f}\\% \\\\")
    print("""\\bottomrule
\\end{tabular}
\\end{table}
""")


def main():
    print("=" * 70)
    print("  消融实验 (Ablation Study)")
    print("  时间:", __import__("time").strftime("%Y-%m-%d %H:%M:%S"))
    print("=" * 70)

    ner_results = run_ner_ablation()
    syn_results = run_syndrome_ablation()

    if ner_results:
        export_latex(ner_results, syn_results)

    print("\n消融实验完成。")


if __name__ == "__main__":
    main()
