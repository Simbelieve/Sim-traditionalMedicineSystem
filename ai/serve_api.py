"""
AI 持久化推理服务
所有模型在 startup 时一次性加载到全局内存。
接口改为 async def + asyncio.to_thread，避免单线程阻塞 100 并发。
"""
import argparse
import asyncio
import json
import os
import re

# 强制禁用 PaddlePaddle 的 oneDNN 内核（Windows 维度对齐 bug）
os.environ["FLAGS_use_mkldnn"] = "0"
os.environ["KMP_AFFINITY"] = "disabled"
from typing import List, Optional
from contextlib import asynccontextmanager

import torch
import torch.nn as nn
import numpy as np
from fastapi import FastAPI, HTTPException
from pydantic import BaseModel
import uvicorn

# ============================================================
# 1. NER 引擎 (BERT + CRF + LoRA)
# ============================================================
from torchcrf import CRF
from transformers import AutoTokenizer, BertModel, AutoModelForSeq2SeqLM
from peft import LoraConfig, get_peft_model, TaskType, PeftModel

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
            r=lora_r, lora_alpha=lora_alpha, lora_dropout=lora_dropout,
            bias="none", target_modules=["query", "value"],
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


def _strict_load(model, state_dict, model_name="model"):
    """先 strict=True 加载，失败时打印警告后降级到 strict=False"""
    try:
        model.load_state_dict(state_dict, strict=True)
    except RuntimeError as e:
        missing = [k for k in state_dict if k not in model.state_dict()]
        unexpected = [k for k in model.state_dict() if k not in state_dict]
        print(f"[WARN] {model_name} strict load failed: {e}")
        if missing:
            print(f"[WARN]   Keys in checkpoint but not in model: {missing[:5]}...")
        if unexpected:
            print(f"[WARN]   Keys in model but not in checkpoint: {unexpected[:5]}...")
        print(f"[WARN]   Falling back to strict=False — unmatched layers may use random init")
        model.load_state_dict(state_dict, strict=False)


def _resolve_hf_model_name(meta_path: str) -> str:
    if "models--" in meta_path:
        parts = meta_path.split("models--")[-1]
        # 兼容 Windows (\\) 和 Linux (/) 路径分隔符
        return parts.replace("\\", "/").split("/")[0].replace("--", "/")
    return meta_path


def _ner_bio_spans(tokens, labels, id2label):
    entities = []
    cur_tok = []
    cur_lbl = None
    for tok, lid in zip(tokens, labels):
        if tok in ("[CLS]", "[SEP]", "[PAD]"):
            continue
        lbl = id2label.get(int(lid), "O")
        if lbl.startswith("B-"):
            if cur_tok:
                entities.append({"text": "".join(cur_tok).replace("##", ""), "label": cur_lbl.replace("B-", "")})
            cur_tok = [tok.replace("##", "")]
            cur_lbl = lbl
        elif lbl.startswith("I-") and cur_lbl and lbl[2:] == cur_lbl[2:]:
            cur_tok.append(tok.replace("##", ""))
        else:
            if cur_tok:
                entities.append({"text": "".join(cur_tok), "label": cur_lbl.replace("B-", "")})
            cur_tok = []
            cur_lbl = None
    if cur_tok:
        entities.append({"text": "".join(cur_tok), "label": cur_lbl.replace("B-", "")})
    return entities


def _ner_rule_find(text):
    results = []
    for alias, std in SYMPTOM_ALIASES.items():
        idx = text.find(alias)
        if idx != -1:
            results.append({"text": std, "label": "SYMPTOM", "start": idx, "end": idx + len(alias)})
    for sym in SYMPTOMS:
        idx = text.find(sym)
        if idx != -1:
            results.append({"text": sym, "label": "SYMPTOM", "start": idx, "end": idx + len(sym)})
    seen = set()
    out = []
    for r in results:
        if r["text"] not in seen:
            seen.add(r["text"])
            out.append(r)
    return out


