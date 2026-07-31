<template>
  <div class="chat-page">
    <div class="grid">
      <!-- 左侧：症状选择 -->
      <section class="panel symptom-panel">
        <SymptomTree v-model="selectedSymptoms" />
        <div class="actions">
          <button
            type="button"
            class="btn btn-primary"
            @click="connectWs"
            :disabled="wsConnected"
          >
            <span v-if="wsConnected">✓ 已连接</span>
            <span v-else>🔗 连接问诊服务</span>
          </button>
          <button
            type="button"
            class="btn btn-success"
            @click="startConsult"
            :disabled="!wsConnected || selectedSymptoms.length === 0 || isWaiting"
          >
            🚀 开始问诊
          </button>
        </div>
      </section>

      <!-- 右侧：多轮问诊对话 -->
      <section class="panel chat-panel">
        <!-- 顶部状态栏 -->
        <div class="chat-header">
          <div class="chat-header-left">
            <span class="status-dot" :class="{ online: wsConnected }"></span>
            <span class="chat-title">AI 中医问诊</span>
          </div>
          <div class="chat-header-right">
            <span class="turn-badge" v-if="messages.length > 0">第 {{ turnCount }} 轮</span>
            <button
              v-if="messages.length > 0"
              class="btn-reset"
              @click="resetChat"
              title="重新问诊"
            >
              🔄 重置
            </button>
          </div>
        </div>

        <!-- 消息列表 -->
        <div ref="msgListRef" class="chat-messages">
          <!-- 空状态 -->
          <div v-if="messages.length === 0 && !isWaiting" class="chat-empty">
            <div class="empty-illustration">🩺</div>
            <div class="empty-title">中医智能问诊</div>
            <div class="empty-desc">
              请在左侧选择您的症状，<br />点击「开始问诊」发起 AI 诊断
            </div>
          </div>

          <!-- 消息气泡列表 -->
          <div
            v-for="msg in messages"
            :key="msg.id"
            :class="['msg-row', msg.role]"
          >
            <!-- 用户消息 -->
            <template v-if="msg.role === 'user'">
              <div class="msg-bubble user-bubble">
                <div v-if="msg.type === 'symptoms'" class="user-symptoms">
                  <div class="symptom-intro">我的症状：</div>
                  <div class="symptom-tag-list">
                    <span v-for="s in msg.symptoms" :key="s" class="symptom-tag-chip">
                      {{ s }}
                    </span>
                  </div>
                </div>
                <div v-else class="user-text">{{ msg.content }}</div>
              </div>
              <div class="msg-avatar user-avatar">
                {{ userInitial() }}
              </div>
            </template>

            <!-- AI 消息 -->
            <template v-else>
              <div class="msg-avatar ai-avatar">🤖</div>
              <div class="msg-body">
                <div class="msg-bubble ai-bubble">
                  <div v-if="msg.content" class="ai-question">{{ msg.content }}</div>
                  <div v-else-if="isWaiting && msg === messages[messages.length - 1]" class="ai-thinking">
                    <span class="thinking-dot"></span>
                    <span class="thinking-dot"></span>
                    <span class="thinking-dot"></span>
                  </div>
                </div>

                <!-- 分析结果卡片（展开/折叠） -->
                <div
                  v-if="msg.heatmap && msg.heatmap.length > 0"
                  class="analysis-card"
                >
                  <div class="analysis-toggle" @click="msg._expanded = !msg._expanded">
                    <span>{{ msg._expanded ? '▼' : '▶' }} 诊断分析结果</span>
                    <span class="analysis-badge">{{ msg.heatmap.length }} 证候</span>
                  </div>
                  <div v-if="msg._expanded" class="analysis-body">
                    <Heatmap :items="msg.heatmap" />
                    <div v-if="msg.prescriptions && msg.prescriptions.length > 0" class="prescription-inline">
                      <div class="prescription-inline-title">💊 推荐方剂</div>
                      <div v-for="(p, idx) in msg.prescriptions" :key="idx" class="prescription-inline-item">
                        <span class="pi-name">{{ p.name }}</span>
                        <span class="pi-meta">{{ p.syndrome || '' }} · {{ Math.round((p.confidence || 0) * 100) }}%</span>
                        <span v-if="p.herbs?.length" class="pi-herbs">{{ (p.herbs as string[]).join('、') }}</span>
                      </div>
                    </div>
                  </div>
                </div>
              </div>
            </template>
          </div>

          <!-- 等待 AI 回复时的占位气泡 -->
          <div v-if="isWaiting && messages.length > 0 && messages[messages.length - 1].role === 'user'" class="msg-row ai">
            <div class="msg-avatar ai-avatar">🤖</div>
            <div class="msg-body">
              <div class="msg-bubble ai-bubble">
                <div class="ai-thinking">
                  <span class="thinking-dot"></span>
                  <span class="thinking-dot"></span>
                  <span class="thinking-dot"></span>
                </div>
              </div>
            </div>
          </div>

          <!-- 连接错误 -->
          <div v-if="!wsConnected && messages.length > 0" class="chat-disconnected">
            <span>⚠️ 连接已断开</span>
            <button class="btn-reconnect" @click="connectWs">重新连接</button>
          </div>
        </div>

        <!-- 底部输入区 -->
        <div class="chat-input-bar" v-if="wsConnected && messages.length > 0">
          <input
            v-model="inputText"
            type="text"
            class="chat-input"
            placeholder="回复 AI 的追问，例如「是的，有这种情况」…"
            :disabled="isWaiting"
            @keydown.enter="sendReply"
          />
          <button
            class="btn-send"
            :disabled="!inputText.trim() || isWaiting"
            @click="sendReply"
          >
            发送
          </button>
        </div>
      </section>
    </div>

    <!-- Toast 通知 -->
    <TransitionGroup name="toast" tag="div" class="toast-container">
      <div v-for="msg in toasts" :key="msg.id" :class="['toast', msg.type]">
        {{ msg.text }}
      </div>
    </TransitionGroup>
  </div>
