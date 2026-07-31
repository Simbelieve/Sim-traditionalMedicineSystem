<template>
  <div class="profile-page">
    <div class="panel">
      <div class="panel-header">
        <h2 class="panel-title">
          <span class="panel-icon">👤</span>
          我的健康档案
        </h2>
        <p class="panel-desc">查看您的症状历史、证候分析和历次问诊记录</p>
      </div>

      <div v-if="loading" class="loading">
        <span class="spinner"></span>
        <span>加载中...</span>
      </div>

      <template v-else>
        <section class="section user-info">
          <h3>基本信息</h3>
          <div class="info-grid">
            <div class="info-item">
              <span class="label">用户ID</span>
              <span class="value">{{ profile.userId }}</span>
            </div>
            <div class="info-item">
              <span class="label">用户名</span>
              <div v-if="!editingName" class="name-display">
                <span class="value">{{ profile.userName || profile.userId }}</span>
                <button type="button" class="btn-edit-name" @click="startEdit">✏️</button>
              </div>
              <div v-else class="name-edit">
                <input v-model="editName" type="text" class="name-input" :placeholder="profile.userName || profile.userId" />
                <button type="button" class="btn-save-name" @click="saveName" :disabled="saving">保存</button>
                <button type="button" class="btn-cancel" @click="cancelEdit">取消</button>
              </div>
            </div>
            <div class="info-item">
              <span class="label">角色</span>
              <span class="value badge" :class="profile.role">{{ profile.role }}</span>
            </div>
          </div>
        </section>

        <section class="section symptoms-section">
          <h3>📋 症状历史</h3>
          <div class="tags">
            <span v-for="s in symptomList" :key="s" class="tag symptom">{{ s }}</span>
            <span v-if="symptomList.length === 0" class="empty-text">暂无症状记录</span>
          </div>
        </section>

        <section class="section syndromes-section">
          <h3>🔬 证候分析</h3>
          <div class="tags">
            <span v-for="s in syndromeList" :key="s" class="tag syndrome">{{ s }}</span>
            <span v-if="syndromeList.length === 0" class="empty-text">暂无证候记录</span>
          </div>
        </section>

        <section class="section diagnoses-section">
          <h3>📊 历次问诊记录</h3>
          <div v-if="diagnoses.length === 0" class="empty-text">暂无问诊记录</div>
          <div v-for="d in diagnoses" :key="d.id" class="diagnosis-card">
            <div class="diagnosis-header">
              <span class="diagnosis-time">{{ formatTime(d.createdAt) }}</span>
              <span class="diagnosis-status" :class="d.status">{{ statusLabel(d.status) }}</span>
            </div>
            <div v-if="parsePayload(d.aiPayloadJson)" class="diagnosis-body">
              <div class="heatmap-row">
                <span v-for="h in parsePayload(d.aiPayloadJson).heatmap || []" :key="h.label"
                      class="heatmap-tag" :style="{ opacity: h.confidence }">
                  {{ h.label }} ({{ (h.confidence * 100).toFixed(0) }}%)
                </span>
              </div>
              <div v-if="parsePayload(d.aiPayloadJson).top_syndromes" class="syndrome-row">
                <span class="label">Top证候：</span>
                <span v-for="s in parsePayload(d.aiPayloadJson).top_syndromes" :key="s" class="mini-tag">{{ s }}</span>
              </div>
            </div>
          </div>
        </section>
      </template>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, onMounted } from "vue";

type Profile = {
  id: number; userId: string; userName: string;
  symptomsHistory: string; syndromesHistory: string;
  role: string; lastVisitAt: string;
};

type Diagnosis = {
  id: number; userId: string; sessionId: string;
  aiPayloadJson: string; status: string; createdAt: string;
};

const loading = ref(true);
const saving = ref(false);
const editingName = ref(false);
const profile = ref<Profile>({ id: 0, userId: "", userName: "", symptomsHistory: "", syndromesHistory: "", role: "", lastVisitAt: "" });
const diagnoses = ref<Diagnosis[]>([]);
const editName = ref("");

const symptomList = computed(() => splitList(profile.value.symptomsHistory));
const syndromeList = computed(() => splitList(profile.value.syndromesHistory));

function splitList(s: string): string[] {
  if (!s) return [];
  return s.split(",").filter(x => x.trim());
}

function parsePayload(json: string): any {
  try { return JSON.parse(json); } catch { return null; }
}

function statusLabel(s: string): string {
  const map: Record<string, string> = { DRAFT_AI: "AI生成", APPROVED_BY_DOCTOR: "医生已确认", REJECTED: "已驳回" };
  return map[s] || s;
}

function startEdit() {
  editName.value = profile.value.userName || "";
  editingName.value = true;
}

function cancelEdit() {
  editingName.value = false;
  editName.value = "";
}

function authHeaders(): Record<string, string> {
  const h: Record<string, string> = { "Content-Type": "application/json" };
  const token = localStorage.getItem("token");
  if (token) h["Authorization"] = "Bearer " + token;
  return h;
}

async function saveName() {
  const name = editName.value.trim();
  if (!name) return;
  saving.value = true;
  try {
    const res = await fetch(`/api/health-profile/${profile.value.userId}/username`, {
      method: "POST",
      headers: authHeaders(),
      body: JSON.stringify({ userName: name }),
    });
    const json = await res.json();
    if (json.success) {
      profile.value.userName = name;
      localStorage.setItem("userName", name);
      editName.value = "";
      editingName.value = false;
    }
  } catch (e) {
    console.error(e);
  } finally {
    saving.value = false;
  }
}

