<template>
  <div class="app">
    <header v-if="isLoggedIn" class="top">
      <div class="logo">
        <span class="logo-icon">🌿</span>
        <span class="logo-text">中医药智能问诊平台</span>
        <span class="user-info">你好, {{ displayName }}</span>
      </div>
      <nav class="nav">
        <template v-if="isDoctor">
          <RouterLink to="/doctor" class="nav-link">
            <span class="nav-icon">🏥</span>
            医生工作台
          </RouterLink>
        </template>
        <template v-else>
          <RouterLink to="/chat" class="nav-link">
            <span class="nav-icon">🩺</span>
            智能问诊
          </RouterLink>
          <RouterLink to="/kb" class="nav-link">
            <span class="nav-icon">📖</span>
            知识科普
          </RouterLink>
          <RouterLink to="/recommend" class="nav-link">
            <span class="nav-icon">✨</span>
            个性推荐
          </RouterLink>
          <RouterLink to="/prescriptions" class="nav-link">
            <span class="nav-icon">📋</span>
            方剂库
          </RouterLink>
          <RouterLink to="/profile" class="nav-link">
            <span class="nav-icon">👤</span>
            健康档案
          </RouterLink>
          <RouterLink to="/payment" class="nav-link">
            <span class="nav-icon">💳</span>
            支付中心
          </RouterLink>
        </template>
        <button @click="logout" class="logout-btn">退出登录</button>
      </nav>
    </header>

    <main class="main">
      <RouterView />
    </main>
  </div>
</template>

<script setup lang="ts">
import { computed } from "vue";
import { useRouter } from "vue-router";

const router = useRouter();

const displayName = computed(() => {
  router.currentRoute.value;
  return localStorage.getItem("userName") || localStorage.getItem("userId") || "访客";
});

const isLoggedIn = computed(() => {
  router.currentRoute.value;
  return !!localStorage.getItem("userId") && router.currentRoute.value.path !== "/login";
});

const isDoctor = computed(() => {
  router.currentRoute.value;
  return localStorage.getItem("role") === "DOCTOR";
});

function logout() {
  localStorage.clear();
  router.push("/login");
}
</script>

<style scoped>
.app {
  min-height: 100vh;
  background: linear-gradient(135deg, #f5f7fa 0%, #e4e8ec 100%);
}

.top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 24px;
  padding: 16px 32px;
  background: linear-gradient(135deg, #1a5f4a 0%, #2d8a6e 100%);
  box-shadow: 0 4px 20px rgba(0, 0, 0, 0.1);
}

.logo {
  display: flex;
  align-items: center;
  gap: 10px;
}

.logo-icon {
  font-size: 28px;
}

.logo-text {
  font-size: 20px;
  font-weight: 700;
  color: #ffffff;
  letter-spacing: 1px;
}

.user-info {
  margin-left: 20px;
  padding: 4px 12px;
  background: rgba(255,255,255,0.2);
  border-radius: 20px;
  font-size: 14px;
  color: #fff;
}

.nav {
  display: flex;
  gap: 8px;
  align-items: center;
}

.nav-link {
  display: flex;
  align-items: center;
  gap: 6px;
  color: rgba(255, 255, 255, 0.85);
  text-decoration: none;
  padding: 10px 18px;
  border-radius: 12px;
  font-weight: 500;
  transition: all 0.3s ease;
}

.nav-link:hover {
  background: rgba(255, 255, 255, 0.15);
  color: #ffffff;
  transform: translateY(-2px);
}

.nav-link.router-link-active {
  background: rgba(255, 255, 255, 0.25);
  color: #ffffff;
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.15);
}

.nav-icon {
  font-size: 16px;
}

.logout-btn {
  margin-left: 16px;
  padding: 8px 16px;
  background: rgba(255,255,255,0.15);
  color: white;
  border: none;
  border-radius: 8px;
  cursor: pointer;
  font-size: 14px;
}

.logout-btn:hover {
  background: rgba(255,255,255,0.25);
}

.main {
  padding: 24px;
  max-width: 1400px;
  margin: 0 auto;
}

@media (max-width: 768px) {
  .top {
    flex-direction: column;
    padding: 16px;
  }
  
  .nav {
    flex-wrap: wrap;
    justify-content: center;
  }
  
  .nav-link {
    padding: 8px 12px;
    font-size: 14px;
  }
}
</style>