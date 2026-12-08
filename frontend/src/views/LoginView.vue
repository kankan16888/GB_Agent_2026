<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElButton, ElInput, ElMessage } from 'element-plus'
import { useSessionStore } from '../stores/session'

const session = useSessionStore()
const router = useRouter()
const loading = ref(false)
const form = reactive({ tenantCode: 'trial-a', username: '', password: '' })

async function submit() {
  loading.value = true
  try {
    await session.login(form.tenantCode, form.username, form.password)
    router.push(session.hasRole('tenant_admin') ? '/admin/users' : '/')
  } catch {
    ElMessage.error('登录失败，请检查租户、用户名与密码')
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <main class="login-page">
    <section class="login-card">
      <h1>CDAgent 登录</h1>
      <label>
        租户编码
        <el-input v-model="form.tenantCode" placeholder="trial-a" />
      </label>
      <label>
        用户名
        <el-input v-model="form.username" placeholder="用户名" />
      </label>
      <label>
        密码
        <el-input v-model="form.password" type="password" show-password placeholder="密码" />
      </label>
      <el-button type="primary" :loading="loading" @click="submit">登录</el-button>
    </section>
  </main>
</template>

<style scoped>
.login-page {
  display: flex;
  justify-content: center;
  padding-top: 15vh;
  min-height: 100vh;
  background: #f5f7fa;
}
.login-card {
  width: 320px;
  padding: 28px;
  background: #fff;
  border-radius: 8px;
  display: flex;
  flex-direction: column;
  gap: 14px;
}
label {
  display: flex;
  flex-direction: column;
  gap: 6px;
  font-size: 13px;
  color: #606266;
}
</style>
