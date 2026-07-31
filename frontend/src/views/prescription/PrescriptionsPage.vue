<template>
  <div class="prescriptions-page">
    <div class="hero">
      <h1>📋 中药方剂库</h1>
      <p>浏览经典中药方剂，了解组成、功效与用法</p>
    </div>

    <div v-if="loading" class="loading">
      <span class="spinner"></span><span>加载中...</span>
    </div>

    <div v-else class="grid">
      <div v-for="p in prescriptions" :key="p.id" class="card" @click="openDetail(p)">
        <div class="card-header">
          <h3>{{ p.name }}</h3>
          <span class="badge">{{ (p.herbs || '').split(',').length }} 味</span>
        </div>
        <p class="desc">{{ p.description || '暂无描述' }}</p>
        <div class="tags">
          <span v-for="h in (p.herbs || '').split(',').slice(0, 6)" :key="h" class="herb-tag">{{ h }}</span>
          <span v-if="(p.herbs || '').split(',').length > 6" class="herb-more">+{{ (p.herbs || '').split(',').length - 6 }}</span>
        </div>
      </div>
      <div v-if="prescriptions.length === 0" class="empty">暂无处方数据</div>
    </div>

    <div v-if="showDetail" class="modal-overlay" @click.self="showDetail = false">
      <div class="modal-content">
        <h2>{{ detail.name }}</h2>
        <div class="detail-section">
          <h4>📝 功效</h4>
          <p>{{ detail.description || '暂无' }}</p>
        </div>
        <div class="detail-section">
          <h4>🎯 适应症</h4>
          <p>{{ detail.indications || '暂无' }}</p>
        </div>
        <div class="detail-section">
          <h4>🌿 药材组成</h4>
          <div class="herb-list">
            <span v-for="h in (detail.herbs || '').split(',')" :key="h" class="herb-item">{{ h }}</span>
          </div>
        </div>
        <div class="detail-section" v-if="detail.usageGuide">
          <h4>💊 用法</h4>
          <p>{{ detail.usageGuide }}</p>
        </div>
        <div class="detail-section" v-if="detail.contraindications">
          <h4>⚠️ 禁忌</h4>
          <p class="warn">{{ detail.contraindications }}</p>
        </div>
        <button class="btn-close" @click="showDetail = false">关闭</button>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from "vue";

type Prescription = {
  id: number; name: string; description: string; indications: string;
  herbs: string; usageGuide: string; contraindications: string; createdAt: string;
};

const prescriptions = ref<Prescription[]>([]);
const loading = ref(false);
const showDetail = ref(false);
const detail = ref<Prescription>({} as Prescription);

async function load() {
  loading.value = true;
  try {
    const h: Record<string, string> = {};
    const token = localStorage.getItem("token");
    if (token) h["Authorization"] = "Bearer " + token;
    const res = await fetch("/api/prescriptions/templates?limit=50", { headers: h });
    const json = await res.json();
    if (json?.success) prescriptions.value = json.data || [];
  } catch (e) { console.error(e); }
  finally { loading.value = false; }
}

function openDetail(p: Prescription) {
  detail.value = p;
  showDetail.value = true;
}

onMounted(load);
</script>

<style scoped>
.prescriptions-page { min-height: 100%; }
.hero {
  background: linear-gradient(135deg, #fef3c7, #fde68a);
  border-radius: 20px; padding: 32px; margin-bottom: 24px; text-align: center;
}
.hero h1 { margin: 0 0 8px; color: #92400e; font-size: 26px; }
.hero p { margin: 0; color: #b45309; font-size: 15px; }
.loading { text-align: center; padding: 60px; color: #64748b; }
.spinner { display: inline-block; width: 20px; height: 20px; border: 3px solid #fde68a; border-top-color: #d97706; border-radius: 50%; animation: spin 0.6s linear infinite; margin-right: 10px; vertical-align: middle; }
@keyframes spin { to { transform: rotate(360deg); } }
.grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(320px, 1fr)); gap: 16px; }
.card {
  background: #fff; border-radius: 16px; padding: 20px; cursor: pointer;
  transition: all 0.2s; box-shadow: 0 2px 8px rgba(0,0,0,0.06);
}
.card:hover { transform: translateY(-2px); box-shadow: 0 8px 24px rgba(0,0,0,0.1); }
.card-header { display: flex; justify-content: space-between; align-items: center; margin-bottom: 10px; }
.card-header h3 { margin: 0; color: #1e293b; font-size: 17px; }
.badge { font-size: 12px; padding: 2px 10px; background: #dbeafe; color: #1e40af; border-radius: 10px; }
.desc { color: #64748b; font-size: 13px; line-height: 1.6; margin: 0 0 12px; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; }
.tags { display: flex; flex-wrap: wrap; gap: 4px; }
.herb-tag { font-size: 12px; padding: 2px 8px; background: #f0fdf4; color: #166534; border-radius: 6px; }
.herb-more { font-size: 12px; padding: 2px 8px; color: #64748b; }
.empty { grid-column: 1 / -1; text-align: center; padding: 60px; color: #64748b; }
.modal-overlay { position: fixed; top: 0; left: 0; right: 0; bottom: 0; background: rgba(0,0,0,0.5); display: flex; align-items: center; justify-content: center; z-index: 1000; }
.modal-content { background: #fff; border-radius: 16px; padding: 28px; width: 90%; max-width: 600px; max-height: 80vh; overflow-y: auto; }
.modal-content h2 { margin: 0 0 20px; color: #1e293b; }
.detail-section { margin-bottom: 16px; }
.detail-section h4 { margin: 0 0 6px; font-size: 14px; color: #475569; }
.detail-section p { margin: 0; color: #1e293b; font-size: 14px; line-height: 1.6; }
.herb-list { display: flex; flex-wrap: wrap; gap: 6px; }
.herb-item { padding: 4px 10px; background: #f0fdf4; color: #166534; border-radius: 8px; font-size: 13px; }
.warn { color: #991b1b !important; background: #fef2f2; padding: 8px 12px; border-radius: 8px; }
.btn-close { margin-top: 20px; padding: 10px 24px; background: #f1f5f9; color: #475569; border: none; border-radius: 10px; font-size: 14px; cursor: pointer; }
.btn-close:hover { background: #e2e8f0; }
</style>