</template>

<script setup lang="ts">
import { nextTick, ref, watch } from "vue";
import Heatmap, { type HeatmapItem } from "./Heatmap.vue";
import SymptomTree from "./SymptomTree.vue";

/* ======== 类型定义 ======== */

interface ChatMessage {
  id: string;
  role: "user" | "ai";
  type: "symptoms" | "text" | "question";
  content: string;
  symptoms?: string[];
  heatmap?: HeatmapItem[];
  prescriptions?: any[];
  timestamp: number;
  _expanded?: boolean;
}

/* ======== 状态 ======== */

const selectedSymptoms = ref<string[]>([]);
const inputText = ref("");
const msgListRef = ref<HTMLDivElement | null>(null);

const messages = ref<ChatMessage[]>([]);
const isWaiting = ref(false);
const wsConnected = ref(false);
const sessionId = ref("");
const turnCount = ref(0);

let socket: WebSocket | null = null;
let msgIdCounter = 0;
let resultTimer: ReturnType<typeof setTimeout> | null = null;

const userId = () => localStorage.getItem("userId") || "anonymous";
const userName = () => localStorage.getItem("userName") || "用户";
const userInitial = () => (userName().charAt(0) || "我").toUpperCase();

/* ======== Toast ======== */

type Toast = { id: number; text: string; type: string };
const toasts = ref<Toast[]>([]);
let toastId = 0;

function addToast(text: string, type = "info") {
  const id = ++toastId;
  toasts.value.push({ id, text, type });
  setTimeout(() => {
    toasts.value = toasts.value.filter((t) => t.id !== id);
  }, type === "error" ? 6000 : 3000);
}

/* ======== 消息辅助 ======== */

function nextMsgId() {
  return "msg_" + ++msgIdCounter + "_" + Date.now();
}

