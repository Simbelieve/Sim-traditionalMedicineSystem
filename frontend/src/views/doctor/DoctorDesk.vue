<template>
  <div class="doctor-page">
    <div class="panel">
      <div class="panel-header">
        <div class="panel-header-left">
          <h2 class="panel-title">
            <span class="panel-icon">🏥</span>
            医生工作台
          </h2>
          <p class="panel-desc">患者管理 · AI诊断审批 · 方剂模板维护</p>
        </div>
        <div class="doctor-badge">
          <span class="badge-icon">👨‍⚕️</span>
          <span class="badge-name">{{ docUserName }}</span>
          <span class="badge-id">{{ docUserId }}</span>
        </div>
      </div>

      <div class="tabs">
        <button v-for="t in tabs" :key="t.key" class="tab" :class="{ active: activeTab === t.key }" @click="activeTab = t.key">
          <span>{{ t.icon }}</span> {{ t.label }}
        </button>
      </div>

      <div v-if="activeTab === 'overview'" class="tab-content">
        <div class="stats-grid">
          <div class="stat-card"><div class="stat-value">{{ stats.pending }}</div><div class="stat-label">待处理</div></div>
          <div class="stat-card"><div class="stat-value">{{ stats.patients }}</div><div class="stat-label">患者总数</div></div>
          <div class="stat-card"><div class="stat-value">{{ stats.diagnoses }}</div><div class="stat-label">诊断记录</div></div>
          <div class="stat-card"><div class="stat-value">{{ stats.templates }}</div><div class="stat-label">方剂模板</div></div>
        </div>
        <div class="quick-actions">
          <button class="action-btn" @click="activeTab = 'pending'">📋 处理待审批诊断</button>
          <button class="action-btn" @click="activeTab = 'patients'">👥 管理患者档案</button>
          <button class="action-btn" @click="activeTab = 'templates'">📝 维护方剂模板</button>
        </div>
      </div>

      <div v-if="activeTab === 'pending'" class="tab-content">
        <div v-if="!jwt && !tokenFromStorage" class="auth-section">
          <div class="auth-card">
            <div class="auth-icon">🔐</div>
            <div class="auth-content">
              <label class="auth-label">JWT 凭证（通常已自动填充）</label>
              <input v-model="jwt" class="auth-input" placeholder="JWT token" />
            </div>
            <button class="btn-auth" :disabled="loading" @click="loadPending">加载待处理</button>
          </div>
        </div>
        <div class="section-header"><h3>📋 待审批的诊断建议</h3></div>
        <div v-if="loading" class="loading"><span class="spinner-lg"></span>加载中...</div>
        <div v-else-if="pendingRows.length === 0" class="empty">✅ 当前没有待处理的问诊请求</div>
        <div v-else class="group-list">
          <div v-for="group in pendingGroups" :key="group.userId" class="group-card">
            <div class="group-header" @click="togglePendingGroup(group.userId)">
              <span class="group-icon">{{ pendingExpanded[group.userId] ? '▼' : '▶' }}</span>
              <span class="group-name">👤 {{ patientName(group.userId) }}</span>
              <span class="group-count">{{ group.items.length }} 条待处理</span>
            </div>
            <div v-if="pendingExpanded[group.userId]" class="group-body">
              <div v-for="r in group.items" :key="r.id" class="request-card">
                <div class="card-header">
                  <span class="request-id">#{{ r.id }}</span>
                  <span class="request-session">会话: {{ r.sessionId }}</span>
                </div>
                <div class="ai-diagnosis">
                  <div class="diagnosis-label">🤖 AI 辅助诊断建议</div>
                  <div class="diagnosis-report">
                    <div v-if="getAiPayload(r).top_syndromes" class="report-section">
                      <div class="report-label">判断证候</div>
                      <div class="syndrome-list">
                        <span v-for="s in getAiPayload(r).top_syndromes" :key="s" class="syn-tag-lg">{{ s }}</span>
                      </div>
                    </div>
                    <div v-if="getAiPayload(r).heatmap" class="report-section">
                      <div class="report-label">证候可信度</div>
                      <div v-for="h in getAiPayload(r).heatmap.slice(0,6)" :key="h.label" class="confidence-row">
                        <span class="conf-label">{{ h.label }}</span>
                        <span class="conf-bar-bg"><span class="conf-bar-fill" :style="{ width: (h.confidence * 100) + '%', background: h.confidence > 0.7 ? '#10b981' : h.confidence > 0.4 ? '#f59e0b' : '#94a3b8' }"></span></span>
                        <span class="conf-value">{{ (h.confidence * 100).toFixed(1) }}%</span>
                      </div>
                    </div>
                  </div>
                </div>
                <div class="doctor-input">
                  <input v-model="r.doctorUserId" class="input-field" placeholder="医师编号" />
                  <input v-model="r.signature" class="input-field" placeholder="二次诊断意见" />
                  <input v-model="r.comment" class="input-field" placeholder="备注（可选）" />
                  <div class="amount-row">
                    <label class="amount-label">诊金（元）</label>
                    <input v-model.number="r.amountCent" type="number" min="0" class="input-field amount-input" placeholder="50" />
                  </div>
                </div>
                <div class="card-actions">
                  <button class="btn-approve" @click="approve(r)">✅ 确认通过</button>
                  <button class="btn-reject" @click="reject(r)">❌ 驳回</button>
                </div>
              </div>
            </div>
          </div>
        </div>
      </div>

      <div v-if="activeTab === 'patients'" class="tab-content">
        <div class="section-header">
          <h3>👥 患者管理</h3>
          <span class="count-badge">共 {{ profiles.length }} 人</span>
        </div>
        <div v-if="loading" class="loading"><span class="spinner-lg"></span>加载中...</div>
        <div v-else class="patient-list">
          <div v-for="p in profiles" :key="p.id" class="patient-card" @click="selectProfile(p)">
            <div class="patient-info">
              <span class="patient-name">{{ p.userName || p.userId }}</span>
              <span class="patient-id">ID: {{ p.userId }}</span>
              <span class="stat role" :class="p.role">{{ p.role }}</span>
            </div>
            <div class="patient-stats">
              <span class="stat">症状: {{ symptomCount(p) }}</span>
              <span class="stat">证候: {{ syndromeCount(p) }}</span>
              <span class="stat" v-if="p.lastVisitAt">{{ formatTime(p.lastVisitAt) }}</span>
            </div>
          </div>
          <div v-if="profiles.length === 0" class="empty">暂无患者</div>
        </div>
        <div v-if="selectedProfile" class="modal-overlay" @click.self="selectedProfile = null">
          <div class="modal-content">
            <div class="detail-header">
              <h3>{{ selectedProfile.userName || selectedProfile.userId }} 健康档案</h3>
              <button class="btn-del" @click="deleteProfile(selectedProfile.id)">删除档案</button>
            </div>
            <div class="detail-section">
              <h4>症状记录</h4>
              <div class="tags">
                <span v-for="s in (selectedProfile.symptomsHistory || '').split(',').filter(Boolean)" :key="s" class="tag symptom">{{ s }}</span>
                <span v-if="!selectedProfile.symptomsHistory" class="empty-text">暂无记录</span>
              </div>
            </div>
            <div class="detail-section">
              <h4>证候分析</h4>
              <div class="tags">
                <span v-for="s in (selectedProfile.syndromesHistory || '').split(',').filter(Boolean)" :key="s" class="tag syndrome">{{ s }}</span>
                <span v-if="!selectedProfile.syndromesHistory" class="empty-text">暂无记录</span>
              </div>
            </div>
            <div class="detail-section">
              <h4>推荐内容</h4>
              <p class="analysis-text">{{ selectedProfile.recommendedArticles || '暂无推荐' }}</p>
            </div>
            <div class="detail-section">
              <h4>诊断历史</h4>
              <div v-if="profileDiagnoses.length === 0" class="empty-text">暂无诊断记录</div>
              <div v-for="d in profileDiagnoses" :key="d.id" class="diagnosis-card">
                <div class="diag-header">
                  <span class="diag-status" :class="d.status">{{ statusLabel(d.status) }}</span>
                  <span class="diag-time">{{ formatTime(d.createdAt) }}</span>
                </div>
                <div class="diag-heatmap">
                  <span v-for="h in (parsePayload(d.aiPayloadJson).heatmap || []).slice(0,5)" :key="h.label" class="hm-tag" :style="{ opacity: Math.max(0.3, h.confidence) }">
                    {{ h.label }} {{ (h.confidence * 100).toFixed(0) }}%
                  </span>
                </div>
              </div>
            </div>
            <div class="detail-section">
              <h4>用户名</h4>
              <div class="inline-edit">
                <input v-model="editUserName" class="input" placeholder="修改用户名" />
                <button class="btn-save-sm" @click="updateProfileName(selectedProfile.userId)">保存</button>
              </div>
            </div>
          </div>
        </div>
      </div>

      <div v-if="activeTab === 'diagnoses'" class="tab-content">
        <div class="section-header">
          <h3>📊 诊断记录</h3>
          <div class="search-bar">
            <input v-model="diagnosisSearch" type="text" class="search-input" placeholder="搜索患者姓名..." />
            <span class="search-count">{{ allDiagnoses.length }} 条</span>
          </div>
        </div>
        <div v-if="diagnosisGroups.length === 0" class="empty">暂无诊断记录</div>
        <div v-else class="group-list">
          <div v-for="group in diagnosisGroups" :key="group.userId" class="group-card">
            <div class="group-header" @click="toggleDiagGroup(group.userId)">
              <span class="group-icon">{{ diagExpanded[group.userId] ? '▼' : '▶' }}</span>
              <span class="group-name">👤 {{ patientName(group.userId) }}</span>
              <span class="group-count">{{ group.items.length }} 条记录</span>
            </div>
            <div v-if="diagExpanded[group.userId]" class="group-body">
              <div v-for="d in group.items" :key="d.id" class="diagnosis-card">
                <div class="diag-header">
                  <span class="diag-id">#{{ d.id }}</span>
                  <span class="diag-time">{{ formatTime(d.createdAt) }}</span>
                  <span class="diag-status" :class="d.status">{{ statusLabel(d.status) }}</span>
                </div>
                <div v-if="parsePayload(d.aiPayloadJson)" class="diag-body">
                  <div class="diag-heatmap">
                    <span v-for="h in (parsePayload(d.aiPayloadJson).heatmap || []).slice(0,5)" :key="h.label" class="hm-tag" :style="{ opacity: Math.max(0.3, h.confidence) }">
                      {{ h.label }} {{ (h.confidence * 100).toFixed(0) }}%
                    </span>
                  </div>
                  <div class="diag-syndromes">
                    <span v-for="s in parsePayload(d.aiPayloadJson).top_syndromes || []" :key="s" class="syn-tag">{{ s }}</span>
                  </div>
                </div>
              </div>
            </div>
          </div>
        </div>
      </div>

      <div v-if="activeTab === 'account'" class="tab-content">
        <div class="account-section">
          <div class="account-avatar">{{ docUserName.charAt(0) }}</div>
          <h3 class="account-title">个人信息</h3>
          <div class="account-field">
            <label>账号ID</label>
            <div class="account-value">{{ docUserId }}</div>
          </div>
          <div class="account-field">
            <label>角色</label>
            <div class="account-value">医生</div>
          </div>
          <div class="account-field">
            <label>姓名</label>
            <input v-model="accountName" type="text" class="input" placeholder="输入姓名" />
          </div>
          <button class="btn-save-account" @click="saveAccountName" :disabled="accountSaving">
            {{ accountSaving ? '保存中...' : '保存修改' }}
          </button>
          <p v-if="accountMsg" class="account-msg" :class="accountMsgType">{{ accountMsg }}</p>
        </div>
      </div>

      <div v-if="activeTab === 'templates'" class="tab-content">
        <div class="section-header">
          <h3>📝 方剂模板管理</h3>
          <button class="btn-add" @click="openTemplateForm()">➕ 新建模板</button>
        </div>
        <div v-if="templateSuccessMsg" class="toast-success">{{ templateSuccessMsg }}</div>
        <div v-if="loadingTemplates" class="loading"><span class="spinner-lg"></span>加载中...</div>
        <div v-if="!loadingTemplates && templates.length === 0" class="empty">暂无方剂模板</div>
        <div v-if="!loadingTemplates" class="template-list">
          <div v-for="tpl in templates" :key="tpl.id" class="template-card" @click="openTemplateForm(tpl)">
            <div class="template-name">{{ tpl.name }}</div>
            <div class="template-indications">{{ tpl.indications || '无主治说明' }}</div>
            <div class="template-actions">
              <button class="btn-del" @click.stop="deleteTemplate(tpl.id)">删除</button>
            </div>
          </div>
        </div>
      </div>

      <div v-if="activeTab === 'ocr'" class="tab-content">
        <div class="section-header">
          <h3>🔍 处方图片识别</h3>
          <span class="count-badge">上传处方截图，自动提取药材信息</span>
        </div>
        <div class="ocr-upload-area">
          <div class="upload-box" @click="ocrInput?.click()" @dragover.prevent @drop.prevent="onOcrDrop">
            <input ref="ocrInput" type="file" accept="image/*" hidden @change="onOcrFile" />
            <div v-if="!ocrPreview" class="upload-placeholder">
              <span class="upload-icon">📄</span>
              <span class="upload-text">点击或拖拽处方图片到此处</span>
              <span class="upload-hint">支持 PNG / JPG / BMP</span>
            </div>
            <div v-else class="upload-preview">
              <img :src="ocrPreview" class="preview-img" />
              <button class="btn-change" @click.stop="ocrPreview = ''; ocrResult = null">重新选择</button>
            </div>
          </div>
          <button v-if="ocrPreview" class="btn-recognize" :disabled="ocrLoading" @click="doOcr">
            <span v-if="ocrLoading" class="spinner"></span>
            <span v-else>🔍 识别处方</span>
          </button>
        </div>
        <div v-if="ocrLoading" class="loading"><span class="spinner-lg"></span>正在识别处方...</div>
        <div v-if="ocrError" class="error-msg">{{ ocrError }}</div>
        <div v-if="ocrResult && ocrResult.success === false" class="error-msg">{{ ocrResult.error || 'OCR识别服务不可用' }}</div>
        <div v-if="ocrResult && ocrResult.success !== false" class="ocr-result">
          <div class="result-card">
            <div class="result-header">
              <span class="result-label">方剂名称</span>
              <span class="result-value">{{ ocrResult.prescription?.name || (ocrResult.matched ? '识别中...' : '未匹配到方剂') }}</span>
            </div>
            <div class="result-header">
              <span class="result-label">识别说明</span>
              <span class="result-value hint">{{ ocrResult.message }}</span>
            </div>
            <div v-if="ocrResult.recognized_text" class="result-section">
              <span class="result-label">OCR识别文字</span>
              <div class="result-text">{{ ocrResult.recognized_text }}</div>
            </div>
            <div v-if="ocrResult.matched_herbs && ocrResult.matched_herbs.length" class="result-section">
              <span class="result-label">识别到的药材</span>
              <div class="herbs-display">{{ ocrResult.matched_herbs.join('、') }}</div>
            </div>
            <div class="result-section">
              <div class="result-label">📖 方剂描述</div>
              <div class="result-text">{{ ocrResult.prescription?.description || '无' }}</div>
            </div>
            <div class="result-section">
              <div class="result-label">💊 药材组成</div>
              <div class="herbs-display">{{ ocrResult.prescription?.herbs || '无' }}</div>
            </div>
            <div class="result-section">
              <div class="result-label">🩺 主治</div>
              <div class="result-text">{{ ocrResult.prescription?.indications || '无' }}</div>
            </div>
            <div class="result-section">
              <div class="result-label">📝 用法</div>
              <div class="result-text">{{ ocrResult.prescription?.usage_guide || '无' }}</div>
            </div>
            <div class="result-section">
              <div class="result-label">⚠️ 禁忌</div>
              <div class="result-text">{{ ocrResult.prescription?.contraindications || '无' }}</div>
            </div>
            <div v-if="ocrResult.image_info" class="result-section img-info">
              <span class="result-label">图片信息</span>
              <span class="result-text">{{ ocrResult.image_info.width }}×{{ ocrResult.image_info.height }} {{ ocrResult.image_info.format }}</span>
            </div>
          </div>
          <button class="btn-save-to-lib" @click="saveOcrToLibrary">📦 保存到方剂库</button>
          <div v-if="templateSuccessMsg" class="toast-success">{{ templateSuccessMsg }}</div>
        </div>
      </div>

      <div v-if="showTemplateEditor" class="modal-overlay" @click.self="showTemplateEditor = false">
      <div class="modal-content">
        <h3>{{ editingTemplateId ? '编辑方剂' : '新建方剂' }}</h3>
        <div class="form-group"><label>方剂名称</label><input v-model="templateForm.name" type="text" class="input" /></div>
        <div class="form-group"><label>描述</label><textarea v-model="templateForm.description" class="textarea" rows="2"></textarea></div>
        <div class="form-group"><label>适应症</label><textarea v-model="templateForm.indications" class="textarea" rows="2"></textarea></div>
        <div class="form-group"><label>药材组成</label><textarea v-model="templateForm.herbs" class="textarea" rows="2" placeholder="麻黄,桂枝,杏仁,甘草"></textarea></div>
        <div class="form-group"><label>用法</label><textarea v-model="templateForm.usageGuide" class="textarea" rows="2"></textarea></div>
        <div class="form-group"><label>禁忌</label><textarea v-model="templateForm.contraindications" class="textarea" rows="2"></textarea></div>
        <div class="form-group"><label>状态</label><select v-model="templateForm.status" class="input"><option value="DRAFT">草稿</option><option value="PUBLISHED">发布</option></select></div>
        <div class="form-actions">
          <button class="btn-cancel" @click="showTemplateEditor = false">取消</button>
          <button class="btn-save" @click="saveTemplate">{{ editingTemplateId ? '保存' : '创建' }}</button>
        </div>
        <p v-if="templateError" class="error">{{ templateError }}</p>
      </div>
    </div>
  </div>
