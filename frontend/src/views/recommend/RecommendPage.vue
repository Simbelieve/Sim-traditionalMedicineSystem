<template>
  <div class="recommend-page">
    <div class="panel">
      <div class="panel-header">
        <h2 class="panel-title">
          <span class="panel-icon">🎯</span>
          个性化健康推荐
        </h2>
        <p class="panel-desc">基于您的症状记录，为您推荐通俗易懂的养生建议</p>
      </div>

      <div class="action-bar">
        <button type="button" class="btn-refresh" @click="load" :disabled="loading">
          <span v-if="loading" class="spinner"></span>
          <span v-else>🔄</span>
          {{ loading ? '加载中...' : '刷新推荐' }}
        </button>
      </div>

      <div v-if="loading" class="loading">
        <span class="spinner-lg"></span>
        <span>正在分析您的健康数据...</span>
      </div>
      <div v-else-if="error" class="error">{{ error }}</div>

      <div v-else-if="items.length === 0" class="empty">
        <span class="empty-icon">📭</span>
        <span>暂无推荐内容，请先在问诊页面记录您的症状</span>
      </div>

      <div v-else class="recommend-list">
        <div v-for="(it, idx) in items" :key="it.id" class="recommend-card">
          <div class="card-rank">{{ idx + 1 }}</div>
          <div class="card-content">
            <div class="card-header">
              <h3 class="card-title">{{ it.title }}</h3>
            </div>
            <div v-if="it.reason" class="card-reason">💡 {{ it.reason }}</div>
            <div class="card-body">{{ it.content }}</div>
            <div v-if="it.tags" class="card-tags">
              <span v-for="tag in it.tags.split(',')" :key="tag" class="tag">{{ tag }}</span>
            </div>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from "vue";

type AdviceItem = { id: number; title: string; content: string; tags: string; reason: string; score: number };

const items = ref<AdviceItem[]>([]);
const loading = ref(false);
const error = ref<string>("");

async function load() {
  loading.value = true;
  error.value = "";
  const uid = localStorage.getItem("userId") || "anonymous";
  try {
    const headers: Record<string, string> = {};
    const token = localStorage.getItem("token");
    if (token) headers["Authorization"] = "Bearer " + token;
    const res = await fetch("/api/recommend?userId=" + encodeURIComponent(uid) + "&limit=10", { headers });
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    const json = await res.json();
    if (!json?.success) throw new Error(json?.message || "加载失败");
    items.value = json.data as AdviceItem[];
  } catch (e: any) {
    error.value = String(e?.message ?? e);
  } finally {
    loading.value = false;
  }
}

onMounted(load);
</script>

<style scoped>
.recommend-page {
  min-height: 100%;
}

.panel {
  background: #ffffff;
  border-radius: 20px;
  box-shadow: 0 4px 20px rgba(0, 0, 0, 0.08);
  overflow: hidden;
}

.panel-header {
  padding: 28px 32px;
  background: linear-gradient(135deg, #fef3c7 0%, #fde68a 100%);
}

.panel-title {
  display: flex;
  align-items: center;
  gap: 12px;
  margin: 0;
  font-size: 22px;
  font-weight: 700;
  color: #92400e;
}

.panel-icon {
  font-size: 24px;
}

.panel-desc {
  margin-top: 8px;
  color: #a16207;
  font-size: 14px;
}

.action-bar {
  padding: 20px 32px;
  border-bottom: 1px solid #f1f5f9;
}

.btn-refresh {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 12px 24px;
  background: linear-gradient(135deg, #f59e0b 0%, #d97706 100%);
  color: #ffffff;
  border: none;
  border-radius: 12px;
  font-size: 14px;
  font-weight: 600;
  cursor: pointer;
  transition: all 0.3s ease;
}

.btn-refresh:hover:not(:disabled) {
  transform: translateY(-2px);
  box-shadow: 0 6px 20px rgba(245, 158, 11, 0.4);
}

.btn-refresh:disabled {
  opacity: 0.7;
  cursor: not-allowed;
}

.loading, .error, .empty {
  padding: 60px;
  text-align: center;
  color: #64748b;
}

.spinner {
  display: inline-block;
  width: 16px;
  height: 16px;
  border: 2px solid #fef3c7;
  border-top-color: #f59e0b;
  border-radius: 50%;
  animation: spin 0.6s linear infinite;
}

.spinner-lg {
  display: inline-block;
  width: 24px;
  height: 24px;
  border: 3px solid #fef3c7;
  border-top-color: #f59e0b;
  border-radius: 50%;
  animation: spin 0.6s linear infinite;
  margin-right: 12px;
}

@keyframes spin {
  to { transform: rotate(360deg); }
}

.error {
  color: #dc2626;
}

.empty-icon {
  font-size: 48px;
  display: block;
  margin-bottom: 16px;
}

.recommend-list {
  padding: 24px;
  display: flex;
  flex-direction: column;
  gap: 20px;
}

.recommend-card {
  display: flex;
  gap: 20px;
  padding: 24px;
  background: #ffffff;
  border: 2px solid #f1f5f9;
  border-radius: 16px;
  transition: all 0.3s ease;
}

.recommend-card:hover {
  border-color: #f59e0b;
  box-shadow: 0 4px 16px rgba(245, 158, 11, 0.15);
}

.card-rank {
  flex-shrink: 0;
  width: 40px;
  height: 40px;
  display: flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(135deg, #f59e0b 0%, #d97706 100%);
  color: #ffffff;
  font-size: 18px;
  font-weight: 700;
  border-radius: 10px;
}

.card-content {
  flex: 1;
  min-width: 0;
}

.card-header {
  margin-bottom: 8px;
}

.card-title {
  margin: 0;
  font-size: 18px;
  font-weight: 600;
  color: #1e293b;
  line-height: 1.4;
}

.card-reason {
  display: inline-block;
  padding: 4px 12px;
  background: #fef3c7;
  color: #92400e;
  border-radius: 6px;
  font-size: 13px;
  margin-bottom: 12px;
}

.card-body {
  font-size: 14px;
  line-height: 1.8;
  color: #374151;
  white-space: pre-line;
}

.card-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 12px;
  padding-top: 12px;
  border-top: 1px solid #f1f5f9;
}

.tag {
  display: inline-block;
  padding: 3px 10px;
  background: #f1f5f9;
  color: #64748b;
  border-radius: 20px;
  font-size: 12px;
}
</style>
