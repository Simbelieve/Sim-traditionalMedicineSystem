import json
import pickle
import sys
import os
from collections import defaultdict

import numpy as np
from sklearn.metrics import roc_auc_score, precision_recall_curve, auc


def load_jsonl(path):
    rows = []
    with open(path, "r", encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if line:
                rows.append(json.loads(line))
    return rows


def evaluate():
    model_dir = os.path.join(os.path.dirname(__file__), "artifacts/recommendation")
    events_path = os.path.join(os.path.dirname(__file__), "../data/graph/events.csv")
    articles_path = os.path.join(os.path.dirname(__file__), "../data/graph/articles.jsonl")

    with open(f"{model_dir}/cf_neighbors.json", "r", encoding="utf-8") as f:
        cf = json.load(f)
    with open(f"{model_dir}/item_vectors.json", "r", encoding="utf-8") as f:
        vectors = json.load(f)
    with open(f"{model_dir}/wd.pkl", "rb") as f:
        wd = pickle.load(f)

    articles = load_jsonl(articles_path)
    all_article_ids = [str(a["id"]) for a in articles]

    user_events = defaultdict(list)
    with open(events_path, "r", encoding="utf-8") as f:
        next(f)
        for line in f:
            line = line.strip()
            if not line:
                continue
            parts = line.split(",")
            if len(parts) >= 3:
                uid, aid, etype = parts[0], parts[1], parts[2]
                user_events[uid].append((aid, etype))

    users = list(user_events.keys())
    split = int(len(users) * 0.8)
    train_users = set(users[:split])
    eval_users = set(users[split:])

    y_true = []
    y_score = []

    def cf_score(candidate, user_hist):
        best = 0.0
        for h in user_hist:
            for nb, s in cf.get(h, []):
                if nb == candidate:
                    best = max(best, float(s))
        return best

    for uid in eval_users:
        events = user_events[uid]
        clicked = set()
        for aid, etype in events:
            if etype == "CLICK":
                clicked.add(aid)

        user_hist = [aid for aid, _ in events]
        for c in all_article_ids:
            v = np.array(vectors.get(c, [0.0] * 768), dtype=np.float32).reshape(1, -1)
            p = float(wd.predict_proba(v)[0, 1])
            s = p + 0.75 * cf_score(c, user_hist)
            y_true.append(1 if c in clicked else 0)
            y_score.append(s)

    if len(set(y_true)) > 1:
        auc_score = roc_auc_score(y_true, y_score)
        precisions, recalls, _ = precision_recall_curve(y_true, y_score)
        pr_auc = auc(recalls, precisions)
    else:
        auc_score = 0.0
        pr_auc = 0.0

    print()
    print("=== Recommendation Evaluation ===")
    print(f"Total eval users: {len(eval_users)}")
    print(f"Total eval samples: {len(y_true)}")
    print(f"Positive rate: {sum(y_true) / len(y_true):.3f}")
    print(f"ROC-AUC:  {auc_score:.4f}")
    print(f"PR-AUC:   {pr_auc:.4f}")
    print()

    print("=== Click-through Rate Analysis ===")
    print(f"Training users: {len(train_users)}")
    print(f"Eval users: {len(eval_users)}")
    print()

    y_pred = [1 if s > 0.5 else 0 for s in y_score]
    pred_pos = sum(y_pred)
    actual_pos = sum(y_true)
    if pred_pos > 0:
        precision = sum(1 for i in range(len(y_true)) if y_pred[i] == 1 and y_true[i] == 1) / pred_pos
        print(f"Precision@top: {precision:.3f}")
    if actual_pos > 0:
        recall = sum(1 for i in range(len(y_true)) if y_pred[i] == 1 and y_true[i] == 1) / actual_pos
        print(f"Recall@top:    {recall:.3f}")
    print()


if __name__ == "__main__":
    evaluate()