</div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from "vue";

const docUserId = localStorage.getItem("userId") || "";
const docUserName = localStorage.getItem("userName") || docUserId;

const tabs = [
  { key: "overview", icon: "📊", label: "概览" },
  { key: "pending", icon: "📋", label: "待处理" },
  { key: "patients", icon: "👥", label: "患者管理" },
  { key: "diagnoses", icon: "📊", label: "诊断记录" },
  { key: "templates", icon: "📝", label: "方剂模板" },
  { key: "ocr", icon: "🔍", label: "处方识别" },
  { key: "account", icon: "⚙️", label: "账号设置" },
];
const activeTab = ref("overview");

const tokenFromStorage = localStorage.getItem("token") || "";
const jwt = ref(tokenFromStorage);

function authHeaders(): Record<string, string> {
  const t = jwt.value || tokenFromStorage;
  const h: Record<string, string> = { "Content-Type": "application/json" };
  if (t) h["Authorization"] = `Bearer ${t}`;
  return h;
}

const stats = ref({ pending: 0, patients: 0, diagnoses: 0, templates: 0 });
const loading = ref(false);
const error = ref("");

const userNameMap = ref<Record<string, string>>({});

function patientName(uid: string) { return userNameMap.value[uid] || uid; }
function formatTime(t: string) { return t ? t.replace("T", " ").substring(0, 16) : ""; }
function symptomCount(p: any) { return (p.symptomsHistory || "").split(",").filter(Boolean).length; }
function syndromeCount(p: any) { return (p.syndromesHistory || "").split(",").filter(Boolean).length; }