class NEREngine:
    def __init__(self, model_dir: str):
        with open(os.path.join(model_dir, "train_meta.json"), "r", encoding="utf-8") as f:
            meta = json.load(f)
        with open(os.path.join(model_dir, "label2id.json"), "r", encoding="utf-8") as f:
            label2id = json.load(f)
        id2label = {int(v): k for k, v in label2id.items()}
        model_name = _resolve_hf_model_name(meta["model_name"])
        self.tokenizer = AutoTokenizer.from_pretrained(model_dir)
        self.model = BertCrfNer(model_name, meta["num_labels"], id2label)
        ckpt = os.path.join(model_dir, "ner_crf.pt")
        if os.path.exists(ckpt):
            state = torch.load(ckpt, map_location="cpu", weights_only=True)
            _strict_load(self.model, state, "NER(BertCrfNer)")
        self.model.eval()
        self.id2label = id2label
        self.ready = True

    def extract(self, text: str) -> list:
        if not text:
            return []
        model_entities = []
        try:
            inputs = self.tokenizer(text, return_tensors="pt", truncation=True, max_length=128)
            with torch.no_grad():
                emissions = self.model(**inputs)
            preds = torch.argmax(emissions, dim=-1)[0].tolist()
            tokens = self.tokenizer.convert_ids_to_tokens(inputs["input_ids"][0])
            model_entities = _ner_bio_spans(tokens, preds, self.id2label)
        except Exception:
            pass
        rule_entities = _ner_rule_find(text)
        seen = set(e["text"] for e in model_entities)
        merged = list(model_entities)
        for e in rule_entities:
            if e["text"] not in seen:
                merged.append({"text": e["text"], "label": e["label"]})
                seen.add(e["text"])
        return merged