function formatTime(t: string): string {
  if (!t) return "未知";
  return new Date(t).toLocaleString("zh-CN");
}

async function loadData() {
  loading.value = true;
  const userId = localStorage.getItem("userId");
  if (!userId) return;

  try {
    const h = authHeaders();
    const [profileRes, diagRes] = await Promise.all([
      fetch(`/api/health-profile/${userId}`, { headers: h }),
      fetch(`/api/health-profile/${userId}/diagnoses?limit=50`, { headers: h }),
    ]);
    const pJson = await profileRes.json();
    const dJson = await diagRes.json();
    if (pJson.success) profile.value = pJson.data;
    if (dJson.success) diagnoses.value = dJson.data || [];
  } catch (e) {
    console.error(e);
  } finally {
    loading.value = false;
  }
}

onMounted(loadData);
</script>

<style scoped>
.profile-page { min-height: 100%; }
.panel { background: #fff; border-radius: 20px; box-shadow: 0 4px 20px rgba(0,0,0,0.08); overflow: hidden; }
.panel-header { padding: 28px 32px; background: linear-gradient(135deg,#e0f2fe 0,#bae6fd 100%); }
.panel-title { display: flex; align-items: center; gap: 12px; margin: 0; font-size: 22px; font-weight: 700; color: #0369a1; }
.panel-icon { font-size: 24px; }
.panel-desc { margin-top: 8px; color: #0284c7; font-size: 14px; }

.loading { padding: 60px; text-align: center; color: #64748b; }
.spinner { display: inline-block; width: 20px; height: 20px; border: 3px solid #e2e8f0; border-top-color: #0ea5e9; border-radius: 50%; animation: spin 0.6s linear infinite; margin-right: 12px; vertical-align: middle; }
@keyframes spin { to { transform: rotate(360deg); } }

.section { padding: 24px 32px; border-bottom: 1px solid #f1f5f9; }
.section h3 { margin: 0 0 16px; font-size: 16px; color: #1e293b; }

.info-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 16px; }
.info-item { display: flex; flex-direction: column; gap: 4px; }
.info-item .label { font-size: 12px; color: #94a3b8; }
.info-item .value { font-size: 14px; color: #1e293b; font-weight: 500; }
.name-display { display: flex; align-items: center; gap: 8px; }
.name-display .value { font-size: 14px; color: #1e293b; font-weight: 500; }
.btn-edit-name { background: none; border: none; cursor: pointer; font-size: 14px; padding: 2px; }
.name-edit { display: flex; gap: 8px; align-items: center; }
.name-input { flex: 1; padding: 6px 10px; border: 2px solid #e2e8f0; border-radius: 8px; font-size: 14px; }
.name-input:focus { outline: none; border-color: #0ea5e9; }
.btn-save-name { padding: 6px 14px; background: #0ea5e9; color: #fff; border: none; border-radius: 8px; font-size: 13px; cursor: pointer; }
.btn-save-name:hover { background: #0284c7; }
.btn-save-name:disabled { background: #94a3b8; cursor: not-allowed; }
.btn-cancel { padding: 6px 14px; background: #f1f5f9; color: #64748b; border: 1px solid #e2e8f0; border-radius: 8px; font-size: 13px; cursor: pointer; }

.value.badge.PATIENT { color: #1e40af; background: #dbeafe; padding: 2px 10px; border-radius: 12px; display: inline-block; width: fit-content; }
.value.badge.ADMIN { color: #166534; background: #dcfce7; padding: 2px 10px; border-radius: 12px; display: inline-block; width: fit-content; }

.tags { display: flex; flex-wrap: wrap; gap: 8px; }
.tag { padding: 6px 14px; border-radius: 20px; font-size: 13px; }
.tag.symptom { background: #dbeafe; color: #1e40af; }
.tag.syndrome { background: #fce7f3; color: #be185d; }
.empty-text { color: #94a3b8; font-size: 14px; }

.diagnosis-card { background: #f8fafc; border-radius: 12px; padding: 16px; margin-bottom: 12px; }
.diagnosis-header { display: flex; justify-content: space-between; align-items: center; margin-bottom: 12px; }
.diagnosis-time { font-size: 13px; color: #64748b; }
.diagnosis-status { font-size: 12px; padding: 3px 10px; border-radius: 10px; }
.diagnosis-status.DRAFT_AI { background: #fef3c7; color: #92400e; }
.diagnosis-status.APPROVED_BY_DOCTOR { background: #dcfce7; color: #166534; }
.diagnosis-status.REJECTED { background: #fee2e2; color: #991b1b; }

.heatmap-row { display: flex; flex-wrap: wrap; gap: 6px; margin-bottom: 8px; }
.heatmap-tag { padding: 4px 10px; border-radius: 12px; background: #0ea5e9; color: #fff; font-size: 12px; }

.syndrome-row { display: flex; align-items: center; gap: 6px; font-size: 13px; }
.syndrome-row .label { color: #64748b; }
.mini-tag { padding: 2px 8px; background: #fce7f3; color: #be185d; border-radius: 8px; font-size: 12px; }
</style>
