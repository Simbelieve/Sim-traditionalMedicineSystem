<template>
  <div class="pay-page">
    <h2>💳 我的账单</h2>

    <p v-if="loadError" class="error-msg">{{ loadError }}</p>
    <p v-if="loading" class="loading-msg">加载中...</p>

    <div class="section">
      <h3>📌 待支付账单</h3>
      <div v-for="o in pendingOrders" :key="o.id" class="bill-card pending">
        <div class="bill-top">
          <span class="bill-desc">{{ o.description || '在线问诊费用' }}</span>
          <span class="bill-amount">{{ (o.amountCent / 100).toFixed(2) }} 元</span>
        </div>
        <div class="bill-mid">
          <span class="bill-id">诊单 #{{ o.diagnosisRequestId }}</span>
          <span class="bill-time">{{ formatTime(o.createdAt) }}</span>
        </div>
        <div class="bill-action">
          <button class="btn-pay" @click="simulatePay(o.id)" :disabled="payingId === o.id">
            {{ payingId === o.id ? '支付中...' : '立即支付' }}
          </button>
          <p class="hint">演示环境模拟微信支付</p>
        </div>
        <p v-if="paySuccess && paySuccessOrder === o.id" class="success-msg">✅ 支付成功！</p>
        <p v-if="payError && payErrorOrder === o.id" class="error">{{ payError }}</p>
      </div>
      <div v-if="pendingOrders.length === 0" class="empty">暂无待支付账单</div>
    </div>

    <div class="section">
      <h3>✅ 已支付账单</h3>
      <div v-for="o in paidOrders" :key="o.id" class="bill-card paid">
        <div class="bill-top">
          <span class="bill-desc">{{ o.description || '在线问诊费用' }}</span>
          <span class="bill-amount">{{ (o.amountCent / 100).toFixed(2) }} 元</span>
        </div>
        <div class="bill-mid">
          <span class="bill-id">诊单 #{{ o.diagnosisRequestId }}</span>
          <span class="bill-time">{{ formatTime(o.createdAt) }}</span>
        </div>
        <div class="bill-status-row">
          <span class="status PAID">已支付</span>
        </div>
      </div>
      <div v-if="paidOrders.length === 0" class="empty">暂无已支付账单</div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, onMounted } from "vue";

const userId = localStorage.getItem("userId") || "anonymous";
const orders = ref<any[]>([]);
const payingId = ref<number | null>(null);
const paySuccess = ref(false);
const paySuccessOrder = ref<number | null>(null);
const payError = ref("");
const payErrorOrder = ref<number | null>(null);
const loadError = ref("");
const loading = ref(true);

const pendingOrders = computed(() => orders.value.filter(o => o.status === 'CREATED'));
const paidOrders = computed(() => orders.value.filter(o => o.status === 'PAID'));

function formatTime(t: string) {
  if (!t) return "";
  return t.replace("T", " ").substring(0, 19);
}

function authHeaders(): Record<string, string> {
  const h: Record<string, string> = {};
  const token = localStorage.getItem("token");
  if (token) h["Authorization"] = "Bearer " + token;
  return h;
}

async function simulatePay(orderId: number) {
  payingId.value = orderId;
  payError.value = "";
  payErrorOrder.value = null;
  paySuccess.value = false;
  paySuccessOrder.value = null;
  try {
    const res = await fetch(`/api/pay/simulate?orderId=${orderId}`, { method: "POST", headers: authHeaders() });
    const json = await res.json();
    if (json?.success) {
      paySuccess.value = true;
      paySuccessOrder.value = orderId;
      loadOrders();
    } else {
      payError.value = json?.message || "支付失败";
      payErrorOrder.value = orderId;
    }
  } catch (e: any) {
    payError.value = "支付失败: " + (e.message || "");
    payErrorOrder.value = orderId;
  } finally {
    payingId.value = null;
  }
}

async function loadOrders() {
  loading.value = true;
  loadError.value = "";
  try {
    const res = await fetch(`/api/pay/orders?userId=${userId}`, { headers: authHeaders() });
    if (!res.ok) {
      loadError.value = `HTTP ${res.status}: ${res.statusText}`;
      return;
    }
    const json = await res.json();
    if (json?.success) {
      orders.value = json.data || [];
      if (orders.value.length === 0) {
        loadError.value = "暂无订单数据，请确认医生已审批并发送账单";
      }
    } else {
      loadError.value = json?.message || "获取订单失败";
    }
  } catch (e: any) {
    loadError.value = "网络错误: " + (e.message || "无法连接到服务器");
  } finally {
    loading.value = false;
  }
}

onMounted(() => loadOrders());
</script>

<style scoped>
.pay-page { max-width: 600px; margin: 0 auto; padding: 24px; }
.pay-page h2 { color: #1e293b; margin: 0 0 24px; font-size: 20px; }
.section { margin-bottom: 32px; }
.section h3 { color: #334155; margin: 0 0 16px; font-size: 16px; }

.bill-card { padding: 16px 20px; border-radius: 12px; margin-bottom: 12px; }
.bill-card.pending { background: #fffbeb; border: 1px solid #fde68a; }
.bill-card.paid { background: #f0fdf4; border: 1px solid #bbf7d0; }

.bill-top { display: flex; justify-content: space-between; align-items: center; margin-bottom: 8px; }
.bill-desc { font-weight: 600; color: #1e293b; font-size: 15px; }
.bill-amount { font-size: 18px; font-weight: 700; color: #dc2626; }
.bill-card.paid .bill-amount { color: #16a34a; }

.bill-mid { display: flex; justify-content: space-between; font-size: 13px; color: #64748b; margin-bottom: 12px; }
.bill-id { color: #475569; }

.bill-action { margin-top: 4px; }
.bill-status-row { margin-top: 4px; }

.btn-pay { padding: 10px 24px; background: #22c55e; color: #fff; border: none; border-radius: 8px; font-size: 14px; font-weight: 600; cursor: pointer; width: 100%; }
.btn-pay:hover { background: #16a34a; }
.btn-pay:disabled { opacity: 0.6; cursor: not-allowed; }

.hint { color: #94a3b8; font-size: 11px; margin-top: 6px; text-align: center; }

.success-msg { color: #16a34a; font-size: 13px; margin-top: 8px; text-align: center; }
.error { color: #dc2626; font-size: 13px; margin-top: 8px; text-align: center; }

.status { display: inline-block; font-size: 12px; padding: 3px 10px; border-radius: 8px; }
.status.PAID { background: #dcfce7; color: #166534; }

.empty { text-align: center; padding: 32px; color: #94a3b8; font-size: 14px; }
.error-msg { color: #dc2626; font-size: 13px; padding: 12px; background: #fef2f2; border-radius: 8px; margin-bottom: 16px; text-align: center; }
.loading-msg { text-align: center; padding: 20px; color: #64748b; font-size: 14px; }
</style>