# ============================================================
# 2. Syndrome 分类引擎 (BERT + CNN)
# ============================================================
class BertCnnClassifier(nn.Module):
    def __init__(self, model_name, num_classes, kernel_sizes=(3, 4, 5), num_filters=128):
        super().__init__()
        self.bert = BertModel.from_pretrained(model_name)
        self.dropout = nn.Dropout(0.2)
        self.convs = nn.ModuleList([
            nn.Conv1d(in_channels=self.bert.config.hidden_size, out_channels=num_filters, kernel_size=k, padding=k // 2)
            for k in kernel_sizes
        ])
        self.fc = nn.Linear(len(kernel_sizes) * num_filters, num_classes)

    def forward(self, input_ids, attention_mask):
        out = self.bert(input_ids=input_ids, attention_mask=attention_mask)
        x = out.last_hidden_state.permute(0, 2, 1)
        conv_outs = []
        for conv in self.convs:
            h = torch.relu(conv(x))
            h = h.max(dim=-1).values
            conv_outs.append(h)
        x = torch.cat(conv_outs, dim=-1)
        x = self.dropout(x)
        return self.fc(x)


class SyndromeEngine:
    def __init__(self, model_dir: str):
        with open(os.path.join(model_dir, "train_meta.json"), "r", encoding="utf-8") as f:
            meta = json.load(f)
        with open(os.path.join(model_dir, "id2syndrome.json"), "r", encoding="utf-8") as f:
            raw = json.load(f)
        self.id2syndrome = {int(k): v for k, v in raw.items()}
        model_name = _resolve_hf_model_name(meta["model_name"])
        self.tokenizer = AutoTokenizer.from_pretrained(model_dir, use_fast=True)
        self.model = BertCnnClassifier(model_name, meta["num_classes"])
        ckpt = os.path.join(model_dir, "syndrome_classifier.pt")
        if os.path.exists(ckpt):
            state = torch.load(ckpt, map_location="cpu", weights_only=True)
            _strict_load(self.model, state, "Syndrome(BertCnnClassifier)")
        self.model.eval()
        self.ready = True

    def classify(self, symptoms: list, top_k: int = 5) -> list:
        if not symptoms:
            return []
        text = "，".join(symptoms)
        inputs = self.tokenizer(text, return_tensors="pt", truncation=True, max_length=64)
        with torch.no_grad():
            logits = self.model(inputs["input_ids"], inputs["attention_mask"])
        probs = torch.sigmoid(logits).squeeze(0)
        top_indices = probs.topk(min(top_k, len(probs))).indices.tolist()
        return [
            {"syndrome": self.id2syndrome[idx], "confidence": round(float(probs[idx]), 4)}
            for idx in top_indices
        ]


# ============================================================
# 3. Recommendation 引擎 (Wide&Deep MLP + CF)
# ============================================================
class WideDeepMLP(nn.Module):
    def __init__(self, input_dim=768):
        super().__init__()
        # Wide 路径：广义线性模型，直接记忆原始特征的共现模式
        self.wide = nn.Linear(input_dim, 1)
        # Deep 路径：多层 MLP 学习高阶特征交叉（命名保持兼容旧 checkpoint）
        self.net = nn.Sequential(
            nn.Linear(input_dim, 256), nn.ReLU(), nn.Dropout(0.2),
            nn.Linear(256, 64), nn.ReLU(), nn.Dropout(0.2),
            nn.Linear(64, 1),
        )

    def forward(self, x):
        # Wide（记忆）+ Deep（泛化），输出 raw logit
        return self.wide(x) + self.net(x)


class RecommendEngine:
    def __init__(self, model_dir: str):
        with open(os.path.join(model_dir, "cf_neighbors.json"), "r", encoding="utf-8") as f:
            self.cf: dict = json.load(f)
        with open(os.path.join(model_dir, "item_vectors.json"), "r", encoding="utf-8") as f:
            self.vectors: dict = json.load(f)
        self.mlp = WideDeepMLP(input_dim=768)
        ckpt = os.path.join(model_dir, "wd_mlp.pt")
        if os.path.exists(ckpt):
            state = torch.load(ckpt, map_location="cpu", weights_only=True)
            _strict_load(self.mlp, state, "Recommend(WideDeepMLP)")
        self.mlp.eval()
        self.ready = True

    def _cf_score(self, candidate: str, user_hist: list) -> float:
        best = 0.0
        for h in user_hist:
            for nb, s in self.cf.get(h, []):
                if nb == candidate:
                    best = max(best, float(s))
        return best

    def recommend(self, history_article_ids: list, candidate_article_ids: list) -> list:
        uhist = [str(x) for x in history_article_ids]
        cands = [str(x) for x in candidate_article_ids]
        out = []
        for c in cands:
            if c not in self.vectors:
                continue
            v = torch.tensor(self.vectors[c], dtype=torch.float32).unsqueeze(0)
            with torch.no_grad():
                raw = self.mlp(v).squeeze(0).item()
            p = float(torch.sigmoid(torch.tensor(raw)).item())
            cf = self._cf_score(c, uhist)
            s = p + 0.75 * cf
            out.append({"articleId": int(c), "score": round(s, 4), "wideDeep": round(p, 4), "cf": round(cf, 4)})
        out.sort(key=lambda x: x["score"], reverse=True)
        return out


# ============================================================
# 4. T5-RAG 对话引擎
# ============================================================
T5_QUESTIONS = {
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


def _t5_build_prompt(req: dict) -> str:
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
        for key, qs in T5_QUESTIONS.items():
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
            candidate_questions.extend(T5_QUESTIONS.get("default", []))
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


def _t5_rule_fallback(symptoms, candidate_symptoms, history):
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
            for key, qs in T5_QUESTIONS.items():
                if key != "default" and key in sym:
                    for q in qs:
                        if q not in asked:
                            return q

    for q in T5_QUESTIONS.get("default", []):
        if q not in asked:
            return q

    return "还有其他不舒服的地方吗？"


class T5RAGEngine:
    def __init__(self, model_dir: str):
        self.model = None
        self.tokenizer = None
        self.ready = False
        meta_path = os.path.join(model_dir, "t5_train_meta.json")
        if not os.path.exists(meta_path):
            return
        with open(meta_path, "r", encoding="utf-8") as f:
            meta = json.load(f)
        # 从训练元数据中读取真实的基座模型名称
        base_model_path = meta.get("base_model", "")
        base = _resolve_hf_model_name(base_model_path) if base_model_path else "google/flan-t5-small"
        try:
            self.tokenizer = AutoTokenizer.from_pretrained(model_dir, use_fast=True)
            base_model = AutoModelForSeq2SeqLM.from_pretrained(base)
            self.model = PeftModel.from_pretrained(base_model, model_dir)
            self.model.eval()
            self.ready = True
        except Exception as e:
            print(f"[T5RAGEngine] Failed to load model: {e}")

    def generate(self, req: dict) -> dict:
        prompt = _t5_build_prompt(req)
        if self.model is not None and self.tokenizer is not None:
            try:
                inputs = self.tokenizer(prompt, return_tensors="pt", truncation=True, max_length=512)
                with torch.no_grad():
                    out_ids = self.model.generate(**inputs, max_new_tokens=64, do_sample=False)
                text = self.tokenizer.decode(out_ids[0], skip_special_tokens=True).strip()
                # 尝试多种方式提取 question 字段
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
                # 方式3: 整行即为问题（不含 JSON 结构）
                if not question and text and len(text) >= 2 and "{" not in text:
                    question = text
                # 防御: 如果解析出 "question" 字面量，视为无效
                if question and question.strip() == "question":
                    question = None
                if question and len(question.strip()) >= 2:
                    return {"question": question.strip(), "model": "t5_lora"}
            except Exception:
                pass
        fallback = _t5_rule_fallback(
            req.get("symptoms", []),
            req.get("candidate_symptoms", []),
            req.get("dialog_history", [])
        )
        return {"question": fallback, "model": "rule_fallback"}


# ============================================================
# 5. OCR 引擎（PaddleOCR）
# ============================================================
PRESCRIPTION_DB = {
    "麻黄汤": {
        "name": "麻黄汤", "description": "发汗解表，宣肺平喘。主治外感风寒表实证。",
        "indications": "恶寒发热，头身疼痛，无汗而喘，舌苔薄白，脉浮紧。",
        "herbs": "麻黄(9g), 桂枝(6g), 杏仁(6g), 炙甘草(3g)",
        "usage_guide": "水煎服，日一剂，分两次温服。服后盖被取微汗。",
        "contraindications": "表虚自汗、阴虚盗汗者禁用；高血压患者慎用。",
    },
    "桂枝汤": {
        "name": "桂枝汤", "description": "解肌发表，调和营卫。主治外感风寒表虚证。",
        "indications": "头痛发热，汗出恶风，鼻鸣干呕，苔白不渴，脉浮缓。",
        "herbs": "桂枝(9g), 白芍(9g), 炙甘草(6g), 生姜(9g), 大枣(3枚)",
        "usage_guide": "水煎服，服后饮热稀粥助药力。",
        "contraindications": "表实无汗者禁用。",
    },
    "银翘散": {
        "name": "银翘散", "description": "辛凉解表，清热解毒。主治温病初起。",
        "indications": "发热，微恶风寒，咽痛，口渴，舌尖红，苔薄白或薄黄。",
        "herbs": "金银花(15g), 连翘(15g), 薄荷(6g), 牛蒡子(6g), 桔梗(6g), 甘草(3g), 淡竹叶(6g), 荆芥穗(4g), 淡豆豉(5g)",
        "usage_guide": "水煎服，香气大出即取服。",
        "contraindications": "风寒感冒不宜使用。",
    },
    "小柴胡汤": {
        "name": "小柴胡汤", "description": "和解少阳。主治伤寒少阳证。",
        "indications": "往来寒热，胸胁苦满，默默不欲饮食，心烦喜呕。",
        "herbs": "柴胡(12g), 黄芩(9g), 人参(6g), 半夏(9g), 炙甘草(6g), 生姜(9g), 大枣(4枚)",
        "usage_guide": "水煎服，日一剂。",
        "contraindications": "阴虚血少者慎用。",
    },
    "四君子汤": {
        "name": "四君子汤", "description": "益气健脾。主治脾胃气虚证。",
        "indications": "面色萎白，语声低微，气短乏力，食少便溏，舌淡苔白。",
        "herbs": "人参(9g), 白术(9g), 茯苓(9g), 炙甘草(6g)",
        "usage_guide": "水煎服，日一剂。",
        "contraindications": "阴虚火旺者慎用。",
    },
    "六味地黄丸": {
        "name": "六味地黄丸", "description": "滋补肝肾。主治肝肾阴虚证。",
        "indications": "腰膝酸软，头晕目眩，耳鸣耳聋，盗汗遗精，消渴。",
        "herbs": "熟地黄(24g), 山茱萸(12g), 山药(12g), 泽泻(9g), 牡丹皮(9g), 茯苓(9g)",
        "usage_guide": "水煎服，日一剂。或为丸剂，每服9g。",
        "contraindications": "脾虚便溏者慎用。",
    },
    "逍遥散": {
        "name": "逍遥散", "description": "疏肝解郁，养血健脾。主治肝郁血虚脾弱证。",
        "indications": "两胁作痛，头痛目眩，口燥咽干，神疲食少，月经不调。",
        "herbs": "柴胡(12g), 当归(12g), 白芍(12g), 白术(12g), 茯苓(12g), 炙甘草(6g), 薄荷(3g), 生姜(3片)",
        "usage_guide": "水煎服，日一剂。",
        "contraindications": "",
    },
    "归脾汤": {
        "name": "归脾汤", "description": "益气补血，健脾养心。主治心脾气血两虚证。",
        "indications": "心悸怔忡，健忘失眠，盗汗虚热，食少体倦，面色萎黄。",
        "herbs": "白术(9g), 茯神(9g), 黄芪(12g), 龙眼肉(12g), 酸枣仁(12g), 人参(6g), 木香(6g), 炙甘草(3g), 当归(9g), 远志(6g)",
        "usage_guide": "水煎服，日一剂。",
        "contraindications": "",
    },
    "温胆汤": {
        "name": "温胆汤", "description": "理气化痰，清胆和胃。主治胆郁痰扰证。",
        "indications": "胆怯易惊，头眩心悸，心烦不眠，呕恶呃逆。",
        "herbs": "半夏(6g), 竹茹(6g), 枳实(6g), 陈皮(9g), 茯苓(9g), 炙甘草(3g), 生姜(5片), 大枣(1枚)",
        "usage_guide": "水煎服，日一剂。",
        "contraindications": "",
    },
    "酸枣仁汤": {
        "name": "酸枣仁汤", "description": "养血安神，清热除烦。主治肝血不足，虚热内扰证。",
        "indications": "虚烦失眠，心悸盗汗，头目眩晕，咽干口燥。",
        "herbs": "酸枣仁(15g), 甘草(3g), 知母(6g), 茯苓(6g), 川芎(6g)",
        "usage_guide": "水煎服，日一剂。",
        "contraindications": "",
    },
    "龙胆泻肝汤": {
        "name": "龙胆泻肝汤", "description": "清肝胆实火，利肝经湿热。",
        "indications": "头痛目赤，胁痛口苦，耳聋耳肿，阴肿阴痒。",
        "herbs": "龙胆草(6g), 黄芩(9g), 栀子(9g), 泽泻(12g), 木通(6g), 当归(3g), 生地黄(9g), 柴胡(6g), 生甘草(6g), 车前子(9g)",
        "usage_guide": "水煎服，日一剂。",
        "contraindications": "脾胃虚寒者慎用。",
    },
    "半夏泻心汤": {
        "name": "半夏泻心汤", "description": "寒热平调，消痞散结。主治寒热错杂之痞证。",
        "indications": "心下痞满，但满不痛，呕吐下利，舌苔腻微黄。",
        "herbs": "半夏(12g), 黄芩(9g), 干姜(9g), 人参(9g), 黄连(3g), 大枣(4枚), 炙甘草(9g)",
        "usage_guide": "水煎服，日一剂。",
        "contraindications": "",
    },
    "镇肝熄风汤": {
        "name": "镇肝熄风汤", "description": "镇肝熄风，滋阴潜阳。主治类中风。",
        "indications": "头目眩晕，目胀耳鸣，脑部热痛，面色如醉。",
        "herbs": "怀牛膝(30g), 生赭石(30g), 生龙骨(15g), 生牡蛎(15g), 生龟板(15g), 生杭芍(15g), 玄参(15g), 天冬(15g), 川楝子(6g), 生麦芽(6g), 茵陈(6g), 甘草(4g)",
        "usage_guide": "水煎服，日一剂。",
        "contraindications": "",
    },
    "理中丸": {
        "name": "理中丸", "description": "温中祛寒，补气健脾。主治脾胃虚寒证。",
        "indications": "脘腹疼痛，喜温喜按，呕吐下利，不欲饮食。",
        "herbs": "人参(9g), 干姜(9g), 白术(9g), 炙甘草(9g)",
        "usage_guide": "水煎服，日一剂。或为丸剂。",
        "contraindications": "阴虚内热者忌用。",
    },
    "补中益气汤": {
        "name": "补中益气汤", "description": "补中益气，升阳举陷。主治脾胃气虚证。",
        "indications": "饮食减少，体倦肢软，少气懒言，面色萎黄，大便稀溏。",
        "herbs": "黄芪(18g), 人参(6g), 白术(9g), 炙甘草(9g), 当归(3g), 陈皮(6g), 升麻(6g), 柴胡(6g)",
        "usage_guide": "水煎服，日一剂。",
        "contraindications": "阴虚火旺者忌用。",
    },
    "血府逐瘀汤": {
        "name": "血府逐瘀汤", "description": "活血祛瘀，行气止痛。主治胸中血瘀证。",
        "indications": "胸痛头痛，日久不愈，痛如针刺，固定不移。",
        "herbs": "桃仁(12g), 红花(9g), 当归(9g), 生地黄(9g), 牛膝(9g), 川芎(5g), 桔梗(5g), 赤芍(6g), 枳壳(6g), 甘草(3g), 柴胡(3g)",
        "usage_guide": "水煎服，日一剂。",
        "contraindications": "孕妇忌用。",
    },
    "通用调理方": {
        "name": "通用调理方", "description": "调和气血，平衡阴阳。用于日常调理。",
        "indications": "疲劳乏力，精神不振，食欲不佳。",
        "herbs": "黄芪(15g), 当归(10g), 白术(10g), 茯苓(10g), 甘草(5g)",
        "usage_guide": "水煎服，日一剂，早晚分服。",
        "contraindications": "感冒期间暂停服用。",
    },
}


def _build_herb_index():
    herb_to_prescriptions = {}
    for name, info in PRESCRIPTION_DB.items():
        herbs_str = info.get("herbs", "")
        herb_names = re.findall(r'[\u4e00-\u9fff]+', herbs_str)
        for herb in herb_names:
            if herb not in herb_to_prescriptions:
                herb_to_prescriptions[herb] = []
            herb_to_prescriptions[herb].append(name)
    return herb_to_prescriptions


HERB_TO_PRESCRIPTIONS = _build_herb_index()
ALL_HERB_NAMES = set(HERB_TO_PRESCRIPTIONS.keys())


class OCREngine:
    def __init__(self):
        self.reader = None
        self._init_paddleocr()
        self.ready = True

    def _init_paddleocr(self):
        try:
            import torch
            import paddle
            try:
                paddle.set_flags({"FLAGS_use_mkldnn": 0})
            except Exception:
                pass
            paddle.set_device("cpu")
            from paddleocr import PaddleOCR
            self.reader = PaddleOCR(
                lang="ch",
                use_doc_orientation_classify=False,
                use_doc_unwarping=False,
                use_textline_orientation=False,
                text_detection_model_name="PP-OCRv5_mobile_det",
                text_recognition_model_name="PP-OCRv5_mobile_rec",
                text_det_limit_side_len=960,
                text_det_limit_type="min",
                text_det_thresh=0.5,
            )
            print("[OCREngine] PaddleOCR loaded successfully (CPU mode)")
        except ImportError:
            print("[OCREngine] PaddleOCR not installed")

    def recognize(self, image_path: str) -> dict:
        if not image_path or not os.path.exists(image_path):
            return {"success": False, "error": "Image not found"}

        _, ext = os.path.splitext(image_path)
        if ext.lower() not in (".png", ".jpg", ".jpeg", ".bmp", ".tiff"):
            return {"success": False, "error": f"Unsupported format: {ext}"}

        if self.reader is None:
            return {"success": False, "error": "PaddleOCR not available", "recognized_text": ""}

        try:
            result = self.reader.ocr(image_path)
        except Exception as e:
            return {"success": False, "error": f"PaddleOCR failed: {e}"}

        if not result or len(result) == 0:
            recognized_text = ""
            return {
                "success": True,
                "prescription": {"name": "", "herbs": "", "description": "", "indications": "", "usage_guide": "", "contraindications": ""},
                "matched": False,
                "recognized_text": recognized_text,
                "message": "OCR未能识别出文字，请上传清晰的处方图片",
                "method": "paddleocr",
            }

        page = result[0]
        if isinstance(page, dict):
            texts = page.get("rec_texts", [])
            recognized_text = "".join(texts)
        else:
            texts = []
            for line in page:
                if line is None:
                    continue
                for word_info in line:
                    texts.append(word_info[1][0])
            recognized_text = "".join(texts)

        if not recognized_text.strip():
            return {
                "success": True,
                "prescription": {"name": "", "herbs": "", "description": "", "indications": "", "usage_guide": "", "contraindications": ""},
                "matched": False,
                "recognized_text": recognized_text,
                "message": "OCR未能识别出文字，请上传清晰的处方图片",
                "method": "paddleocr",
            }

        matched, matched_herbs = self._match_prescription_from_text(recognized_text)

        if matched:
            return {
                "success": True,
                "prescription": dict(matched),
                "matched": True,
                "recognized_text": recognized_text,
                "matched_herbs": matched_herbs,
                "method": "paddleocr",
            }
        return {
            "success": True,
            "prescription": {"name": "", "herbs": "", "description": "", "indications": "", "usage_guide": "", "contraindications": ""},
            "matched": False,
            "recognized_text": recognized_text,
            "matched_herbs": matched_herbs,
            "message": f"识别到文字「{recognized_text}」但未匹配到方剂，请手动填写药材组成",
            "method": "paddleocr",
        }

    @staticmethod
    def _match_prescription_from_text(recognized_text: str):
        if not recognized_text or not recognized_text.strip():
            return None, []

        scores = {}
        matched_herbs = []

        # 1. 方剂名称直接匹配（权重+10）
        for key in PRESCRIPTION_DB:
            if key in recognized_text:
                scores[key] = scores.get(key, 0) + 10

        # 2. 药材名称匹配（权重+1）
        found_herbs = set()
        for herb in ALL_HERB_NAMES:
            if herb in recognized_text and herb not in found_herbs:
                found_herbs.add(herb)
                matched_herbs.append(herb)
                for pname in HERB_TO_PRESCRIPTIONS[herb]:
                    scores[pname] = scores.get(pname, 0) + 1

        if not scores:
            return None, matched_herbs

        best = max(scores, key=scores.get)
        return PRESCRIPTION_DB[best], matched_herbs


# ============================================================
# FastAPI 应用
# ============================================================
ner: Optional[NEREngine] = None
syndrome: Optional[SyndromeEngine] = None
t5: Optional[T5RAGEngine] = None
recommend: Optional[RecommendEngine] = None
ocr: Optional[OCREngine] = None

ARTIFACTS_DIR = os.environ.get("ARTIFACTS_DIR", os.path.join(os.path.dirname(__file__), "artifacts"))


@asynccontextmanager
async def lifespan(app: FastAPI):
    # startup
    global ner, syndrome, t5, recommend, ocr
    ner_dir = os.path.join(ARTIFACTS_DIR, "ner_lora")
    syn_dir = os.path.join(ARTIFACTS_DIR, "syndrome_classifier")
    t5_dir = os.path.join(ARTIFACTS_DIR, "t5_rag_lora")
    rec_dir = os.path.join(ARTIFACTS_DIR, "recommendation")
    status = {}
    for name, loader in [("ner", lambda: NEREngine(ner_dir)),
                         ("syndrome", lambda: SyndromeEngine(syn_dir)),
                         ("t5", lambda: T5RAGEngine(t5_dir)),
                         ("recommend", lambda: RecommendEngine(rec_dir))]:
        try:
            globals()[name] = loader()
            status[name] = "loaded"
        except Exception as e:
            status[name] = f"failed: {e}"
    ocr = OCREngine()
    status["ocr"] = "loaded"
    print(f"[startup] Model load status: {json.dumps(status, ensure_ascii=False)}")
    yield
    # shutdown: nothing to clean up


app = FastAPI(title="TCM AI Inference Service", version="2.0.0", lifespan=lifespan)


# ---------- Request models ----------
class NERRequest(BaseModel):
    text: str

class SyndromeRequest(BaseModel):
    symptoms: List[str]
    top_k: int = 5

class RecommendRequest(BaseModel):
    history_article_ids: List[int] = []
    candidate_article_ids: List[int] = []

class RAGTurnRequest(BaseModel):
    symptoms: List[str] = []
    syndromes: List[dict] = []
    candidate_symptoms: List[str] = []
    dialog_history: List[dict] = []
    turn: int = 1

class OCRRequest(BaseModel):
    image_path: str


# ---------- Async endpoints (线程池卸载 CPU 推理) ----------
@app.get("/health")
async def health():
    return {
        "status": "ok",
        "models": {
            "ner": ner is not None and ner.ready,
            "syndrome": syndrome is not None and syndrome.ready,
            "t5_rag": t5 is not None and t5.ready,
            "recommend": recommend is not None and recommend.ready,
            "ocr": ocr is not None and ocr.ready,
        }
    }


@app.post("/ner/extract")
async def ner_extract(req: NERRequest):
    if ner is None:
        raise HTTPException(503, "NER model not loaded")
    entities = await asyncio.to_thread(ner.extract, req.text)
    return {"entities": entities}


@app.post("/syndrome/classify")
async def syndrome_classify(req: SyndromeRequest):
    if syndrome is None:
        raise HTTPException(503, "Syndrome model not loaded")
    results = await asyncio.to_thread(syndrome.classify, req.symptoms, req.top_k)
    return {"syndromes": results}


@app.post("/rag/turn")
async def rag_turn(req: RAGTurnRequest):
    if t5 is None:
        raise HTTPException(503, "T5-RAG model not loaded")
    result = await asyncio.to_thread(t5.generate, req.dict())
    return result


@app.post("/recommend")
async def recommend_articles(req: RecommendRequest):
    if recommend is None:
        raise HTTPException(503, "Recommend model not loaded")
    ranked = await asyncio.to_thread(recommend.recommend, req.history_article_ids, req.candidate_article_ids)
    return {"ranked": ranked}


@app.post("/ocr/recognize")
async def ocr_recognize(req: OCRRequest):
    if ocr is None:
        raise HTTPException(503, "OCR engine not loaded")
    result = await asyncio.to_thread(ocr.recognize, req.image_path)
    return result


# ---------- Entry point ----------
def main():
    global ARTIFACTS_DIR
    parser = argparse.ArgumentParser()
    parser.add_argument("--port", type=int, default=8000)
    parser.add_argument("--host", type=str, default="0.0.0.0")
    parser.add_argument("--artifacts", type=str, default=ARTIFACTS_DIR)
    args = parser.parse_args()
    ARTIFACTS_DIR = args.artifacts
    uvicorn.run(app, host=args.host, port=args.port, log_level="info")


if __name__ == "__main__":
    main()