function addUserMessage(type: "symptoms" | "text", content: string, symptoms?: string[]) {
  messages.value.push({
    id: nextMsgId(),
    role: "user",
    type,
    content,
    symptoms,
    timestamp: Date.now(),
  });
}

function addAiMessage(
  question: string,
  heatmap?: HeatmapItem[],
  prescriptions?: any[]
) {
  const msg: ChatMessage = {
    id: nextMsgId(),
    role: "ai",
    type: "question",
    content: question,
    heatmap: heatmap?.length ? heatmap : undefined,
    prescriptions: prescriptions?.length ? prescriptions : undefined,
    timestamp: Date.now(),
    _expanded: !!heatmap?.length,
  };
  messages.value.push(msg);
  turnCount.value++;
}

function scrollToBottom() {
  nextTick(() => {
    if (msgListRef.value) {
      msgListRef.value.scrollTop = msgListRef.value.scrollHeight;
    }
  });
}

watch(messages, scrollToBottom, { deep: true });
watch(isWaiting, (v) => {
  if (v) scrollToBottom();
});

/* ======== WebSocket ======== */

function connectWs() {
  if (socket && socket.readyState === WebSocket.OPEN) return;

  const proto = location.protocol === "https:" ? "wss" : "ws";
  const url = `${proto}://${location.host}/ws/rag`;
  socket = new WebSocket(url);

  socket.addEventListener("open", () => {
    wsConnected.value = true;
    addToast("✓ 已连接到问诊服务", "success");
  });

  socket.addEventListener("close", () => {
    wsConnected.value = false;
    isWaiting.value = false;
    if (resultTimer) {
      clearTimeout(resultTimer);
      resultTimer = null;
    }
    addToast("✗ 连接断开", "error");
  });

  socket.addEventListener("error", (e) => {
    console.error("WebSocket error:", e);
    wsConnected.value = false;
    isWaiting.value = false;
  });

  socket.addEventListener("message", (ev) => handleWsMessage(ev));
}

function handleWsMessage(ev: MessageEvent) {
  let obj: any;
  try {
    obj = JSON.parse(String(ev.data));
  } catch {
    return;
  }

  if (resultTimer) {
    clearTimeout(resultTimer);
    resultTimer = null;
  }

  if (obj?.type === "PROGRESS") {
    return;
  }

  if (obj?.type === "ERROR") {
    isWaiting.value = false;
    addToast("✗ " + (obj.error || "处理失败"), "error");
    addAiMessage("抱歉，处理您的请求时出现了问题，请重试。");
    return;
  }

  if (obj?.type === "RESULT") {
    isWaiting.value = false;

    if (obj.sessionId) {
      sessionId.value = obj.sessionId;
    }

    const heatmap: HeatmapItem[] = Array.isArray(obj?.syndromeHeatmap)
      ? (obj.syndromeHeatmap as any[]).map((x) => ({
          label: String(x.label ?? x.name ?? ""),
          confidence: Number(x.confidence ?? x.score ?? 0),
        }))
      : [];

    const prescriptions: any[] = Array.isArray(obj?.prescriptions)
      ? obj.prescriptions
      : [];

    const nextQuestion: string =
      obj.nextQuestion || "请继续描述您的症状...";

    addAiMessage(nextQuestion, heatmap, prescriptions);
  }
}

/* ======== 发送消息 ======== */

function sendWs(payload: Record<string, unknown>) {
  if (!socket || socket.readyState !== WebSocket.OPEN) {
    addToast("✗ 未连接到服务", "error");
    return false;
  }
  socket.send(JSON.stringify(payload));
  return true;
}

