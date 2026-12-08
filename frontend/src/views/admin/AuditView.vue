<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElButton, ElInput, ElMessage, ElTable, ElTableColumn, ElTag } from 'element-plus'
import { auditPage, verifyAuditChain, type AuditEvent, type VerifyResult } from '../../api/admin'

const items = ref<AuditEvent[]>([])
const page = ref(0)
const size = 20
const total = ref(0)
const action = ref('')
const verifyResult = ref<VerifyResult | null>(null)

async function load() {
  const result = await auditPage(page.value, size, action.value || undefined)
  items.value = result.items
  total.value = result.total
}

async function verify() {
  verifyResult.value = await verifyAuditChain()
  ElMessage.success(verifyResult.value.valid ? '审计链有效' : '审计链已断')
}

onMounted(load)
</script>

<template>
  <section>
    <h2>审计</h2>
    <div class="toolbar">
      <el-input v-model="action" placeholder="按动作筛选，如 login.succeeded" style="width: 280px" />
      <div class="actions">
        <el-button @click="page = Math.max(0, page - 1); load()">上一页</el-button>
        <el-button @click="page = page + 1; load()">下一页</el-button>
        <el-button type="primary" @click="verify">校验链</el-button>
      </div>
    </div>

    <p v-if="verifyResult">
      校验结果：valid={{ verifyResult.valid }}，checked={{ verifyResult.checked }}，firstBrokenAuditId={{
        verifyResult.firstBrokenAuditId ?? '无'
      }}
    </p>

    <el-table :data="items" border>
      <el-table-column prop="auditId" label="ID" width="90" />
      <el-table-column prop="action" label="动作" width="200" />
      <el-table-column prop="result" label="结果" width="100" />
      <el-table-column prop="occurredAt" label="时间" width="220" />
      <el-table-column prop="traceId" label="Trace" min-width="200" />
      <el-table-column label="状态" width="100">
        <template #default="{ row }">
          <el-tag :type="row.result === 'success' ? 'success' : 'warning'" size="small">{{ row.result }}</el-tag>
        </template>
      </el-table-column>
    </el-table>
    <p class="total">共 {{ total }} 条</p>
  </section>
</template>

<style scoped>
.toolbar {
  display: flex;
  justify-content: space-between;
  margin-bottom: 12px;
}
.actions {
  display: flex;
  gap: 8px;
}
.total {
  color: #909399;
  font-size: 12px;
}
</style>
