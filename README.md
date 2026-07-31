# 中医药智能问诊平台 / TCM Intelligent Consultation Platform

基于深度学习的全栈中医药科普推荐与在线问诊系统，集成知识图谱、大语言模型与协同过滤，提供从症状采集、证候预测到方剂推荐的完整中医诊疗辅助流程。

## 技术栈 / Tech Stack

| 层级 | 技术 |
|------|------|
| **后端框架** | Spring Boot 3.5 + MyBatis (Java 17) |
| **前端框架** | Vue 3 + TypeScript + Vite 8 |
| **图数据库** | Neo4j 5 (知识图谱持久化) |
| **关系数据库** | MySQL 8.4 |
| **缓存** | Redis 7 |
| **AI 推理** | FastAPI + PyTorch (BERT-wwm-ext, T5, Wide&Deep) |
| **OCR** | PaddleOCR (PP-OCRv5, 处方影像识别) |
| **认证鉴权** | Spring Security + JWT |
| **实时通信** | WebSocket (多轮问诊对话) |
| **支付** | 微信支付 V3 API |

## 系统架构 / Architecture

```
┌──────────┐     ┌──────────────────────────────────────────┐
│  Browser │────▶│  Vite Dev Server (:5173)                  │
│  用户端   │     │                                          │
└──────────┘     │  /api/* ──▶ Spring Boot :8080             │
                 │                ──▶ MyBatis ──▶ MySQL      │
                 │                ──▶ Neo4j Driver ──▶ Neo4j │
                 │                ──▶ HTTP ──▶ AI :8000      │
                 │  /ws/*  ──▶ WebSocket 多轮问诊              │
                 └──────────────────────────────────────────┘
```

**AI 推理服务** (FastAPI :8000) 包含 5 个推理引擎：

| 引擎 | 模型 | 功能 |
|------|------|------|
| NER Engine | RoBERTa + CRF + LoRA | 4类中医药实体识别 (基于 `uer/roberta-base-chinese-extractive-qa`) |
| Syndrome Engine | BERT + CNN | 多标签证候分类 (128类) |
| Dialogue Engine | T5 LoRA + KG 检索 | 生成式问诊对话 |
| Recommend Engine | Wide&Deep MLP + 协同过滤 | 个性化科普文章推荐 |
| OCR Engine | PaddleOCR PP-OCRv5 | 处方图片结构化识别 |

## 项目结构 / Project Structure

```
├── ai/                        # AI 推理微服务 (Python/FastAPI)
│   ├── serve_api.py           # FastAPI 入口，加载全部推理引擎
│   ├── train_*.py             # 训练脚本 (NER, 证候分类, T5 对话, 推荐)
│   ├── infer_*.py             # 推理脚本 (命令行 / HTTP 双模式)
│   ├── evaluate_*.py          # 评测脚本
│   └── artifacts/             # 训练产物 (LoRA 权重、词表、标签映射)
├── backend/                   # Spring Boot 后端 (Java/Maven)
│   └── src/main/java/com/medicinesystem/
│       ├── ai/                # AI 服务桥接 (PythonBridge, NER, 证候分类, RAG 对话)
│       ├── graph/             # Neo4j 知识图谱查询与导入
│       ├── recommend/         # 个性化推荐服务
│       ├── kb/                # 科普文章管理 (CRUD + 评论 + 收藏)
│       ├── medical/           # 问诊与复诊 (AI 初诊 → 医生审核)
│       ├── prescription/      # 处方模板库
│       ├── payment/           # 微信支付 V3
│       ├── health/            # 用户健康档案
│       ├── auth/              # 登录注册 (JWT)
│       ├── security/          # Spring Security + 角色鉴权
│       ├── ws/                # WebSocket 多轮问诊
│       ├── privacy/           # 数据脱敏
│       └── config/            # 系统配置 (Neo4j, Redis, 线程池等)
├── frontend/                  # Vue 3 + TypeScript 前端
│   └── src/
│       ├── views/chat/        # 智能问诊 (症状树输入 + 证候热力图 + 多轮对话)
│       ├── views/doctor/      # 医生工作台 (审核 AI 诊断结果)
│       ├── views/kb/          # 科普文章列表
│       ├── views/recommend/   # 个性化推荐
│       ├── views/prescription/# 处方模板库
│       ├── views/payment/     # 支付中心
│       ├── views/profile/     # 用户健康档案
│       └── router/            # 路由配置 + 权限守卫
├── data/                      # 数据文件
│   ├── graph/quadruples.csv   # 5000+ 条 "症状-证候-方剂-药材" 四元组
│   ├── graph/anonymous_dialogs.jsonl  # 3000+ 条匿名问诊对话 (NER 训练数据)
│   └── uploads/               # OCR 处方图片上传
└── logs/                      # 运行日志
```

