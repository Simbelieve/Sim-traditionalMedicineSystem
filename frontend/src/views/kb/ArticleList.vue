<template>
  <div class="kb-page">
    <div class="panel">
      <div class="panel-header">
        <h2 class="panel-title">
          <span class="panel-icon">📚</span>
          中医知识科普
        </h2>
        <p class="panel-desc">了解中医知识，传承中华医学文化</p>
      </div>

      <div v-if="loading" class="loading">
        <span class="spinner"></span>
        正在加载科普文章...
      </div>
      <div v-else-if="error" class="error">{{ error }}</div>

      <div v-else class="article-grid">
        <article v-for="a in articles" :key="a.id" class="article-card">
          <div class="article-header">
            <h3 class="article-title">{{ a.title }}</h3>
            <div class="article-meta">
              <span class="meta-tag">#{{ a.id }}</span>
              <span class="meta-status" :class="a.status">{{ a.status }}</span>
              <span class="meta-tags" v-if="a.tags">{{ a.tags }}</span>
            </div>
          </div>
          <p class="article-preview">{{ getSummary(a.content) }}</p>
          <div class="article-footer">
            <button type="button" class="btn-read" @click="viewArticle(a)">
              <span>📖</span> 阅读全文
            </button>
            <button type="button" class="btn-fav" :class="{ favorited: isFav(a.id) }" @click.stop="toggleFav(a.id)">
              <span>{{ isFav(a.id) ? '⭐' : '☆' }}</span>
              {{ isFav(a.id) ? '已收藏' : '收藏' }}
            </button>
          </div>
        </article>
      </div>

      <!-- 文章详情弹窗 -->
      <div v-if="showArticle" class="modal-overlay" @click="showArticle = false">
        <div class="modal-content" @click.stop>
          <div class="modal-header">
            <h2>{{ currentArticle?.title }}</h2>
            <button class="modal-close" @click="showArticle = false">✕</button>
          </div>
          <div class="modal-body">
            <div class="modal-meta" v-if="currentArticle?.tags">
              <span class="meta-tag">{{ currentArticle.tags }}</span>
            </div>
            <div class="modal-text">{{ currentArticle?.content }}</div>

            <div class="comments-section">
              <h4 class="comments-title">评论 ({{ comments.length }})</h4>
              <div class="comment-input-row">
                <input v-model="commentText" type="text" class="comment-input" placeholder="写下你的想法..." @keyup.enter="submitComment" />
                <button class="btn-comment-submit" @click="submitComment">发表</button>
              </div>
              <div v-for="c in comments" :key="c.id" class="comment-item">
                <div class="comment-user">{{ c.userName || c.userId }}</div>
                <div class="comment-content">{{ c.content }}</div>
                <div class="comment-time">{{ formatTime(c.createdAt) }}</div>
              </div>
              <div v-if="comments.length === 0" class="empty">暂无评论，来写第一条吧</div>
            </div>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from "vue";

type KbArticle = {
  id: number;
  title: string;
  content: string;
  tags?: string;
  status: string;
};

const articles = ref<KbArticle[]>([]);
const loading = ref(true);
const error = ref<string>("");
const showArticle = ref(false);
const currentArticle = ref<KbArticle | null>(null);

const userId = localStorage.getItem("userId") || "demo-user";
const userName = localStorage.getItem("userName") || userId;

const favoriteIds = ref<Set<number>>(new Set());
const comments = ref<any[]>([]);
const commentText = ref("");

function isFav(id: number): boolean {
  return favoriteIds.value.has(id);
}

async function loadFavorites() {
  try {
    const res = await fetch(`/api/kb/favorites?userId=${userId}`);
    const json = await res.json();
    if (json?.success) {
      favoriteIds.value = new Set((json.data || []).map((f: any) => f.articleId));
    }
  } catch (e) { /* ignore */ }
}

async function toggleFav(articleId: number) {
  try {
    const res = await fetch(`/api/kb/favorites/toggle?userId=${userId}&articleId=${articleId}`, { method: "POST" });
    const json = await res.json();
    if (json?.success) {
      if (json.data) {
        favoriteIds.value.add(articleId);
      } else {
        favoriteIds.value.delete(articleId);
      }
    }
  } catch (e) { /* ignore */ }
}

