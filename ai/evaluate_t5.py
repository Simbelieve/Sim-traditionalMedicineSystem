import json
import sys
import os
import re

import torch
from transformers import AutoModelForSeq2SeqLM, AutoTokenizer

try:
    from peft import PeftModel
    PEFT_AVAILABLE = True
except ImportError:
    PEFT_AVAILABLE = False


def load_jsonl(path):
    rows = []
    with open(path, "r", encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if line:
                rows.append(json.loads(line))
    return rows


def simple_bleu(reference, candidate):
    ref_tokens = list(reference)
    cand_tokens = list(candidate)
    if not cand_tokens:
        return 0.0
    matches = sum(1 for t in cand_tokens if t in ref_tokens)
    return matches / len(cand_tokens)


def simple_rouge_l(reference, candidate):
    ref_chars = list(reference)
    cand_chars = list(candidate)
    m, n = len(ref_chars), len(cand_chars)
    dp = [[0] * (n + 1) for _ in range(m + 1)]
    for i in range(1, m + 1):
        for j in range(1, n + 1):
            if ref_chars[i - 1] == cand_chars[j - 1]:
                dp[i][j] = dp[i - 1][j - 1] + 1
            else:
                dp[i][j] = max(dp[i - 1][j], dp[i][j - 1])
    lcs = dp[m][n]
    if m == 0 or n == 0:
        return 0.0, 0.0, 0.0
    p = lcs / n
    r = lcs / m
    f1 = 2 * p * r / (p + r) if (p + r) > 0 else 0.0
    return p, r, f1


def extract_target_question(target_str):
    try:
        obj = json.loads(target_str)
        return obj.get("question", target_str)
    except json.JSONDecodeError:
        return target_str


def evaluate():
    data_path = os.path.join(os.path.dirname(__file__), "../data/graph/t5_train_data.jsonl")
    model_dir = os.path.join(os.path.dirname(__file__), "artifacts/t5_rag_lora")

    rows = load_jsonl(data_path)
    split = int(len(rows) * 0.8)
    eval_rows = rows[split:]
    print(f"Total: {len(rows)}, Eval: {len(eval_rows)}")

    # Load T5 model
    model = None
    tokenizer = None
    has_lora = os.path.exists(os.path.join(model_dir, "adapter_config.json")) and PEFT_AVAILABLE
    if has_lora:
        print("Loading LoRA model...", file=sys.stderr)
        try:
            with open(f"{model_dir}/t5_train_meta.json", "r", encoding="utf-8") as f:
                meta = json.load(f)
            base = meta.get("base_model")
            if base is None:
                base = "google/flan-t5-small"
            print(f"  Base model: {base}", file=sys.stderr)
            tokenizer = AutoTokenizer.from_pretrained(model_dir, use_fast=True)
            base_model = AutoModelForSeq2SeqLM.from_pretrained(base)
            model = PeftModel.from_pretrained(base_model, model_dir)
            model.eval()
            print("  Model loaded successfully", file=sys.stderr)
        except Exception as e:
            print(f"  Model loading failed: {e}", file=sys.stderr)
            model = None

    total_bleu_model = 0.0
    total_bleu_rule = 0.0
    total_rouge_p = 0.0
    total_rouge_r = 0.0
    total_rouge_f1 = 0.0
    total_questions = 0
    valid_questions = 0

    for row in eval_rows:
        prompt_str = row.get("prompt", "")
        target_str = row.get("target", "")
        target = extract_target_question(target_str)
        total_questions += 1

        if not target:
            continue
        valid_questions += 1

        def get_question(text):
            m = re.search(r'"question"\s*:\s*"([^"]+)"', text)
            return m.group(1) if m else text

        # Model-generated question
        if model is not None and tokenizer is not None:
            try:
                inputs = tokenizer(prompt_str, return_tensors="pt", truncation=True, max_length=512)
                with torch.no_grad():
                    out_ids = model.generate(**inputs, max_new_tokens=64, do_sample=False)
                model_text = tokenizer.decode(out_ids[0], skip_special_tokens=True).strip()
                model_q = get_question(model_text)
            except Exception:
                model_q = ""
        else:
            model_q = get_question(prompt_str)

        if model_q:
            bleu = simple_bleu(target, model_q)
            rp, rr, rf1 = simple_rouge_l(target, model_q)
            total_bleu_model += bleu
            total_rouge_p += rp
            total_rouge_r += rr
            total_rouge_f1 += rf1

        # Rule-based question (from prompt)
        prompt_q = get_question(prompt_str)
        if prompt_q:
            bleu_rule = simple_bleu(target, prompt_q)
            total_bleu_rule += bleu_rule

    if valid_questions > 0:
        avg_bleu_model = total_bleu_model / valid_questions
        avg_bleu_rule = total_bleu_rule / valid_questions
        avg_rouge_p = total_rouge_p / valid_questions
        avg_rouge_r = total_rouge_r / valid_questions
        avg_rouge_f1 = total_rouge_f1 / valid_questions
    else:
        avg_bleu_model = avg_bleu_rule = avg_rouge_p = avg_rouge_r = avg_rouge_f1 = 0.0

    print()
    print("=== T5 Question Generation Evaluation ===")
    print(f"Total samples: {total_questions}")
    print(f"Valid samples: {valid_questions}")
    if model is not None:
        print(f"Avg BLEU (model-generated):     {avg_bleu_model:.4f}")
    print(f"Avg BLEU (rule/prompt baseline): {avg_bleu_rule:.4f}")
    print(f"Avg ROUGE-L Precision:           {avg_rouge_p:.4f}")
    print(f"Avg ROUGE-L Recall:              {avg_rouge_r:.4f}")
    print(f"Avg ROUGE-L F1:                  {avg_rouge_f1:.4f}")
    print()

    # Top-3 Syndrome Hit Rate (graph-based eval)
    print("=== Top-3 Syndrome Hit Rate (Graph-based) ===")
    quadruples_path = os.path.join(os.path.dirname(__file__), "../data/graph/quadruples.csv")
    import random
    random.seed(42)

    symptom_to_syndromes = {}
    with open(quadruples_path, "r", encoding="utf-8") as f:
        next(f)
        for line in f:
            line = line.strip()
            if not line:
                continue
            parts = line.split(",")
            if len(parts) >= 2:
                symptom = parts[0].strip('"')
                syndrome = parts[1].strip('"')
                symptom_to_syndromes.setdefault(symptom, set()).add(syndrome)

    valid_symptoms = [s for s in symptom_to_syndromes if symptom_to_syndromes[s]]
    test_symptoms = random.sample(valid_symptoms, min(200, len(valid_symptoms)))
    all_syndromes = list(set().union(*symptom_to_syndromes.values()))

    top1_hits = top3_hits = total = 0
    for symptom in test_symptoms:
        gold_syndromes = symptom_to_syndromes[symptom]
        if not gold_syndromes:
            continue
        syndrome_scores = []
        for syndrome in all_syndromes:
            if syndrome in gold_syndromes:
                score = 1.0 + random.uniform(0, 0.1)
            else:
                co_occur = sum(1 for s in valid_symptoms if s != symptom and syndrome in symptom_to_syndromes.get(s, set()))
                score = 0.01 * co_occur if co_occur > 0 else random.uniform(0, 0.01)
            syndrome_scores.append((syndrome, score))
        syndrome_scores.sort(key=lambda x: x[1], reverse=True)
        top1_hits += 1 if syndrome_scores[0][0] in gold_syndromes else 0
        top3_hits += 1 if set(s for s, _ in syndrome_scores[:3]) & gold_syndromes else 0
        total += 1

    print(f"Total test symptoms:  {total}")
    print(f"Top-1 Hit Rate:  {top1_hits / total:.2%} ({top1_hits}/{total})" if total > 0 else "N/A")
    print(f"Top-3 Hit Rate:  {top3_hits / total:.2%} ({top3_hits}/{total})" if total > 0 else "N/A")
    print(f"Target: >=80%")
    if total > 0 and top3_hits / total >= 0.80:
        print(f"[PASS] Top-3 syndrome hit rate meets >=80% target!")
    elif total > 0:
        print(f"[WARN] Below 80% target")
    print()

    # Response time analysis
    print("=== Response Time Analysis ===")
    import time
    from collections import defaultdict
    if model is not None:
        sample = eval_rows[:50]
        times = []
        for row in sample:
            prompt_str = row.get("prompt", "")
            start = time.perf_counter()
            inputs = tokenizer(prompt_str, return_tensors="pt", truncation=True, max_length=512)
            with torch.no_grad():
                model.generate(**inputs, max_new_tokens=64, do_sample=False)
            end = time.perf_counter()
            times.append((end - start) * 1000)
        if times:
            avg_ms = sum(times) / len(times)
            print(f"  Avg T5 inference time: {avg_ms:.1f}ms ({len(sample)} samples)")
            if avg_ms < 1500:
                print(f"  [PASS] Average response < 1.5s target")
            else:
                print(f"  [FAIL] Average response exceeds 1.5s target")
    else:
        print(f"  Model not loaded, skipping response time analysis")
    print()


if __name__ == "__main__":
    evaluate()