function parsePayload(json: string) { try { return JSON.parse(json); } catch { return {}; } }
function getAiPayload(r: any) { return typeof r.aiPayloadJson === 'string' ? parsePayload(r.aiPayloadJson) : (r.aiPayloadJson || {}); }
function statusLabel(s: string) { const m: Record<string, string> = { DRAFT_AI: "AI初诊", APPROVED_BY_DOCTOR: "已确认", REJECTED: "已驳回" }; return m[s] || s; }

async function loadStats() {
  try {
    const [pr, dr, tr] = await Promise.all([
      fetch("/api/health-profile/patients?limit=1", { headers: authHeaders() }),
      fetch("/api/medical/doctor/pending?limit=1", { headers: authHeaders() }),
      fetch("/api/prescriptions/templates/all?limit=1"),
    ]);
    const pj = await pr.json(); const dj = await dr.json(); const tj = await tr.json();
    const pdRes = await fetch("/api/health-profile/diagnoses/all?limit=1", { headers: authHeaders() });
    const pdj = await pdRes.json();
    stats.value.patients = pj?.data?.length || 0;
    stats.value.pending = dj?.data?.length || 0;
    stats.value.diagnoses = pdj?.data?.length || 0;
    stats.value.templates = tj?.data?.length || 0;
  } catch (e) { /* ignore */ }
}

