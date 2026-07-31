<script setup lang="ts">
import { ref } from "vue";
import { useRouter } from "vue-router";

const router = useRouter();
const userId = ref("");
const password = ref("");
const error = ref("");
const loading = ref(false);

async function userLogin() {
  if (!userId.value.trim()) {
    error.value = "请输入账号";
    return;
  }
  loading.value = true;
  error.value = "";
  try {
    const res = await fetch("/api/auth/login", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ userId: userId.value, password: password.value || "123456", role: "STUDENT" }),
    });
    if (!res.ok) throw new Error("登录失败");
    const data = await res.json();
    if (data.success) {
      localStorage.setItem("userId", data.data?.userId || userId.value);
      localStorage.setItem("role", data.data?.role || "PATIENT");
      localStorage.setItem("userName", data.data?.userName || "用户");
      localStorage.setItem("token", data.data?.token || "");
      router.push("/chat");
    } else {
      error.value = data.message || "登录失败";
    }
  } catch (e: any) {
    error.value = "登录失败，请检查账号";
  } finally {
    loading.value = false;
  }
}
</script>

<template>
  <div class="login-container">
    <div class="login-box">
      <h1 class="title">中医智能问诊系统</h1>

      <div class="user-login">
        <h2>用户登录</h2>
        <div class="form-group">
          <input v-model="userId" type="text" placeholder="请输入账号" class="input" />
        </div>
        <div class="form-group">
          <input v-model="password" type="password" placeholder="密码（默认: 123456）" class="input" />
        </div>
        <button @click="userLogin" :disabled="loading" class="btn-primary">
          {{ loading ? "登录中..." : "用户登录" }}
        </button>
      </div>

      <div class="admin-link">
        <RouterLink to="/doctor-login" class="admin-entry">医生登录 →</RouterLink>
      </div>

      <p v-if="error" class="error">{{ error }}</p>
    </div>
  </div>
</template>

<style scoped>
.login-container {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
}
.login-box {
  background: white;
  padding: 40px;
  border-radius: 16px;
  box-shadow: 0 20px 60px rgba(0,0,0,0.3);
  width: 400px;
}
.title {
  text-align: center;
  color: #333;
  margin-bottom: 30px;
  font-size: 24px;
}
.user-login h2 {
  color: #4a5568;
  margin-bottom: 20px;
  font-size: 18px;
  text-align: center;
}
.form-group {
  margin-bottom: 15px;
}
.input {
  width: 100%;
  padding: 12px 15px;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  font-size: 14px;
  box-sizing: border-box;
}
.input:focus {
  outline: none;
  border-color: #667eea;
}
.btn-primary {
  width: 100%;
  padding: 12px;
  background: #667eea;
  color: white;
  border: none;
  border-radius: 8px;
  font-size: 16px;
  cursor: pointer;
}
.btn-primary:hover {
  background: #5a67d8;
}
.btn-primary:disabled {
  background: #a0aec0;
}
.admin-link {
  text-align: center;
  margin-top: 20px;
}
.admin-entry {
  color: #718096;
  font-size: 14px;
  text-decoration: none;
  transition: color 0.2s;
}
.admin-entry:hover {
  color: #4a5568;
}
.error {
  color: #e53e3e;
  text-align: center;
  margin-top: 15px;
  font-size: 14px;
}
</style>
