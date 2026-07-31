## 图谱与对话数据目录

### `quadruples.csv`（中医药症状-证候-方剂-药材四元组）
用于导入 Neo4j 知识图谱。CSV 表头：

`symptom,syndrome,prescription,herb`

### `anonymous_dialogs.jsonl`（匿名医患对话：用于 NER 训练）
每行一个 JSON，格式：
```json
{"tokens":["..."],"labels":["O","B-SYMPTOM","I-SYMPTOM"]}
```

### 其他数据文件
- `t5_train_data.jsonl` — T5 对话模型训练数据
- `articles.jsonl` — 科普文章种子数据
- `events.csv` — 用户行为事件（推荐模型训练）
- `smhb.xlsx` / `smsy.xlsx` / `smts.xlsx` — 外部中医药参考数据