async function loadComments(articleId: number) {
  try {
    const res = await fetch(`/api/kb/comments?articleId=${articleId}`);
    const json = await res.json();
    if (json?.success) comments.value = json.data || [];
  } catch (e) { comments.value = []; }
}

async function submitComment() {
  if (!commentText.value.trim() || !currentArticle.value) return;
  try {
    const res = await fetch("/api/kb/comments", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ articleId: currentArticle.value.id, userId, userName, content: commentText.value.trim() }),
    });
    const json = await res.json();
    if (json?.success) {
      commentText.value = "";
      loadComments(currentArticle.value.id);
    }
  } catch (e) { /* ignore */ }
}

function formatTime(t: string) {
  if (!t) return "";
  return t.replace("T", " ").substring(0, 16);
}

async function load() {
  loading.value = true;
  error.value = "";
  try {
    const res = await fetch("/api/kb/articles?limit=50");
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    const json = await res.json();
    if (!json?.success) throw new Error(json?.message || "加载失败");
    articles.value = json.data as KbArticle[];
    await loadFavorites();
  } catch (e: any) {
    error.value = String(e?.message ?? e);
  } finally {
    loading.value = false;
  }
}

function getSummary(text: string) {
  const t = text ?? "";
  const firstPara = t.split('\n')[0];
  return firstPara.length > 150 ? firstPara.slice(0, 150) + "…" : firstPara;
}

async function viewArticle(a: KbArticle) {
  currentArticle.value = a;
  showArticle.value = true;
  comments.value = [];
  commentText.value = "";
  loadComments(a.id);
  await fetch("/api/kb/events", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ userId, articleId: a.id, eventType: "CLICK" }),
  });
}

onMounted(load);
</script>

<style scoped>
.kb-page {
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
  background: linear-gradient(135deg, #e0f2fe 0%, #bae6fd 100%);
  border-bottom: 1px solid #e0f2fe;
}

.panel-title {
  display: flex;
  align-items: center;
  gap: 12px;
  margin: 0;
  font-size: 22px;
  font-weight: 700;
  color: #0369a1;
}

.panel-icon {
  font-size: 24px;
}

.panel-desc {
  margin-top: 8px;
  color: #0c4a6e;
  font-size: 14px;
}

.loading, .error {
  padding: 60px;
  text-align: center;
}

.spinner {
  display: inline-block;
  width: 24px;
  height: 24px;
  border: 3px solid #e0f2fe;
  border-top-color: #0284c7;
  border-radius: 50%;
  animation: spin 0.8s linear infinite;
  margin-right: 12px;
}

@keyframes spin {
  to { transform: rotate(360deg); }
}

.error {
  color: #dc2626;
}

.article-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(340px, 1fr));
  gap: 20px;
  padding: 24px;
}

.article-card {
  background: #ffffff;
  border: 1px solid #e2e8f0;
  border-radius: 16px;
  padding: 20px;
  transition: all 0.3s ease;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.04);
}

.article-card:hover {
  transform: translateY(-4px);
  box-shadow: 0 8px 24px rgba(0, 0, 0, 0.1);
  border-color: #0284c7;
}

.article-header {
  margin-bottom: 12px;
}

.article-title {
  margin: 0 0 10px;
  font-size: 17px;
  font-weight: 600;
  color: #1e293b;
  line-height: 1.5;
}

.article-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.meta-tag {
  font-size: 12px;
  color: #94a3b8;
}

.meta-status {
  padding: 4px 10px;
  border-radius: 12px;
  font-size: 11px;
  font-weight: 500;
  text-transform: uppercase;
}

.meta-status.published {
  background: #dcfce7;
  color: #166534;
}

.meta-status.draft {
  background: #fef3c7;
  color: #d97706;
}

.meta-tags {
  font-size: 12px;
  color: #64748b;
  background: #f1f5f9;
  padding: 4px 10px;
  border-radius: 12px;
}

.article-preview {
  margin: 0;
  color: #64748b;
  font-size: 14px;
  line-height: 1.7;
  min-height: 60px;
}