## 快速开始 / Quick Start

### 前置要求

- JDK 17+
- Node.js 22+
- Python 3.10+ (CUDA 可选)
- MySQL 8.4+
- Redis 7+
- Neo4j 5+

### 启动步骤

**1. 启动 AI 推理服务**

```bash
cd ai
pip install -r requirements.txt -r requirements-serve.txt
python serve_api.py
```

**2. 启动后端**

```bash
cd backend
./mvnw spring-boot:run
```

**3. 启动前端**

```bash
cd frontend
npm install
npm run dev
```

前端开发服务器默认运行在 `http://localhost:5173`，API 请求已通过 Vite 代理转发至后端 `:8080`。

## 知识图谱 / Knowledge Graph

基于 Neo4j 图数据库构建中医四元组知识图谱：

```
(Symptom 症状) --[:INDICATES]--> (Syndrome 证候) --[:MATCHES]--> (Prescription 方剂) --[:CONTAINS]--> (Herb 药材)
```

- **规模**: 5000+ 四元组
- **查询**: Cypher 图遍历，支持 `症状 → 证候 → 方剂 → 药材` 完整链路检索
- **导入**: `POST /api/graph/import` 从 CSV 批量导入 Neo4j

## 核心功能 / Core Features

### 1. 智能问诊 / Intelligent Consultation

- **症状树输入**: 前端提供可点选的层级症状树组件 (`SymptomTree.vue`)，支持关键字搜索与多选
- **多轮对话**: 基于 WebSocket 的实时问诊 (`RagWebSocketHandler`)，T5 + 知识图谱检索增强生成
- **证候预测**: BERT + CNN 多标签分类，输出证候可信度热力图 (`Heatmap.vue`)
- **方剂推荐**: 知识图谱回溯检索匹配方剂与药材
- **医生审核**: AI 生成 `DRAFT_AI` 初诊，医生通过工作台 (`DoctorDesk.vue`) 进行二次确认或驳回

### 2. 科普推荐 / Article Recommendation

- **个性化推荐**: Wide&Deep MLP 内容特征 + 协同过滤用户行为 (`RecommendService.java`)
- **文章管理**: 支持图文富文本草稿/发布管理，分类标签检索
- **用户互动**: 收藏 (`KbFavorite`)、评论 (`KbComment`)、点击事件追踪 (`KbUserEvent`)
- **健康建议**: 症状-健康建议匹配引擎 (`SymptomHealthAdviceService`)

### 3. 处方模板 / Prescription Templates

- 中医方剂参考库，包含药材组成、功效主治、禁忌等结构化字段
- 支持 OCR 识别处方图片 (`PaddleOCR`) 并自动匹配方剂名称

### 4. 数据安全与合规 / Security & Privacy

- **JWT 鉴权**: 无状态 Token，患者/医生角色分离，细粒度权限控制 (`@PreAuthorize`)
- **数据脱敏**: 手机号、邮箱、身份证号自动脱敏 (`Desensitizer.java`)
- **日志追踪**: 请求级 TraceLogFilter 全链路追踪
- **密码加密**: BCrypt 哈希存储

### 5. 微信支付 / WeChat Pay

