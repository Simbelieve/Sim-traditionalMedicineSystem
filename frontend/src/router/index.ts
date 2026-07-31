import { createRouter, createWebHistory } from "vue-router";

import ChatPage from "../views/chat/ChatPage.vue";
import ArticleList from "../views/kb/ArticleList.vue";
import RecommendPage from "../views/recommend/RecommendPage.vue";
import DoctorDesk from "../views/doctor/DoctorDesk.vue";
import LoginPage from "../views/login/LoginPage.vue";
import DoctorLoginPage from "../views/login/DoctorLoginPage.vue";
import UserProfile from "../views/profile/UserProfile.vue";
import PrescriptionsPage from "../views/prescription/PrescriptionsPage.vue";
import PaymentPage from "../views/payment/PaymentPage.vue";

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: "/", redirect: "/login" },
    { path: "/login", component: LoginPage },
    { path: "/doctor-login", component: DoctorLoginPage },
    { path: "/chat", component: ChatPage },
    { path: "/kb", component: ArticleList },
    { path: "/recommend", component: RecommendPage },
    { path: "/prescriptions", component: PrescriptionsPage },
    { path: "/profile", component: UserProfile },
    { path: "/doctor", component: DoctorDesk },
    { path: "/payment", component: PaymentPage },
  ],
});

router.beforeEach((to, _from, next) => {
  const role = localStorage.getItem("role");
  const userId = localStorage.getItem("userId");
  
  if (to.path === "/login" || to.path === "/doctor-login") {
    next();
    return;
  }
  
  if (!userId) {
    next("/login");
    return;
  }
  
  if (to.path === "/doctor" && role !== "DOCTOR") {
    next("/chat");
    return;
  }
  
  next();
});

export default router;