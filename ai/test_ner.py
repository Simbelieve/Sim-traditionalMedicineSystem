import sys
sys.path.insert(0, ".")
from infer_ner_bert_crf import find_symptoms

text = "我最近头痛还失眠，伴有乏力"
print(f"Input: {text}")
results = find_symptoms(text)
print(f"Results: {results}")

import json
print(json.dumps({"entities": results}, ensure_ascii=False, indent=2))