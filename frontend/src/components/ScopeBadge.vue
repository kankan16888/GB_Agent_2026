<script setup lang="ts">
import { computed } from 'vue'

const props = withDefaults(
  defineProps<{
    stores?: string[]
    categories?: string[]
    all?: boolean
  }>(),
  { stores: () => [], categories: () => [], all: false }
)

const text = computed(() =>
  props.all ? '全部（租户）' : `门店 ${props.stores.length} · 品类 ${props.categories.length}`
)
</script>

<template>
  <span class="scope-badge" data-testid="scope-badge">{{ text }}</span>
</template>

<style scoped>
.scope-badge {
  display: inline-block;
  padding: 2px 10px;
  border-radius: 12px;
  background: #ecf5ff;
  color: #409eff;
  font-size: 12px;
}
</style>