function startConsult() {
  if (!wsConnected.value || selectedSymptoms.value.length === 0) return;
  if (isWaiting.value) return;

  isWaiting.value = true;

  const symptomList = [...selectedSymptoms.value];
  addUserMessage("symptoms", "", symptomList);

  const payload: Record<string, unknown> = {
    type: "TURN",
    userId: userId(),
    symptoms: symptomList,
    userText: "",
  };
  if (sessionId.value) {
    payload.sessionId = sessionId.value;
  }

  if (!sendWs(payload)) {
    isWaiting.value = false;
    messages.value.pop();
    return;
  }

  addToast("已提交症状分析", "success");

  resultTimer = setTimeout(() => {
    if (isWaiting.value) {
      isWaiting.value = false;
      addToast("✗ 诊断超时，请重试", "error");
      addAiMessage("请求超时，请检查后端服务后重试。");
    }
  }, 60000);
}

function sendReply() {
  const text = inputText.value.trim();
  if (!text || isWaiting.value) return;

  isWaiting.value = true;
  inputText.value = "";

  addUserMessage("text", text);

  const payload: Record<string, unknown> = {
    type: "TURN",
    userId: userId(),
    symptoms: [],
    userText: text,
  };
  if (sessionId.value) {
    payload.sessionId = sessionId.value;
  }

  if (!sendWs(payload)) {
    isWaiting.value = false;
    messages.value.pop();
    return;
  }

  resultTimer = setTimeout(() => {
    if (isWaiting.value) {
      isWaiting.value = false;
      addToast("✗ 回复超时，请重试", "error");
      addAiMessage("请求超时，请重试。");
    }
  }, 60000);
}

/* ======== 重置 ======== */

function resetChat() {
  if (socket && socket.readyState === WebSocket.OPEN) {
    socket.send(JSON.stringify({ type: "RESET" }));
  }
  messages.value = [];
  sessionId.value = "";
  turnCount.value = 0;
  isWaiting.value = false;
  selectedSymptoms.value = [];
  inputText.value = "";
  if (resultTimer) {
    clearTimeout(resultTimer);
    resultTimer = null;
  }
}
</script>

<style scoped>
.chat-page {
  min-height: 100%;
}

.grid {
  display: grid;
  grid-template-columns: 1fr;
  gap: 20px;
}

@media (min-width: 1200px) {
  .grid {
    grid-template-columns: 480px 1fr;
  }
}

.panel {
  background: #ffffff;
  border-radius: 16px;
  box-shadow: 0 4px 20px rgba(0, 0, 0, 0.08);
  overflow: hidden;
  display: flex;
  flex-direction: column;
}

.symptom-panel {
  max-height: calc(100vh - 120px);
}

/* ========== 右侧聊天面板 ========== */

.chat-panel {
  max-height: calc(100vh - 120px);
  min-height: 500px;
}

.chat-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 14px 20px;
  border-bottom: 1px solid #f0f0f0;
  background: linear-gradient(135deg, #fafbfc 0%, #f5f7fa 100%);
  flex-shrink: 0;
}

.chat-header-left {
  display: flex;
  align-items: center;
  gap: 10px;
}

.status-dot {
  width: 10px;
  height: 10px;
  border-radius: 50%;
  background: #d1d5db;
  transition: background 0.3s;
}

.status-dot.online {
  background: #22c55e;
  box-shadow: 0 0 8px rgba(34, 197, 94, 0.5);
}

.chat-title {
  font-size: 16px;
  font-weight: 600;
  color: #1e293b;
}

.chat-header-right {
  display: flex;
  align-items: center;
  gap: 10px;
}

.turn-badge {
  font-size: 12px;
  color: #6b7280;
  background: #f3f4f6;
  padding: 4px 10px;
  border-radius: 20px;
}

.btn-reset {
  padding: 5px 12px;
  border: 1px solid #e5e7eb;
  background: #fff;
  border-radius: 8px;
  font-size: 13px;
  cursor: pointer;
  color: #6b7280;
  transition: all 0.2s;
}

.btn-reset:hover {
  background: #fee2e2;
  color: #dc2626;
  border-color: #fca5a5;
}

/* ========== 消息区域 ========== */

.chat-messages {
  flex: 1;
  overflow-y: auto;
  padding: 20px;
  display: flex;
  flex-direction: column;
  gap: 16px;
  scroll-behavior: smooth;
}

