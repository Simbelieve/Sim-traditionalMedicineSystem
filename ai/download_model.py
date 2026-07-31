import os
os.environ['HF_ENDPOINT'] = 'https://hf-mirror.com'

import json

model_dir = "artifacts/t5_rag_lora"

print("Downloading FLAN-T5-Small model from mirror...")
from transformers import T5ForConditionalGeneration, T5Tokenizer

tokenizer = T5Tokenizer.from_pretrained("google/flan-t5-small", legacy=False)
model = T5ForConditionalGeneration.from_pretrained("google/flan-t5-small")

print(f"Saving to {model_dir}...")
os.makedirs(model_dir, exist_ok=True)
model.save_pretrained(model_dir)
tokenizer.save_pretrained(model_dir)

meta = {
    "base_model": "google/flan-t5-small",
    "model_type": "flan-t5-small"
}
with open(f"{model_dir}/t5_train_meta.json", "w", encoding="utf-8") as f:
    json.dump(meta, f, ensure_ascii=False)

print("Done! Model saved to", model_dir)