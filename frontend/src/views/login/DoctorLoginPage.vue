<template>
  <div class="login-page">
    <div class="login-card">
      <div class="login-header">
        <div class="logo-icon">👨‍⚕️</div>
        <h1>医生登录</h1>
        <p class="subtitle">中医药智能问诊平台 · 医生工作台</p>
      </div>

      <form @submit.prevent="login" class="login-form">
        <div class="field">
          <label>医生账号</label>
          <input v-model="userId" type="text" placeholder="doctor01" class="input" />
        </div>
        <div class="field">
          <label>密码</label>
          <input v-model="password" type="password" placeholder="默认密码 123456" class="input" />
        </div>
        <button type="submit" class="btn-login" :disabled="loading">
          {{ loading ? '登录中...' : '🔓 登录医生工作台' }}
        </button>
        <p v-if="error" class="error">{{ error }}</p>
      </form>

      <div class="links">
        <RouterLink to="/login" class="link">患者登录</RouterLink>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref } from "vue";
import { useRouter } from "vue-router";

const router = useRouter();
const userId = ref("doctor01");
const password = ref("123456");
const loading = ref(false);
const error = ref("");

async function login() {
  if (!userId.value.trim()) { error.value = "请输入医生账号"; return; }
  loading.value = true;
  error.value = "";
  try {
    const res = await fetch("/api/auth/login", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ userId: userId.value.trim(), password: password.value, role: "DOCTOR" }),
    });
    const json = await res.json();
    if (json?.success) {
      const d = json.data;
      localStorage.setItem("userId", d.userId);
      localStorage.setItem("userName", d.userName);
      localStorage.setItem("role", d.role);
      localStorage.setItem("token", d.token || "");
      router.push("/doctor");
    } else {
      error.value = json?.message || "登录失败";
    }
  } catch (e: any) {
    error.value = "网络错误: " + (e.message || "");
  } finally {
    loading.value = false;
  }
}
</script>

<style scoped>
.login-page {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(135deg, #f0fdf4 0%, #dcfce7 100%);
}
.login-card {
  background: #fff;
  border-radius: 20px;
  padding: 36px;
  width: 380px;
  box-shadow: 0 20px 60px rgba(0, 0, 0, 0.1);
}
.login-header { text-align: center; margin-bottom: 28px; }
.logo-icon { font-size: 48px; margin-bottom: 12px; }
h1 { margin: 0; font-size: 22px; color: #1e293b; }
.subtitle { margin: 8px 0 0; color: #64748b; font-size: 13px; }
.field { margin-bottom: 16px; }
.field label { display: block; font-size: 13px; color: #475569; margin-bottom: 4px; }
.input {
  width: 100%; padding: 12px; border: 2px solid #e2e8f0; border-radius: 10px;
  font-size: 15px; box-sizing: border-box;
}
.input:focus { outline: none; border-color: #22c55e; }
.btn-login {
  width: 100%; padding: 14px; background: #22c55e; color: #fff;
  border: none; border-radius: 10px; font-size: 16px; font-weight: 600;
  cursor: pointer; margin-top: 8px;
}
.btn-login:hover { background: #16a34a; }
.btn-login:disabled { opacity: 0.6; }
.error { color: #dc2626; font-size: 13px; text-align: center; margin-top: 12px; }
.links { text-align: center; margin-top: 20px; }
.link { color: #22c55e; text-decoration: none; font-size: 14px; }
.link:hover { text-decoration: underline; }
.sep { margin: 0 8px; color: #cbd5e1; }
</style>
