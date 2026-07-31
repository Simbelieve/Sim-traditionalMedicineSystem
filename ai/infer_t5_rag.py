import argparse
import json
import re
import sys
import os

import torch
from transformers import AutoModelForSeq2SeqLM, AutoTokenizer

try:
    from peft import PeftModel
    PEFT_AVAILABLE = True
except ImportError:
    PEFT_AVAILABLE = False


def build_prompt(req):
    symptoms = req.get("symptoms", [])
    syndromes = req.get("syndromes", [])
    candidate_symptoms = req.get("candidate_symptoms", [])
    history = req.get("dialog_history", [])
    turn = req.get("turn", 1)

    # 从候选症状+症状字典生成候选问题
    candidate_questions = []
    for s in candidate_symptoms:
        candidate_questions.append(f"您是否伴有「{s}」？")
    for s in symptoms:
        for key, qs in QUESTIONS_DICT.items():
            if key != "default" and key in s:
                candidate_questions.extend(qs)
    # 去重 + 排除已问过的问题
    seen_questions = set()
    if history:
        for h in history[-6:]:
            if h.get("role") == "assistant":
                seen_questions.add(h.get("content", ""))
    candidate_questions = [q for q in candidate_questions if q not in seen_questions]
    candidate_questions = list(dict.fromkeys(candidate_questions))[:10]

    if not candidate_questions:
        for s in symptoms:
            candidate_questions.extend(QUESTIONS_DICT.get("default", []))
        candidate_questions = [q for q in candidate_questions if q not in seen_questions]
        candidate_questions = list(dict.fromkeys(candidate_questions))
    if not candidate_questions:
        candidate_questions = ["您最近饮食睡眠怎么样？", "还有其他不舒服的地方吗？"]

    # 对话历史摘要
    context_lines = []
    if history:
        for h in history[-4:]:
            role = "医生" if h.get("role") == "assistant" else "患者"
            ctx = h.get("content", "")[:40]
            context_lines.append(f"{role}: {ctx}")

    prompt_obj = {
        "task": "TCM_RAG_NEXT_QUESTION",
        "symptoms": symptoms,
        "graph_context": {
            "syndromes": [
                {"name": s.get("name", s.get("syndrome", "")), "score": s.get("score", 0),
                 "prescriptions": s.get("prescriptions", [])}
                for s in syndromes[:3]
            ]
        },
        "conversation_turn": turn,
        "conversation_context": context_lines,
        "candidate_questions": candidate_questions,
        "instruction": "从 candidate_questions 中选择最合适的下一个追问句，不要重复已经问过的问题。"
    }
    return json.dumps(prompt_obj, ensure_ascii=False)


def rule_fallback(symptoms, candidate_symptoms, history):
    asked = set()
    for h in history[-6:]:
        if h.get("role") == "assistant":
            asked.add(h.get("content", ""))

    if candidate_symptoms:
        for s in candidate_symptoms:
            q = f"您是否伴有「{s}」？"
            if q not in asked:
                return q

    if symptoms:
        for sym in symptoms:
            for key, qs in QUESTIONS_DICT.items():
                if key != "default" and key in sym:
                    for q in qs:
                        if q not in asked:
                            return q

    for q in QUESTIONS_DICT.get("default", []):
        if q not in asked:
            return q

    return "还有其他不舒服的地方吗？"


