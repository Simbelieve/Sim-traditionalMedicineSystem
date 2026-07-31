import json
import sys
import torch
from transformers import AutoModelForSeq2SeqLM, AutoTokenizer

TEMPLATE = """Based on the patient's symptom: {symptom}

Generate a follow-up question to help diagnose the condition. Return JSON with a "question" field.

Examples:
Input: {{"symptom": "头痛"}}
Output: {{"question": "头痛是持续性的还是间歇性的？有没有伴随恶心或视力模糊？"}}

Input: {{"symptom": "咳嗽"}}
Output: {{"question": "咳嗽有没有痰？是什么颜色的？"}}

Now generate a question for:
Input: {{"symptom": "{symptom}"}}
Output:"""

model_dir = "artifacts/t5_rag_lora"
tokenizer = AutoTokenizer.from_pretrained(model_dir, use_fast=True)
model = AutoModelForSeq2SeqLM.from_pretrained(model_dir)
model.eval()

symptom = "低热"
prompt = TEMPLATE.format(symptom=symptom)
print("Prompt:", prompt[:200], "...", file=sys.stderr)

inputs = tokenizer(prompt, return_tensors="pt", truncation=True, max_length=1024)
with torch.no_grad():
    out_ids = model.generate(**inputs, max_new_tokens=128, do_sample=False)
text = tokenizer.decode(out_ids[0], skip_special_tokens=True).strip()

print("Output:", text, file=sys.stderr)
try:
    obj = json.loads(text)
except Exception:
    obj = {"question": text}

print(json.dumps(obj, ensure_ascii=False))