- 双模式支付：模拟模式 (`PayService.java`，默认） + 微信支付 V3 API (`WeChatPayService.java`，需配置后启用）
- 支持下单、支付回调、订单状态同步 (`CREATED → PAID → FAILED`)

## API 文档 / API Overview

| 模块 | 基础路径 | 说明 |
|------|----------|------|
| 认证 | `/api/auth/**` | 登录、注册、Token 刷新 |
| 问诊 | `/api/medical/**` | AI 初诊 + 医生审核 + 复诊 |
| 知识图谱 | `/api/graph/**` | 图谱查询、导入、Cypher 只读 |
| 科普文章 | `/api/kb/**` | 文章 CRUD、评论、收藏、事件追踪 |
| 推荐 | `/api/recommend/**` | 个性化推荐排序 |
| 处方 | `/api/prescriptions/**` | 处方模板管理 + OCR 识别 |
| 支付 | `/api/pay/**` | 微信支付下单与回调 |
| 用户 | `/api/health-profile/**` | 健康档案管理 |
| AI 推理 | `/api/ai/**`、`/api/rag/**` | NER、证候分类、RAG 对话 |
| WebSocket | `/ws/rag` | 实时多轮问诊对话 |

**鉴权说明**：
- 公开（无需登录）：`/api/health`、`/api/auth/login`、`/api/auth/register`、`GET /api/kb/articles/**`、`GET /api/graph/**`、`/ws/**`
- 所有其他接口需要登录（Bearer Token）
- POST/PUT/DELETE `/api/kb/articles/**` 需要 DOCTOR 角色
- `/api/pay/**` 需要 PATIENT 角色

## AI 模型 / AI Models

| 模型 | 基座 | 微调方式 | 部署方式 |
|------|------|----------|----------|
| RoBERTa+CRF (NER) | `uer/roberta-base-chinese-extractive-qa` | LoRA | FastAPI 持久化 |
| BERT+CNN (证候分类) | `hfl/chinese-bert-wwm-ext` | 全参数微调 | FastAPI 持久化 |
| T5 LoRA (对话) | `google/flan-t5-small` | LoRA Adapter | FastAPI 持久化 |
| Wide&Deep (推荐) | 自定义 MLP | 全参数训练 | 离线评分 + 在线融合 |
| PaddleOCR (处方识别) | PP-OCRv5 | 预训练 | 按需加载 |

## 配置说明 / Configuration

项目不提交数据库密码、JWT 密钥或支付密钥，敏感配置一律通过环境变量注入。

后端默认启用 `local` profile。本地开发时，复制
`backend/src/main/resources/application-local.example.yml` 为
`backend/src/main/resources/application-local.yml`，填入本机密码即可；
该文件已被 `.gitignore` 排除，不会上传。

部署或 CI 环境可直接设置以下环境变量：

| 环境变量 | 说明 |
|----------|------|
| `DB_USERNAME` | MySQL 用户名，默认 `root` |
| `DB_PASSWORD` | MySQL 密码，必填 |
| `NEO4J_USERNAME` | Neo4j 用户名，默认 `neo4j` |
| `NEO4J_PASSWORD` | Neo4j 密码，必填 |
| `JWT_SECRET` | JWT 签名密钥，建议使用 32 字符以上随机串，必填 |
| `JWT_EXPIRATION_SECONDS` | Token 有效期，默认 `7200` |
| `AI_SERVICE_BASE_URL` | AI 推理服务地址，默认 `http://localhost:8000` |
| `WECHAT_PAY_ENABLED` | 是否启用微信支付，默认 `false` |
| `WECHAT_APP_ID` / `WECHAT_MCH_ID` / `WECHAT_API_KEY` / `WECHAT_MCH_SERIAL_NO` / `WECHAT_PRIVATE_KEY_PATH` | 微信支付 V3 商户配置，启用时必填 |

## 开发 / Development

```bash
# 后端
cd backend && ./mvnw spring-boot:run

# 前端 (开发热重载)
cd frontend && npm run dev

# AI 服务 (开发模式)
cd ai && python serve_api.py
```

前后端开发相对独立，Vite 已配置代理规则 (`vite.config.ts`) 将 `/api` 和 `/ws` 转发至 `http://localhost:8080`。
