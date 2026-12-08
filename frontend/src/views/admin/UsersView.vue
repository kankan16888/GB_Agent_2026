<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import {
  ElButton,
  ElDialog,
  ElInput,
  ElMessage,
  ElOption,
  ElSelect,
  ElTable,
  ElTableColumn,
  ElTag
} from 'element-plus'
import {
  createUser,
  disableUser,
  listUsers,
  scopeOptions,
  type Option,
  type UserSummary
} from '../../api/admin'

const users = ref<UserSummary[]>([])
const stores = ref<Option[]>([])
const categories = ref<Option[]>([])
const dialogVisible = ref(false)
const form = reactive({
  username: '',
  displayName: '',
  password: '',
  roleCodes: [] as string[],
  storeCodes: [] as string[],
  categoryCodes: [] as string[]
})

const roleOptions = [
  { code: 'store_manager', name: '店长' },
  { code: 'regional_manager', name: '区域经理' },
  { code: 'merchandise_manager', name: '商品主管' },
  { code: 'merchandise_specialist', name: '商品专员' },
  { code: 'tenant_admin', name: '租户管理员' }
]

async function refresh() {
  users.value = await listUsers()
  const options = await scopeOptions()
  stores.value = options.stores
  categories.value = options.categories
}

async function submit() {
  try {
    await createUser({ ...form })
    ElMessage.success('用户已创建')
    dialogVisible.value = false
    form.username = ''
    form.displayName = ''
    form.password = ''
    form.roleCodes = []
    form.storeCodes = []
    form.categoryCodes = []
    await refresh()
  } catch {
    ElMessage.error('创建失败：用户名可能重复或参数不合法')
  }
}

async function disable(id: string) {
  await disableUser(id)
  ElMessage.success('用户已停用')
  await refresh()
}

onMounted(refresh)
</script>

<template>
  <section>
    <div class="toolbar">
      <h2>用户管理</h2>
      <el-button type="primary" @click="dialogVisible = true">新建用户</el-button>
    </div>

    <el-table :data="users" border>
      <el-table-column prop="username" label="用户名" width="160" />
      <el-table-column prop="displayName" label="显示名" width="160" />
      <el-table-column label="角色" min-width="200">
        <template #default="{ row }">
          <el-tag v-for="role in row.roles" :key="role" size="small" style="margin-right: 4px">
            {{ role }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="门店" min-width="140">
        <template #default="{ row }">{{ row.stores.join('、') || '—' }}</template>
      </el-table-column>
      <el-table-column label="品类" min-width="140">
        <template #default="{ row }">{{ row.categories.join('、') || '—' }}</template>
      </el-table-column>
      <el-table-column prop="status" label="状态" width="100" />
      <el-table-column label="操作" width="120">
        <template #default="{ row }">
          <el-button size="small" type="danger" :disabled="row.status !== 'active'" @click="disable(row.id)">
            停用
          </el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="dialogVisible" title="新建用户" width="480px">
      <div class="form-grid">
        <el-input v-model="form.username" placeholder="用户名" />
        <el-input v-model="form.displayName" placeholder="显示名" />
        <el-input v-model="form.password" type="password" show-password placeholder="初始密码（至少 12 位）" />
        <el-select v-model="form.roleCodes" multiple placeholder="角色" style="width: 100%">
          <el-option v-for="role in roleOptions" :key="role.code" :label="role.name" :value="role.code" />
        </el-select>
        <el-select v-model="form.storeCodes" multiple placeholder="门店" style="width: 100%">
          <el-option v-for="store in stores" :key="store.code" :label="`${store.code} ${store.name}`" :value="store.code" />
        </el-select>
        <el-select v-model="form.categoryCodes" multiple placeholder="品类" style="width: 100%">
          <el-option
            v-for="category in categories"
            :key="category.code"
            :label="`${category.code} ${category.name}`"
            :value="category.code"
          />
        </el-select>
      </div>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" @click="submit">创建</el-button>
      </template>
    </el-dialog>
  </section>
</template>

<style scoped>
.toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 16px;
}
.form-grid {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
</style>