async function loadUserNameMap() {
  try {
    const res = await fetch("/api/health-profile/patients?limit=500", { headers: authHeaders() });
    const json = await res.json();
    if (json?.success) for (const p of json.data) userNameMap.value[p.userId] = p.userName || p.userId;
  } catch (e) { /* ignore */ }
}

const pendingRows = ref<any[]>([]);
const pendingExpanded = ref<Record<string, boolean>>({});
const pendingGroups = computed(() => {
  const map: Record<string, any[]> = {};
  for (const r of pendingRows.value) {
    const uid = r.userId;
    if (!map[uid]) map[uid] = [];
    map[uid].push(r);
  }
  return Object.entries(map).map(([userId, items]) => ({ userId, items }));
});
function togglePendingGroup(uid: string) {
  pendingExpanded.value[uid] = !pendingExpanded.value[uid];
}

async function loadPending() {
  loading.value = true;
  try {
    const res = await fetch("/api/medical/doctor/pending?limit=50", { headers: authHeaders() });
    const json = await res.json();
    if (json?.success) pendingRows.value = (json.data || []).map((x: any) => ({ ...x, doctorUserId: "", signature: "", comment: "", amountCent: 50 }));
  } catch (e: any) { error.value = String(e?.message ?? e); }
  finally { loading.value = false; }
}

async function approve(r: any) {
  try {
    const res = await fetch(`/api/medical/doctor/diagnosis-requests/${r.id}/approve`, {
      method: "POST", headers: authHeaders(),
      body: JSON.stringify({ doctorUserId: r.doctorUserId, doctorSignature: r.signature, doctorComment: r.comment, amountCent: (r.amountCent || 50) * 100 }),
    });
    const json = await res.json();
    if (json?.success) {
      loadPending(); loadStats();
    } else {
      alert("审批失败: " + (json?.message || "未知错误"));
      loadPending();
    }
  } catch (e: any) {
    alert("网络错误: " + (e.message || ""));
  }
}
async function reject(r: any) {
  await fetch(`/api/medical/doctor/diagnosis-requests/${r.id}/reject`, {
    method: "POST", headers: authHeaders(),
    body: JSON.stringify({ doctorUserId: r.doctorUserId, doctorSignature: r.signature, doctorComment: r.comment }),
  });
  loadPending(); loadStats();
}

const profiles = ref<any[]>([]);
const selectedProfile = ref<any>(null);
const profileDiagnoses = ref<any[]>([]);
const editUserName = ref("");

async function loadPatients() {
  loading.value = true;
  try {
    const res = await fetch("/api/health-profile/patients?limit=100", { headers: authHeaders() });
    const json = await res.json();
    if (json?.success) profiles.value = json.data || [];
  } catch (e) { /* ignore */ }
  finally { loading.value = false; }
}

async function selectProfile(p: any) {
  selectedProfile.value = p;
  editUserName.value = p.userName || "";
  try {
    const res = await fetch(`/api/health-profile/${p.userId}/diagnoses?limit=50`, { headers: authHeaders() });
    const json = await res.json();
    if (json?.success) profileDiagnoses.value = json.data || [];
  } catch (e) { profileDiagnoses.value = []; }
}

async function deleteProfile(id: number) {
  if (!confirm("确定删除此档案？")) return;
  await fetch(`/api/health-profile/${id}`, { method: "DELETE", headers: authHeaders() });
  selectedProfile.value = null;
  loadPatients(); loadStats();
}

async function updateProfileName(userId: string) {
  await fetch(`/api/health-profile/${userId}/username`, {
    method: "POST", headers: authHeaders(),
    body: JSON.stringify({ userName: editUserName.value }),
  });
  if (selectedProfile.value) selectedProfile.value.userName = editUserName.value;
  loadPatients();
}

const diagnosisSearch = ref("");
const allDiagnoses = ref<any[]>([]);
const diagExpanded = ref<Record<string, boolean>>({});
const diagnosisGroups = computed(() => {
  const q = diagnosisSearch.value.toLowerCase();
  const filtered = q ? allDiagnoses.value.filter((d: any) => patientName(d.userId).toLowerCase().includes(q)) : allDiagnoses.value;
  const map: Record<string, any[]> = {};
  for (const d of filtered) {
    const uid = d.userId;
    if (!map[uid]) map[uid] = [];
    map[uid].push(d);
  }
  return Object.entries(map).map(([userId, items]) => ({ userId, items }));
});
function toggleDiagGroup(uid: string) {
  diagExpanded.value[uid] = !diagExpanded.value[uid];
}

