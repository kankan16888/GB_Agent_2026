<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { ElButton, ElMessage, ElOption, ElSelect } from 'element-plus'
import {
  listUsers,
  scopeOptions,
  updateScope,
  type Option,
  type UserSummary
} from '../../api/admin'

const users = ref<UserSummary[]>([])
const stores = ref<Option[]>([])
const categories = ref<Option[]>([])
const selectedUserId = ref('')
const selectedStores = ref<string[]>([])
const selectedCategories = ref<string[]>([])

const selectedUser = computed(() => users.value.find((user) => user.id === selectedUserId.value) ?? null)

watch(selectedUser, (user) => {
  selectedStores.value = user ? [...user.stores] : []
  selectedCategories.value = user ? [...user.categories] : []
})

async function refresh() {
  users.value = await listUsers()
  const options = await scopeOptions()
  stores.value = options.stores
  categories.value = options.categories
  if (!selectedUserId.value && users.value.length > 0) {
    selectedUserId.value = users.value[0].id
  }
}

async function save() {
  if (!selectedUser.value) {
    return
  }
  if (selectedStores.value.length === 0 && selectedCategories.value.length === 0) {
    ElMessage.warning('空范围表示该用户看不到任何数据，请确认')
  }
  await updateScope(selectedUserId.value, selectedStores.value, selectedCategories.value)
  ElMessage.success('范围已保存')
  await refresh()
}

onMounted(refresh)
</script>

<template>
  <section>
    <h2>数据范围</h2>
    <div class="row">
      <el-select v-model="selectedUserId" placeholder="选择用户" style="width: 260px">
        <el-option
          v-for="user in users"
          :key="user.id"
          :label="`${user.username}（${user.displayName}）`"
          :value="user.id"
        />
      </el-select>
    </div>

    <div v-if="selectedUser" class="panels">
      <div class="panel">
        <h3>门店</h3>
        <el-select v-model="selectedStores" multiple placeholder="选择门店" style="width: 100%">
          <el-option
            v-for="store in stores"
            :key="store.code"
            :label="`${store.code} ${store.name}`"
            :value="store.code"
          />
        </el-select>
      </div>
      <div class="panel">
        <h3>品类</h3>
        <el-select v-model="selectedCategories" multiple placeholder="选择品类" style="width: 100%">
          <el-option
            v-for="category in categories"
            :key="category.code"
            :label="`${category.code} ${category.name}`"
            :value="category.code"
          />
        </el-select>
      </div>
    </div>

    <el-button type="primary" style="margin-top: 16px" @click="save">保存范围</el-button>
  </section>
</template>

<style scoped>
.row {
  margin-bottom: 16px;
}
.panels {
  display: flex;
  gap: 24px;
}
.panel {
  flex: 1;
  padding: 16px;
  background: #fff;
  border-radius: 8px;
}
</style>
