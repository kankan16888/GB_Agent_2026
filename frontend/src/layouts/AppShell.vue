<script setup lang="ts">
import { computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElButton } from 'element-plus'
import { useSessionStore } from '../stores/session'
import ScopeBadge from '../components/ScopeBadge.vue'

const session = useSessionStore()
const router = useRouter()
const isAdmin = computed(() => session.hasRole('tenant_admin'))

onMounted(() => {
  if (!session.me) {
    session.loadMe().catch(() => undefined)
  }
})

async function logout() {
  await session.logout()
  router.push('/login')
}
</script>

<template>
  <div class="shell">
    <header class="topbar">
      <span class="brand">CDAgent</span>
      <ScopeBadge
        v-if="session.scope"
        :stores="session.scope.stores"
        :categories="session.scope.categories"
        :all="isAdmin"
      />
      <nav class="nav">
        <router-link to="/">工作台</router-link>
        <template v-if="isAdmin">
          <router-link to="/admin/users">用户</router-link>
          <router-link to="/admin/scopes">范围</router-link>
          <router-link to="/admin/connection">连接</router-link>
          <router-link to="/admin/audit">审计</router-link>
        </template>
      </nav>
      <el-button size="small" @click="logout">退出</el-button>
    </header>
    <main class="content">
      <router-view />
    </main>
  </div>
</template>

<style scoped>
.shell {
  min-height: 100vh;
  background: #f5f7fa;
}
.topbar {
  display: flex;
  align-items: center;
  gap: 16px;
  padding: 12px 24px;
  background: #fff;
  border-bottom: 1px solid #e4e7ed;
}
.brand {
  font-weight: 700;
  font-size: 18px;
}
.nav {
  display: flex;
  gap: 12px;
  flex: 1;
}
.nav a {
  color: #303133;
  text-decoration: none;
}
.nav a.router-link-active {
  color: #409eff;
  font-weight: 600;
}
.content {
  padding: 24px;
}
</style>