QUESTIONS_DICT = {
    "低热": ["发热持续多长时间了？", "有没有伴有盗汗或乏力？", "体温一般在什么时间最高？"],
    "盗汗": ["盗汗主要在白天还是夜间？", "出汗量多吗？", "有没有心慌或失眠？"],
    "出汗异常": ["出汗主要在哪些部位？", "平时运动后会大量出汗吗？", "有没有手脚心发热？"],
    "头痛": ["头痛是胀痛还是刺痛？", "有没有伴随恶心、呕吐？", "头痛一般什么时间加重？"],
    "咳嗽": ["咳嗽有没有痰？", "痰是什么颜色？", "咳嗽在夜间还是白天更严重？"],
    "胸闷": ["胸闷有没有放射到其他部位？", "活动后胸闷会加重吗？", "有没有心慌或气短？"],
    "腹痛": ["腹痛具体在哪个位置？", "疼起来是什么感觉（隐痛、绞痛等）？", "有没有腹泻或呕吐？"],
    "腹泻": ["一天腹泻几次？", "大便是什么形状和颜色？", "有没有腹痛或发热？"],
    "失眠": ["入睡困难还是容易醒？", "一般几点醒？", "醒后还能再入睡吗？"],
    "乏力": ["乏力多长时间了？", "休息后能缓解吗？", "有没有腰膝酸软？"],
    "皮疹": ["皮疹主要出现在哪些部位？", "有没有瘙痒或疼痛？", "皮疹多长时间了？有没有渗出？"],
    "丘疹": ["皮疹主要出现在哪些部位？", "有没有瘙痒或疼痛？", "皮疹多长时间了？有没有渗出？"],
    "default": ["这个症状持续多长时间了？", "有没有其他不适？", "最近饮食睡眠怎么样？"]
}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--model", required=True, help="Directory with LoRA adapter + base model refs")
    ap.add_argument("--warmup", action="store_true", help="Load model and exit without inference")
    args = ap.parse_args()

    model_dir = args.model
    has_lora = os.path.exists(os.path.join(model_dir, "adapter_config.json")) and PEFT_AVAILABLE

    model = None
    tokenizer = None
    if has_lora:
        try:
            with open(f"{model_dir}/t5_train_meta.json", "r", encoding="utf-8") as f:
                meta = json.load(f)
            base = meta.get("base_model")
            if not base:
                base = "google/flan-t5-small"
            tokenizer = AutoTokenizer.from_pretrained(model_dir, use_fast=True)
            base_model = AutoModelForSeq2SeqLM.from_pretrained(base)
            model = PeftModel.from_pretrained(base_model, model_dir)
            model.eval()
        except Exception as e:
            print(f"Model load failed: {e}", file=sys.stderr)
            model = None

    if args.warmup:
        if model is not None:
            print("Warmup OK", file=sys.stderr)
        else:
            print("Warmup skipped (no model)", file=sys.stderr)
        return

    payload = json.loads(sys.stdin.buffer.read().decode('utf-8'))

    if model is not None and tokenizer is not None:
        prompt = build_prompt(payload)
        inputs = tokenizer(prompt, return_tensors="pt", truncation=True, max_length=512)
        with torch.no_grad():
            out_ids = model.generate(**inputs, max_new_tokens=64, do_sample=False)
        text = tokenizer.decode(out_ids[0], skip_special_tokens=True).strip()
        question = None
        # 方式1: 正则提取 "question": "xxx"
        m = re.search(r'"question"\s*:\s*"([^"]+)"', text)
        if m:
            question = m.group(1)
        # 方式2: 全 JSON 解析
        if not question:
            try:
                obj = json.loads(text)
                question = obj.get("question", None)
            except (json.JSONDecodeError, ValueError):
                pass
        # 方式3: 整行即为问题
        if not question and text and len(text) >= 2 and "{" not in text:
            question = text
        # 防御: 字面量 "question" 视为无效
        if question and question.strip() == "question":
            question = None
        if question and len(question.strip()) >= 2:
            obj = {"question": question.strip()}
        else:
            obj = {"question": rule_fallback(
                payload.get("symptoms", []),
                payload.get("candidate_symptoms", []),
                payload.get("dialog_history", [])
            )}
    else:
        obj = {"question": rule_fallback(
            payload.get("symptoms", [payload.get("symptom", "")]),
            payload.get("candidate_symptoms", []),
            payload.get("dialog_history", [])
        )}

    sys.stdout.buffer.write((json.dumps(obj, ensure_ascii=False) + '\n').encode('utf-8'))


if __name__ == "__main__":
    main()
