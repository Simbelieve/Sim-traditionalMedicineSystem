import csv
import random

random.seed(42)
users = [f"user_{i}" for i in range(1, 101)]
articles = list(range(1, 60))
event_types = ["CLICK", "VIEW", "CLICK", "VIEW", "VIEW"]

rows = [("user_id", "article_id", "event_type")]
for user in users:
    n = random.randint(5, 20)
    chosen = random.sample(articles, min(n, len(articles)))
    for aid in chosen:
        rows.append((user, aid, random.choice(event_types)))

with open("C:/Users/dd672/Desktop/MedicineSystem/data/graph/events.csv", "w", encoding="utf-8", newline="") as f:
    writer = csv.writer(f)
    writer.writerows(rows)

print(f"Generated {len(rows) - 1} events")
