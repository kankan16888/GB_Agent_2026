<script setup lang="ts">
import { useSessionStore } from '../stores/session'

const session = useSessionStore()
</script>

<template>
  <section>
    <h2>工作台</h2>
    <p>当前用户：{{ session.me?.displayName }}</p>
    <p>角色：{{ session.roles.join('、') || '无' }}</p>
    <p>管理端功能请从顶栏进入；无权限页面会显示 403。</p>
  </section>
</template>
