<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElTag } from 'element-plus'
import { connectionStatus, type ConnectionStatus } from '../../api/admin'

const status = ref<ConnectionStatus | null>(null)

onMounted(async () => {
  status.value = await connectionStatus()
})
</script>

<template>
  <section>
    <h2>ERP 连接状态</h2>
    <p v-if="status">
      状态：
      <el-tag :type="status.configured ? 'success' : 'info'">
        {{ status.configured ? status.status : '未配置' }}
      </el-tag>
    </p>
    <p>首期只读，不展示、不保存任何密钥。</p>
  </section>
</template>
