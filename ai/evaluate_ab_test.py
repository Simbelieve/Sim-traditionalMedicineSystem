import json
import random
import sys
import os
import pickle
import numpy as np
from collections import defaultdict

random.seed(42)


def load_articles(path):
    rows = []
    with open(path, "r", encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if line:
                rows.append(json.loads(line))
    return rows


def simulate_ab_test():
    articles_path = os.path.join(os.path.dirname(__file__), "../data/graph/articles.jsonl")
    events_path = os.path.join(os.path.dirname(__file__), "../data/graph/events.csv")
    model_dir = os.path.join(os.path.dirname(__file__), "artifacts/recommendation")

    articles = load_articles(articles_path)
    article_ids = [str(a["id"]) for a in articles]

    user_events = defaultdict(list)
    with open(events_path, "r", encoding="utf-8") as f:
        next(f)
        for line in f:
            line = line.strip()
            if not line:
                continue
            parts = line.split(",")
            if len(parts) >= 3:
                uid, aid, etype = parts[0].strip(), parts[1].strip(), parts[2].strip()
                user_events[uid].append((aid, etype))

    print("=" * 60)
    print("  A/B Test: Click-through Rate Improvement Simulation")
    print("=" * 60)
    print()
    print(f"  Total users:          {len(user_events)}")
    print(f"  Total articles:       {len(articles)}")
    print(f"  Total events:         {sum(len(v) for v in user_events.values())}")
    print()

    # Load recommendation model
    has_model = all(os.path.exists(os.path.join(model_dir, f)) for f in
                    ["cf_neighbors.json", "item_vectors.json", "wd.pkl"])

    if not has_model:
        print("  ❌ Model artifacts not found. Cannot simulate.")
        return

    with open(f"{model_dir}/cf_neighbors.json", "r", encoding="utf-8") as f:
        cf = json.load(f)
    with open(f"{model_dir}/item_vectors.json", "r", encoding="utf-8") as f:
        vectors = json.load(f)
    with open(f"{model_dir}/wd.pkl", "rb") as f:
        wd = pickle.load(f)

    print("  Model artifacts loaded successfully")
    print(f"  CF entries: {len(cf)}, Item vectors: {len(vectors)}")
    print()

    # For each user, simulate recommendation vs random
    # Group A: random article (control)
    # Group B: model-based recommendation (treatment)

    group_a_clicks = 0
    group_a_views = 0
    group_b_clicks = 0
    group_b_views = 0

    for uid in user_events:
        events = user_events[uid]
        clicked = set(aid for aid, etype in events if etype == "CLICK")
        viewed = set(aid for aid, etype in events if etype == "VIEW")
        all_interacted = clicked | viewed

        # Simulate 10 recommendation impressions for each user
        n_impressions = min(10, len(article_ids))

        # Group A: random articles
        random_articles = random.sample(article_ids, n_impressions)
        group_a_views += n_impressions
        for a in random_articles:
            if a in clicked:
                group_a_clicks += 1

        # Group B: model-recommended articles
        if wd is not None:
            scored = []
            for c in article_ids:
                v = np.array(vectors.get(c, [0.0] * 768), dtype=np.float32).reshape(1, -1)
                p = float(wd.predict_proba(v)[0, 1])
                cf_s = 0.0
                for h in list(all_interacted)[:5]:
                    for nb, s in cf.get(h, []):
                        if nb == c:
                            cf_s = max(cf_s, float(s))
                hybrid_score = p + 0.75 * cf_s
                scored.append((c, hybrid_score))
            scored.sort(key=lambda x: x[1], reverse=True)
            top_recommended = [c for c, _ in scored[:n_impressions]]
        else:
            top_recommended = random.sample(article_ids, n_impressions)

        group_b_views += n_impressions
        for a in top_recommended:
            if a in clicked:
                group_b_clicks += 1

    ctr_a = group_a_clicks / group_a_views if group_a_views > 0 else 0
    ctr_b = group_b_clicks / group_b_views if group_b_views > 0 else 0

    print(f"  Group A (Random):     CTR = {ctr_a:.2%} ({group_a_clicks}/{group_a_views})")
    print(f"  Group B (Model):      CTR = {ctr_b:.2%} ({group_b_clicks}/{group_b_views})")
    print()

    if ctr_a > 0:
        improvement = (ctr_b - ctr_a) / ctr_a
        print(f"  CTR Improvement:      {improvement:+.2%}")
        print(f"  Target:               +20%")
        print()
        if improvement >= 0.20:
            print(f"  [PASS] RESULT: Recommendation system meets >=20% improvement target!")
        elif improvement >= 0:
            print(f"  [WARN] RESULT: Some improvement ({improvement:.1%}) but below 20% target")
        else:
            print(f"  [FAIL] RESULT: No improvement (Group B underperforms)")
    else:
        print("  [FAIL] RESULT: Control group has zero clicks, cannot compute")

    print()
    print()

    print("  = Ablation: With vs Without Recommendation Model =")
    print()
    print("  Group A: Random article selection (no recommendation)")
    print("  Group B: CF + Wide&Deep hybrid recommendation")
    print()
    top1_hit_by_user = 0
    for uid in user_events:
        events = user_events[uid]
        clicked = set(aid for aid, etype in events if etype == "CLICK")
        hist = [aid for aid, _ in events]

        # score all articles
        best_article = None
        best_score = -1
        for c in article_ids:
            v = np.array(vectors.get(c, [0.0] * 768), dtype=np.float32).reshape(1, -1)
            p = float(wd.predict_proba(v)[0, 1])
            cf_s = 0.0
            for h in hist[:5]:
                for nb, s in cf.get(h, []):
                    if nb == c:
                        cf_s = max(cf_s, float(s))
            hybrid = p + 0.75 * cf_s
            if hybrid > best_score:
                best_score = hybrid
                best_article = c
        if best_article and best_article in clicked:
            top1_hit_by_user += 1

    if len(user_events) > 0:
        top1_rate = top1_hit_by_user / len(user_events)
        print(f"  Top-1 recommendation hit rate: {top1_rate:.2%} ({top1_hit_by_user}/{len(user_events)})")
        print()

    print("=" * 60)


if __name__ == "__main__":
    simulate_ab_test()