.article-footer {
  margin-top: 16px;
  padding-top: 16px;
  border-top: 1px solid #f1f5f9;
}

.btn-read {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 10px 20px;
  background: linear-gradient(135deg, #0284c7 0%, #0369a1 100%);
  color: #ffffff;
  border: none;
  border-radius: 10px;
  font-size: 14px;
  font-weight: 500;
  cursor: pointer;
  transition: all 0.3s ease;
}

.btn-read:hover {
  transform: scale(1.02);
  box-shadow: 0 4px 12px rgba(2, 132, 199, 0.3);
}

.article-footer { display: flex; gap: 8px; align-items: center; }
.btn-fav {
  padding: 10px 16px; border: 1px solid #e2e8f0; border-radius: 10px;
  background: #fff; cursor: pointer; font-size: 13px; color: #64748b;
  display: flex; align-items: center; gap: 4px; transition: all 0.2s;
}
.btn-fav:hover { border-color: #f59e0b; color: #d97706; }
.btn-fav.favorited { background: #fffbeb; border-color: #f59e0b; color: #d97706; }

.comments-section { margin-top: 24px; padding-top: 16px; border-top: 1px solid #e2e8f0; }
.comments-title { font-size: 15px; color: #1e293b; margin: 0 0 12px; }
.comment-input-row { display: flex; gap: 8px; margin-bottom: 16px; }
.comment-input { flex: 1; padding: 10px 12px; border: 2px solid #e2e8f0; border-radius: 8px; font-size: 14px; }
.comment-input:focus { outline: none; border-color: #0284c7; }
.btn-comment-submit { padding: 10px 20px; background: #0284c7; color: #fff; border: none; border-radius: 8px; cursor: pointer; font-size: 14px; }
.btn-comment-submit:hover { background: #0369a1; }
.comment-item { padding: 10px 0; border-bottom: 1px solid #f1f5f9; }
.comment-user { font-weight: 600; font-size: 13px; color: #1e293b; }
.comment-content { font-size: 14px; color: #475569; margin: 4px 0; }
.comment-time { font-size: 11px; color: #94a3b8; }

/* 弹窗样式 */
.modal-overlay {
  position: fixed;
  top: 0;
  left: 0;
  right: 0;
  bottom: 0;
  background: rgba(0, 0, 0, 0.5);
  display: flex;
  align-items: center;
  justify-content: center;
  z-index: 1000;
  padding: 20px;
}

.modal-content {
  background: #ffffff;
  border-radius: 16px;
  width: 100%;
  max-width: 600px;
  max-height: 80vh;
  overflow: hidden;
  display: flex;
  flex-direction: column;
}

.modal-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 20px 24px;
  border-bottom: 1px solid #e2e8f0;
  background: linear-gradient(135deg, #e0f2fe 0%, #bae6fd 100%);
}

.modal-header h2 {
  margin: 0;
  font-size: 18px;
  color: #0369a1;
}

.modal-close {
  background: none;
  border: none;
  font-size: 20px;
  cursor: pointer;
  color: #64748b;
  padding: 4px 8px;
}

.modal-close:hover {
  color: #1e293b;
}

.modal-body {
  padding: 24px;
  overflow-y: auto;
}

.modal-meta {
  margin-bottom: 16px;
}

.modal-meta .meta-tag {
  background: #f1f5f9;
  color: #64748b;
  padding: 4px 12px;
  border-radius: 12px;
  font-size: 12px;
}

.modal-text {
  font-size: 15px;
  line-height: 1.8;
  color: #374151;
  white-space: pre-wrap;
}

.modal-footer {
  display: flex;
  justify-content: space-between;
  margin-top: 24px;
  padding-top: 16px;
  border-top: 1px solid #e2e8f0;
}

.btn-nav {
  padding: 8px 16px;
  background: #f1f5f9;
  border: none;
  border-radius: 8px;
  color: #64748b;
  cursor: pointer;
  font-size: 13px;
  transition: all 0.2s;
}

.btn-nav:hover {
  background: #e0f2fe;
  color: #0284c7;
}
</style>