async function loadDiagnoses() {
  try {
    const res = await fetch("/api/health-profile/diagnoses/all?limit=200", { headers: authHeaders() });
    const json = await res.json();
    if (json?.success) allDiagnoses.value = json.data || [];
  } catch (e) { /* ignore */ }
}

const templates = ref<any[]>([]);
async function loadTemplates() {
  try {
    const res = await fetch("/api/prescriptions/templates/all?limit=200", { headers: authHeaders() });
    const json = await res.json();
    if (json?.success) templates.value = json.data || [];
  } catch (e) { /* ignore */ }
}

const showTemplateEditor = ref(false);
const editingTemplateId = ref<number | null>(null);
const templateError = ref("");
const templateForm = ref({ name: "", description: "", indications: "", herbs: "", usageGuide: "", contraindications: "", status: "DRAFT" });
const templateSuccessMsg = ref("");

function showTemplateSuccess(msg: string) {
  templateSuccessMsg.value = msg;
  setTimeout(() => templateSuccessMsg.value = "", 3000);
}

function openTemplateForm(p?: any) {
  templateError.value = "";
  if (p) {
    editingTemplateId.value = p.id;
    templateForm.value = { name: p.name, description: p.description || "", indications: p.indications || "", herbs: p.herbs || "", usageGuide: p.usageGuide || "", contraindications: p.contraindications || "", status: p.status };
  } else {
    editingTemplateId.value = null;
    templateForm.value = { name: "", description: "", indications: "", herbs: "", usageGuide: "", contraindications: "", status: "DRAFT" };
  }
  showTemplateEditor.value = true;
}

async function saveTemplate() {
  templateError.value = "";
  if (!templateForm.value.name.trim()) { templateError.value = "请输入名称"; return; }
  const url = editingTemplateId.value ? `/api/prescriptions/templates/${editingTemplateId.value}` : "/api/prescriptions/templates";
  const method = editingTemplateId.value ? "PUT" : "POST";
  const res = await fetch(url, { method, headers: authHeaders(), body: JSON.stringify(templateForm.value) });
  const json = await res.json();
  if (json?.success) { showTemplateEditor.value = false; loadTemplates(); loadStats(); showTemplateSuccess("✅ 方剂「" + templateForm.value.name + "」已保存"); }
  else templateError.value = json?.message || "保存失败";
}

async function deleteTemplate(id: number) {
  if (!confirm("确定删除？")) return;
  await fetch(`/api/prescriptions/templates/${id}`, { method: "DELETE", headers: authHeaders() });
  loadTemplates(); loadStats();
}

const ocrInput = ref<HTMLInputElement | null>(null);
const ocrPreview = ref("");
const ocrLoading = ref(false);
const ocrResult = ref<any>(null);
const ocrError = ref("");

function onOcrFile(e: Event) {
  const file = (e.target as HTMLInputElement).files?.[0];
  if (file) previewOcrFile(file);
}

function onOcrDrop(e: DragEvent) {
  const file = e.dataTransfer?.files?.[0];
  if (file) previewOcrFile(file);
}

function previewOcrFile(file: File) {
  ocrPreview.value = URL.createObjectURL(file);
  ocrResult.value = null;
  ocrError.value = "";
}

async function doOcr() {
  const input = ocrInput.value;
  if (!input?.files?.length) return;
  ocrLoading.value = true;
  ocrError.value = "";
  ocrResult.value = null;
  try {
    const fd = new FormData();
    fd.append("file", input.files[0]);
    const h: Record<string, string> = {};
    const t = localStorage.getItem("token");
    if (t) h["Authorization"] = "Bearer " + t;
    const res = await fetch("/api/prescriptions/ocr", {
      method: "POST",
      headers: h,
      body: fd,
    });
    const json = await res.json();
    if (json?.success) {
      ocrResult.value = json.data;
    } else {
      ocrError.value = json?.message || "识别失败";
    }
  } catch (e: any) {
    ocrError.value = "网络错误: " + (e.message || "");
  } finally {
    ocrLoading.value = false;
  }
}

function saveOcrToLibrary() {
  if (!ocrResult.value?.prescription) return;
  const p = ocrResult.value.prescription;
  templateForm.value = {
    name: p.name || "",
    description: p.description || "",
    indications: p.indications || "",
    herbs: p.herbs || "",
    usageGuide: p.usage_guide || "",
    contraindications: p.contraindications || "",
    status: "DRAFT",
  };
  editingTemplateId.value = null;
  showTemplateEditor.value = true;
}

const accountName = ref(docUserName);
const accountSaving = ref(false);
const accountMsg = ref("");
const accountMsgType = ref("");

async function saveAccountName() {
  if (!accountName.value.trim()) { accountMsg.value = "姓名不能为空"; accountMsgType.value = "error"; return; }
  accountSaving.value = true; accountMsg.value = "";
  try {
    const res = await fetch(`/api/health-profile/${docUserId}/username`, {
      method: "POST", headers: authHeaders(),
      body: JSON.stringify({ userName: accountName.value.trim() }),
    });
    const json = await res.json();
    if (json?.success) {
      localStorage.setItem("userName", accountName.value.trim());
      accountMsg.value = "保存成功"; accountMsgType.value = "success";
      location.reload();
    } else {
      accountMsg.value = json?.message || "保存失败"; accountMsgType.value = "error";
    }
  } catch (e: any) { accountMsg.value = "网络错误"; accountMsgType.value = "error"; }
  finally { accountSaving.value = false; }
}



onMounted(async () => {
  await loadUserNameMap();
  await loadStats();
  loadPending();
  loadPatients();
  loadDiagnoses();
  loadTemplates();
});
</script>

