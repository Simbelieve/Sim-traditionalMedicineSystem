"""
处方 OCR 识别脚本 — PaddleOCR 版
输入（stdin JSON）：{"image_path": "..."}
输出（stdout JSON）：{"success": true, "prescription": {name, herbs, ...}, "recognized_text": "", "matched": bool}

架构：
  - 必须使用 PaddleOCR 做真实文字识别（不依赖文件名）
  - 将 OCR 识别文本作为唯一输入，匹配方剂名称和药材名称
  - PaddleOCR 不可用时返回 unmatched，不做文件名降级
"""
import argparse
import json
import sys
import os
import re

os.environ["FLAGS_use_mkldnn"] = "0"
os.environ["KMP_AFFINITY"] = "disabled"
from PIL import Image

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
    """构建药材→方剂反向索引：从 PRESCRIPTION_DB 中提取药材名"""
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


def init_ocr_reader():
    try:
        # 提前加载 torch，避免 modelscope→torch 链加载时 DLL 冲突
        import torch
        import paddle
        try:
            paddle.set_flags({"FLAGS_use_mkldnn": 0})
        except Exception:
            pass
        paddle.set_device("cpu")
        from paddleocr import PaddleOCR
        reader = PaddleOCR(
            lang="ch",
            use_doc_orientation_classify=False,
            use_doc_unwarping=False,
            use_textline_orientation=False,
            text_det_limit_side_len=960,
            text_det_limit_type="min",
            text_det_thresh=0.5,
        )
        print("[OCR] PaddleOCR loaded successfully (CPU mode)", file=sys.stderr)
        return reader
    except ImportError:
        print("[OCR] PaddleOCR not available", file=sys.stderr)
        return None


def ocr_image(reader, image_path):
    if reader is None:
        return ""
    try:
        result = reader.ocr(image_path)
        if not result or len(result) == 0:
            return ""
        page = result[0]
        if isinstance(page, dict):
            texts = page.get("rec_texts", [])
            return "".join(texts)
        texts = []
        for line in page:
            if line is None:
                continue
            for word_info in line:
                texts.append(word_info[1][0])
        return "".join(texts)
    except Exception as e:
        print(f"[OCR] Recognition failed: {e}", file=sys.stderr)
        return ""


def match_prescription_from_text(recognized_text):
    """
    仅基于 OCR 识别文本匹配方剂，不依赖文件名。
    匹配策略：
      1. 方剂名称匹配（高权重）
      2. 药材名称匹配（低权重，交叉验证）
    返回 (matched_prescription_dict, matched_herb_names)
    """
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


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--model", default="", help="Reserved")
    args, _ = ap.parse_known_args()

    raw = sys.stdin.buffer.read().decode("utf-8")
    payload = json.loads(raw)
    image_path = payload.get("image_path", "")

    if not image_path or not os.path.exists(image_path):
        result = {"success": False, "error": "Image not found"}
        sys.stdout.buffer.write((json.dumps(result, ensure_ascii=False) + "\n").encode("utf-8"))
        return

    _, ext = os.path.splitext(image_path)
    if ext.lower() not in (".png", ".jpg", ".jpeg", ".bmp", ".tiff"):
        result = {"success": False, "error": f"Unsupported format: {ext}"}
        sys.stdout.buffer.write((json.dumps(result, ensure_ascii=False) + "\n").encode("utf-8"))
        return

    reader = init_ocr_reader()
    if reader is None:
        result = {
            "success": False,
            "error": "PaddleOCR not available",
            "recognized_text": "",
        }
        sys.stdout.buffer.write((json.dumps(result, ensure_ascii=False) + "\n").encode("utf-8"))
        return

    recognized_text = ocr_image(reader, image_path)
    if not recognized_text.strip():
        result = {
            "success": True,
            "prescription": {"name": "", "herbs": "", "description": "", "indications": "", "usage_guide": "", "contraindications": ""},
            "matched": False,
            "recognized_text": recognized_text,
            "message": "OCR未能识别出文字，请上传清晰的处方图片",
            "method": "paddleocr",
        }
        sys.stdout.buffer.write((json.dumps(result, ensure_ascii=False) + "\n").encode("utf-8"))
        return

    matched, matched_herbs = match_prescription_from_text(recognized_text)

    if matched:
        result = {
            "success": True,
            "prescription": {k: v for k, v in matched.items()},
            "matched": True,
            "recognized_text": recognized_text,
            "matched_herbs": matched_herbs,
            "method": "paddleocr",
        }
    else:
        result = {
            "success": True,
            "prescription": {"name": "", "herbs": "", "description": "", "indications": "", "usage_guide": "", "contraindications": ""},
            "matched": False,
            "recognized_text": recognized_text,
            "matched_herbs": matched_herbs,
            "message": f"识别到文字「{recognized_text}」但未匹配到方剂，请手动填写药材组成",
            "method": "paddleocr",
        }

    sys.stdout.buffer.write((json.dumps(result, ensure_ascii=False) + "\n").encode("utf-8"))


if __name__ == "__main__":
    main()