.chat-empty {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 12px;
  color: #9ca3af;
  text-align: center;
  padding: 40px;
}

.empty-illustration {
  font-size: 48px;
  opacity: 0.6;
}

.empty-title {
  font-size: 18px;
  font-weight: 600;
  color: #6b7280;
}

.empty-desc {
  font-size: 14px;
  line-height: 1.6;
}

.chat-disconnected {
  text-align: center;
  padding: 16px;
  color: #dc2626;
  font-size: 13px;
}

.btn-reconnect {
  margin-left: 10px;
  padding: 4px 12px;
  border: 1px solid #fca5a5;
  background: #fef2f2;
  color: #dc2626;
  border-radius: 6px;
  cursor: pointer;
  font-size: 12px;
}

/* ========== 消息行 ========== */

.msg-row {
  display: flex;
  gap: 10px;
  align-items: flex-start;
  max-width: 85%;
}

.msg-row.user {
  align-self: flex-end;
  flex-direction: row-reverse;
}

.msg-row.ai {
  align-self: flex-start;
}

/* ========== 头像 ========== */

.msg-avatar {
  width: 36px;
  height: 36px;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 15px;
  font-weight: 700;
  flex-shrink: 0;
}

.user-avatar {
  background: linear-gradient(135deg, #2d8a6e, #22c55e);
  color: #fff;
}

.ai-avatar {
  background: linear-gradient(135deg, #f0fdf4, #dcfce7);
  font-size: 20px;
}

/* ========== 气泡 ========== */

.msg-bubble {
  padding: 12px 16px;
  border-radius: 16px;
  font-size: 14px;
  line-height: 1.6;
  word-break: break-word;
}

.user-bubble {
  background: linear-gradient(135deg, #2d8a6e 0%, #1a5f4a 100%);
  color: #ffffff;
  border-bottom-right-radius: 4px;
}

.ai-bubble {
  background: #f3f4f6;
  color: #1e293b;
  border-bottom-left-radius: 4px;
}

/* ========== 用户症状标签 ========== */

.user-symptoms {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.symptom-intro {
  font-size: 13px;
  opacity: 0.8;
}

.symptom-tag-list {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.symptom-tag-chip {
  padding: 4px 10px;
  background: rgba(255, 255, 255, 0.2);
  border-radius: 12px;
  font-size: 13px;
}

.user-text {
  white-space: pre-wrap;
}

/* ========== AI 思考动画 ========== */

.ai-thinking {
  display: flex;
  gap: 4px;
  padding: 4px 0;
}

.thinking-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #9ca3af;
  animation: thinking-bounce 1.4s ease-in-out infinite both;
}

.thinking-dot:nth-child(1) {
  animation-delay: -0.32s;
}

.thinking-dot:nth-child(2) {
  animation-delay: -0.16s;
}

.thinking-dot:nth-child(3) {
  animation-delay: 0s;
}

@keyframes thinking-bounce {
  0%, 80%, 100% {
    transform: scale(0.6);
    opacity: 0.4;
  }
  40% {
    transform: scale(1);
    opacity: 1;
  }
}

/* ========== 分析结果卡片 ========== */

.msg-body {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.analysis-card {
  background: #ffffff;
  border: 1px solid #e2e8f0;
  border-radius: 12px;
  overflow: hidden;
}

.analysis-toggle {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 10px 14px;
  font-size: 13px;
  font-weight: 600;
  color: #374151;
  cursor: pointer;
  background: #f8fafc;
  transition: background 0.15s;
}

.analysis-toggle:hover {
  background: #f1f5f9;
}

.analysis-badge {
  font-size: 11px;
  font-weight: 500;
  background: #dbeafe;
  color: #1e40af;
  padding: 2px 8px;
  border-radius: 10px;
}

.analysis-body {
  padding: 12px;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

/* ========== 内联方剂推荐 ========== */

.prescription-inline {
  background: linear-gradient(135deg, #f0fdf4, #dcfce7);
  border-radius: 10px;
  padding: 12px;
}

.prescription-inline-title {
  font-size: 13px;
  font-weight: 600;
  color: #166534;
  margin-bottom: 8px;
}

.prescription-inline-item {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 8px;
  padding: 8px 0;
  font-size: 13px;
  border-bottom: 1px dashed #bbf7d0;
}

.prescription-inline-item:last-child {
  border-bottom: none;
}

.pi-name {
  font-weight: 700;
  color: #15803d;
}

.pi-meta {
  font-size: 12px;
  color: #6b7280;
  background: #f3f4f6;
  padding: 2px 8px;
  border-radius: 8px;
}

.pi-herbs {
  width: 100%;
  font-size: 12px;
  color: #475569;
  padding-top: 2px;
}

/* ========== 输入区 ========== */

.chat-input-bar {
  display: flex;
  gap: 10px;
  padding: 14px 20px;
  border-top: 1px solid #f0f0f0;
  background: #fafbfc;
  flex-shrink: 0;
}

.chat-input {
  flex: 1;
  padding: 12px 16px;
  border: 2px solid #e5e7eb;
  border-radius: 24px;
  font-size: 14px;
  transition: border-color 0.3s;
}

.chat-input:focus {
  outline: none;
  border-color: #2d8a6e;
  box-shadow: 0 0 0 3px rgba(45, 138, 110, 0.1);
}

.chat-input:disabled {
  background: #f3f4f6;
}

.btn-send {
  padding: 12px 22px;
  background: linear-gradient(135deg, #2d8a6e 0%, #1a5f4a 100%);
  color: #ffffff;
  border: none;
  border-radius: 24px;
  font-size: 14px;
  font-weight: 600;
  cursor: pointer;
  transition: all 0.3s;
  white-space: nowrap;
}

.btn-send:hover:not(:disabled) {
  transform: translateY(-1px);
  box-shadow: 0 4px 12px rgba(45, 138, 110, 0.3);
}

.btn-send:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

/* ========== 操作按钮（左侧面板） ========== */

.actions {
  display: flex;
  gap: 12px;
  padding: 20px 24px;
  background: #fafbfc;
  border-top: 1px solid #f0f0f0;
}

.btn {
  flex: 1;
  padding: 14px 20px;
  border: none;
  border-radius: 12px;
  font-size: 15px;
  font-weight: 600;
  cursor: pointer;
  transition: all 0.3s ease;
}

.btn:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

.btn-primary {
  background: linear-gradient(135deg, #f3f4f6 0%, #e5e7eb 100%);
  color: #374151;
}

.btn-primary:hover:not(:disabled) {
  background: linear-gradient(135deg, #e5e7eb 0%, #d1d5db 100%);
}

.btn-success {
  background: linear-gradient(135deg, #2d8a6e 0%, #1a5f4a 100%);
  color: #ffffff;
  box-shadow: 0 4px 15px rgba(45, 138, 110, 0.3);
}

.btn-success:hover:not(:disabled) {
  transform: translateY(-2px);
  box-shadow: 0 6px 20px rgba(45, 138, 110, 0.4);
}

/* ========== Toast ========== */

.toast-container {
  position: fixed;
  top: 80px;
  right: 20px;
  z-index: 9999;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.toast {
  padding: 12px 20px;
  border-radius: 8px;
  font-size: 14px;
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.15);
  white-space: nowrap;
}

.toast.success {
  background: #22c55e;
  color: #ffffff;
}

.toast.error {
  background: #ef4444;
  color: #ffffff;
}

.toast.info {
  background: #3b82f6;
  color: #ffffff;
}

.toast-enter-active,
.toast-leave-active {
  transition: all 0.3s ease;
}

.toast-enter-from {
  opacity: 0;
  transform: translateX(30px);
}

.toast-leave-to {
  opacity: 0;
  transform: translateY(-10px);
}
</style>