<style scoped>
.doctor-page { min-height: 100%; }
.panel { background: #fff; border-radius: 20px; box-shadow: 0 4px 20px rgba(0,0,0,0.08); overflow: hidden; }
.panel-header { padding: 24px 32px; background: linear-gradient(135deg, #ecfeff 0%, #cffafe 100%); display: flex; justify-content: space-between; align-items: center; }
.panel-header-left { }
.panel-title { display: flex; align-items: center; gap: 12px; margin: 0; font-size: 22px; font-weight: 700; color: #155e75; }
.panel-icon { font-size: 24px; }
.panel-desc { margin-top: 4px; color: #0e7490; font-size: 13px; }
.doctor-badge { display: flex; align-items: center; gap: 8px; padding: 8px 16px; background: rgba(255,255,255,0.6); border-radius: 12px; }
.badge-icon { font-size: 20px; }
.badge-name { font-weight: 600; color: #155e75; }
.badge-id { font-size: 12px; color: #64748b; }

.tabs { display: flex; border-bottom: 2px solid #f1f5f9; overflow-x: auto; }
.tab { flex: 1; padding: 14px 8px; background: none; border: none; font-size: 14px; font-weight: 500; color: #64748b; cursor: pointer; transition: all 0.2s; white-space: nowrap; text-align: center; }
.tab.active { color: #0891b2; border-bottom: 2px solid #0891b2; background: #f0f9ff; }
.tab-content { padding: 24px; }

.stats-grid { display: grid; grid-template-columns: repeat(4, 1fr); gap: 16px; margin-bottom: 24px; }
.stat-card { padding: 24px; background: linear-gradient(135deg, #f0f9ff 0%, #e0f2fe 100%); border-radius: 14px; text-align: center; }
.stat-value { font-size: 32px; font-weight: 700; color: #0369a1; }
.stat-label { font-size: 13px; color: #64748b; margin-top: 4px; }
.quick-actions { display: flex; gap: 12px; }
.action-btn { flex: 1; padding: 16px; background: #f8fafc; border: 2px solid #e2e8f0; border-radius: 12px; cursor: pointer; font-size: 14px; color: #1e293b; transition: all 0.2s; }
.action-btn:hover { border-color: #0891b2; background: #f0f9ff; }

.section-header { display: flex; justify-content: space-between; align-items: center; margin-bottom: 16px; }
.section-header h3 { margin: 0; font-size: 16px; color: #1e293b; }
.count-badge { font-size: 13px; color: #64748b; background: #f1f5f9; padding: 4px 10px; border-radius: 8px; }
.toolbar { display: flex; gap: 8px; }
.btn-add { padding: 8px 16px; background: #0891b2; color: #fff; border: none; border-radius: 8px; cursor: pointer; font-size: 13px; font-weight: 600; }
.btn-add:hover { background: #0e7490; }


.loading { padding: 40px; text-align: center; color: #64748b; }
.spinner-lg { display: inline-block; width: 20px; height: 20px; border: 3px solid #e2e8f0; border-top-color: #0891b2; border-radius: 50%; animation: spin 0.6s linear infinite; margin-right: 8px; vertical-align: middle; }
@keyframes spin { to { transform: rotate(360deg); } }
.empty { padding: 60px; text-align: center; color: #94a3b8; font-size: 14px; }

.auth-section { padding: 16px 0; }
.auth-card { display: flex; align-items: center; gap: 12px; padding: 16px; background: #f0f9ff; border: 2px solid #bae6fd; border-radius: 12px; }
.auth-icon { font-size: 24px; }
.auth-content { flex: 1; }
.auth-label { display: block; font-size: 12px; color: #0369a1; margin-bottom: 4px; }
.auth-input { width: 100%; padding: 10px; border: 2px solid #e0f2fe; border-radius: 8px; font-size: 13px; box-sizing: border-box; }
.btn-auth { padding: 10px 20px; background: #0891b2; color: #fff; border: none; border-radius: 8px; cursor: pointer; font-size: 13px; white-space: nowrap; }

.diagnosis-report { padding: 0; }
.report-section { margin-bottom: 14px; }
.report-label { font-size: 12px; color: #64748b; margin-bottom: 6px; font-weight: 500; }
.syndrome-list { display: flex; flex-wrap: wrap; gap: 6px; }
.syn-tag-lg { padding: 4px 12px; background: #fce7f3; color: #be185d; border-radius: 8px; font-size: 13px; font-weight: 600; }
.confidence-row { display: flex; align-items: center; gap: 8px; margin-bottom: 4px; }
.conf-label { width: 100px; font-size: 12px; color: #475569; text-align: right; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.conf-bar-bg { flex: 1; height: 8px; background: #e2e8f0; border-radius: 4px; overflow: hidden; }
.conf-bar-fill { display: block; height: 100%; border-radius: 4px; transition: width 0.5s; }
.conf-value { width: 48px; font-size: 11px; color: #64748b; }

.request-list { display: flex; flex-direction: column; gap: 16px; }
.request-card { padding: 20px; background: #fff; border: 2px solid #e2e8f0; border-radius: 14px; }
.card-header { display: flex; flex-wrap: wrap; gap: 12px; margin-bottom: 12px; padding-bottom: 12px; border-bottom: 1px solid #f1f5f9; }
.request-id { font-weight: 700; color: #1e293b; font-size: 15px; }
.request-user { font-size: 13px; color: #64748b; }
.ai-diagnosis { margin-bottom: 16px; }
.diagnosis-label { font-weight: 600; color: #0891b2; font-size: 13px; margin-bottom: 8px; }
.diagnosis-content { margin: 0; padding: 12px; background: #0f172a; color: #e2e8f0; border-radius: 10px; font-size: 11px; max-height: 150px; overflow: auto; font-family: Consolas, monospace; }
.doctor-input { display: flex; flex-direction: column; gap: 8px; margin-bottom: 16px; }
.input-field { padding: 10px 14px; border: 2px solid #e2e8f0; border-radius: 8px; font-size: 13px; }
.input-field:focus { outline: none; border-color: #0891b2; }
.amount-row { display: flex; align-items: center; gap: 12px; }
.amount-label { font-size: 13px; font-weight: 500; color: #475569; white-space: nowrap; }
.amount-input { max-width: 160px; }
.card-actions { display: flex; gap: 10px; }
.btn-approve, .btn-reject { flex: 1; padding: 12px; border: none; border-radius: 10px; font-size: 14px; font-weight: 600; cursor: pointer; }
.btn-approve { background: #10b981; color: #fff; }
.btn-approve:hover { background: #059669; }
.btn-reject { background: #ef4444; color: #fff; }
.btn-reject:hover { background: #dc2626; }

.patient-list { display: flex; flex-direction: column; gap: 10px; }
.patient-card { padding: 14px; background: #f8fafc; border-radius: 10px; cursor: pointer; transition: all 0.2s; }
.patient-card:hover { background: #f0f9ff; }
.patient-info { display: flex; align-items: center; gap: 12px; margin-bottom: 6px; }
.patient-name { font-weight: 600; color: #1e293b; }
.patient-id { font-size: 12px; color: #64748b; }
.patient-stats { display: flex; gap: 8px; }
.stat { font-size: 11px; padding: 2px 8px; background: #e2e8f0; border-radius: 6px; color: #475569; }
.stat.role.DOCTOR { background: #dcfce7; color: #166534; }
.stat.role.PATIENT { background: #dbeafe; color: #1e40af; }

.modal-overlay { position: fixed; top: 0; left: 0; right: 0; bottom: 0; background: rgba(0,0,0,0.5); display: flex; align-items: center; justify-content: center; z-index: 1000; padding: 20px; }
.modal-content { background: #fff; border-radius: 16px; padding: 24px; width: 90%; max-width: 640px; max-height: 80vh; overflow-y: auto; }
.modal-content h3 { margin: 0 0 16px; color: #1e293b; font-size: 17px; }
.form-group { margin-bottom: 12px; }
.form-group label { display: block; font-size: 13px; font-weight: 500; color: #475569; margin-bottom: 4px; }
.form-group .input { width: 100%; padding: 10px 12px; border: 2px solid #e2e8f0; border-radius: 8px; font-size: 14px; box-sizing: border-box; }
.form-group .input:focus { outline: none; border-color: #0891b2; }
.form-group .textarea { width: 100%; padding: 10px 12px; border: 2px solid #e2e8f0; border-radius: 8px; font-size: 14px; font-family: inherit; resize: vertical; box-sizing: border-box; }
.form-group .textarea:focus { outline: none; border-color: #0891b2; }
.form-actions { display: flex; justify-content: flex-end; gap: 10px; margin-top: 16px; }
.btn-cancel { padding: 10px 20px; background: #f1f5f9; color: #475569; border: none; border-radius: 8px; cursor: pointer; }
.btn-save { padding: 10px 20px; background: #0891b2; color: #fff; border: none; border-radius: 8px; font-weight: 600; cursor: pointer; }
.btn-save:hover { background: #0e7490; }
.btn-save-sm { padding: 8px 16px; background: #0891b2; color: #fff; border: none; border-radius: 6px; cursor: pointer; font-size: 13px; }
.error { color: #dc2626; font-size: 13px; margin-top: 8px; }

.detail-header { display: flex; justify-content: space-between; align-items: center; margin-bottom: 20px; padding-bottom: 12px; border-bottom: 1px solid #e2e8f0; }
.detail-header h3 { margin: 0; color: #1e293b; font-size: 17px; }
.btn-del { padding: 8px 16px; background: #fef2f2; border: 1px solid #fecaca; border-radius: 8px; color: #dc2626; cursor: pointer; font-size: 13px; }
.btn-del:hover { background: #fee2e2; }

.template-card { padding: 14px; background: #f8fafc; border-radius: 10px; margin-bottom: 10px; display: flex; align-items: center; justify-content: space-between; gap: 12px; flex-wrap: wrap; cursor: pointer; transition: all 0.2s; }
.template-card:hover { background: #f0f9ff; }
.template-name { font-weight: 600; color: #1e293b; font-size: 15px; }
.template-indications { font-size: 13px; color: #64748b; flex: 1; }
.detail-section { margin-bottom: 20px; }
.detail-section h4 { margin: 0 0 8px; color: #1e293b; font-size: 14px; }
.tags { display: flex; flex-wrap: wrap; gap: 6px; }
.tag { padding: 4px 10px; border-radius: 16px; font-size: 12px; }
.tag.symptom { background: #dbeafe; color: #1e40af; }
.tag.syndrome { background: #fce7f3; color: #be185d; }
.empty-text { color: #94a3b8; font-size: 13px; }
.analysis-text { color: #475569; font-size: 13px; }
.inline-edit { display: flex; gap: 8px; }
.inline-edit .input { flex: 1; padding: 8px 12px; border: 2px solid #e2e8f0; border-radius: 8px; font-size: 13px; }

.template-card { padding: 14px; background: #f8fafc; border-radius: 10px; margin-bottom: 10px; display: flex; align-items: center; justify-content: space-between; gap: 12px; flex-wrap: wrap; }
.template-header { display: flex; align-items: center; gap: 8px; }
.tpl-name { font-weight: 600; color: #1e293b; font-size: 14px; }
.tpl-status { font-size: 11px; padding: 2px 8px; border-radius: 8px; }
.tpl-status.PUBLISHED { background: #dcfce7; color: #166534; }
.tpl-status.DRAFT { background: #fef3c7; color: #92400e; }
.tpl-desc { color: #64748b; font-size: 13px; margin: 4px 0; flex: 1; min-width: 120px; }
.template-actions { display: flex; gap: 6px; }
.btn-edit { padding: 6px 12px; background: #e0f2fe; color: #0369a1; border: none; border-radius: 6px; font-size: 12px; cursor: pointer; }
.btn-edit:hover { background: #bae6fd; }

.diagnosis-card { background: #f8fafc; border-radius: 10px; padding: 12px; margin-bottom: 8px; }
.diag-header { display: flex; flex-wrap: wrap; gap: 8px; align-items: center; margin-bottom: 6px; }
.diag-user { font-weight: 600; color: #1e293b; font-size: 13px; }
.diag-id { font-size: 11px; color: #94a3b8; }
.diag-time { font-size: 11px; color: #94a3b8; }
.diag-status { font-size: 11px; padding: 2px 8px; border-radius: 6px; }
.diag-status.DRAFT_AI { background: #fef3c7; color: #92400e; }
.diag-status.APPROVED_BY_DOCTOR { background: #dcfce7; color: #166534; }
.diag-status.REJECTED { background: #fee2e2; color: #991b1b; }
.diag-body { margin-top: 6px; }
.diag-heatmap { display: flex; flex-wrap: wrap; gap: 4px; margin-bottom: 4px; }
.hm-tag { padding: 2px 8px; border-radius: 6px; background: #0ea5e9; color: #fff; font-size: 10px; }
.diag-syndromes { display: flex; flex-wrap: wrap; gap: 4px; }
.syn-tag { padding: 2px 6px; background: #fce7f3; color: #be185d; border-radius: 6px; font-size: 10px; }

.search-bar { display: flex; align-items: center; gap: 8px; }
.search-input { padding: 8px 12px; border: 2px solid #e2e8f0; border-radius: 8px; font-size: 13px; width: 200px; }
.search-input:focus { outline: none; border-color: #0891b2; }
.search-count { font-size: 12px; color: #64748b; white-space: nowrap; }


.group-list { display: flex; flex-direction: column; gap: 12px; }
.group-card { border: 2px solid #e2e8f0; border-radius: 14px; overflow: hidden; }
.group-header { display: flex; align-items: center; gap: 10px; padding: 14px 16px; background: #f8fafc; cursor: pointer; transition: all 0.2s; user-select: none; }
.group-header:hover { background: #f0f9ff; }
.group-icon { font-size: 12px; color: #64748b; width: 16px; }
.group-name { font-weight: 600; color: #1e293b; font-size: 14px; flex: 1; }
.group-count { font-size: 12px; color: #64748b; background: #e2e8f0; padding: 2px 10px; border-radius: 10px; }
.group-body { padding: 0 16px 16px; border-top: 1px solid #f1f5f9; }
.group-body .request-card { border: 1px solid #e2e8f0; margin-top: 16px; }
.group-body .diagnosis-card { margin-top: 12px; }

.account-section { max-width: 420px; margin: 0 auto; padding: 40px 20px; text-align: center; }
.account-avatar { width: 72px; height: 72px; border-radius: 50%; background: linear-gradient(135deg, #0891b2 0%, #0e7490 100%); color: #fff; font-size: 32px; font-weight: 700; display: flex; align-items: center; justify-content: center; margin: 0 auto 16px; }
.account-title { font-size: 18px; color: #1e293b; margin: 0 0 24px; }
.account-field { text-align: left; margin-bottom: 16px; }
.account-field label { display: block; font-size: 13px; color: #64748b; margin-bottom: 4px; }
.account-field .input { width: 100%; padding: 10px 12px; border: 2px solid #e2e8f0; border-radius: 8px; font-size: 14px; box-sizing: border-box; }
.account-field .input:focus { outline: none; border-color: #0891b2; }
.account-value { padding: 10px 12px; background: #f8fafc; border-radius: 8px; font-size: 14px; color: #475569; }
.btn-save-account { width: 100%; padding: 12px; background: #0891b2; color: #fff; border: none; border-radius: 10px; font-size: 15px; font-weight: 600; cursor: pointer; margin-top: 8px; }
.btn-save-account:hover { background: #0e7490; }
.btn-save-account:disabled { opacity: 0.6; }
.account-msg { font-size: 13px; margin-top: 12px; }
.account-msg.success { color: #16a34a; }
.account-msg.error { color: #dc2626; }

/* OCR */
.ocr-upload-area { padding: 20px; display: flex; flex-direction: column; align-items: center; gap: 16px; }
.upload-box { width: 100%; max-width: 480px; border: 2px dashed #cbd5e1; border-radius: 16px; padding: 40px 20px; text-align: center; cursor: pointer; transition: all 0.3s; background: #fafbfc; }
.upload-box:hover { border-color: #0891b2; background: #f0f9ff; }
.upload-placeholder { display: flex; flex-direction: column; align-items: center; gap: 8px; }
.upload-icon { font-size: 48px; }
.upload-text { font-size: 15px; color: #475569; font-weight: 500; }
.upload-hint { font-size: 12px; color: #94a3b8; }
.upload-preview { display: flex; flex-direction: column; align-items: center; gap: 12px; }
.preview-img { max-width: 100%; max-height: 300px; border-radius: 8px; }
.btn-change { font-size: 13px; color: #0891b2; background: none; border: 1px solid #0891b2; border-radius: 6px; padding: 6px 14px; cursor: pointer; }
.btn-recognize { padding: 12px 32px; background: linear-gradient(135deg, #0891b2 0%, #0e7490 100%); color: #fff; border: none; border-radius: 10px; font-size: 15px; font-weight: 600; cursor: pointer; transition: all 0.3s; }
.btn-recognize:hover { transform: translateY(-1px); box-shadow: 0 4px 12px rgba(8,145,178,0.3); }
.btn-recognize:disabled { opacity: 0.6; transform: none; }
.error-msg { padding: 12px 20px; background: #fef2f2; color: #dc2626; border-radius: 8px; margin: 0 20px; font-size: 14px; }
.ocr-result { padding: 20px; }
.btn-save-to-lib { width: 100%; margin-top: 16px; padding: 14px; background: linear-gradient(135deg, #059669 0%, #047857 100%); color: #fff; border: none; border-radius: 10px; font-size: 15px; font-weight: 600; cursor: pointer; transition: all 0.3s; }
.btn-save-to-lib:hover { transform: translateY(-1px); box-shadow: 0 4px 12px rgba(5,150,105,0.3); }
.toast-success { padding: 14px 20px; background: #f0fdf4; border: 2px solid #86efac; border-radius: 10px; color: #166534; font-weight: 500; font-size: 14px; margin-bottom: 12px; animation: fadeIn 0.3s; }
@keyframes fadeIn { from { opacity: 0; transform: translateY(-8px); } to { opacity: 1; transform: translateY(0); } }
.result-card { background: #f8fafc; border-radius: 14px; padding: 20px; display: flex; flex-direction: column; gap: 14px; }
.result-header { display: flex; justify-content: space-between; align-items: center; padding-bottom: 8px; border-bottom: 1px solid #e2e8f0; }
.result-section { }
.result-label { font-size: 13px; font-weight: 600; color: #475569; margin-bottom: 4px; }
.result-value { font-size: 15px; color: #1e293b; font-weight: 600; }
.result-value.hint { font-size: 13px; color: #64748b; font-weight: 400; }
.result-text { font-size: 14px; color: #374151; line-height: 1.7; }
.herbs-display { font-size: 15px; color: #059669; font-weight: 500; line-height: 1.8; }
.img-info { display: flex; gap: 12px; align-items: center; }
.spinner { display: inline-block; width: 18px; height: 18px; border: 3px solid #e2e8f0; border-top-color: #0891b2; border-radius: 50%; animation: spin 0.6s linear infinite; }

</style>
