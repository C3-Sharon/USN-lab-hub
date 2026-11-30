<template>
  <el-tag :type="meta.tagType" :effect="effect" :size="size">{{ meta.label }}</el-tag>
</template>

<script setup>
import { computed } from 'vue'
import {
  assetStatusMeta,
  availabilityMeta,
  loanStatusMeta,
  maintenanceStatusMeta
} from '@/api/assetLoanMaintenance'

const props = defineProps({
  value: { type: String, default: '' },
  kind: {
    type: String,
    default: 'asset',
    validator: (v) => ['asset', 'availability', 'loan', 'maintenance'].includes(v)
  },
  size: { type: String, default: 'default' },
  effect: { type: String, default: 'light' }
})

const meta = computed(() => {
  if (props.kind === 'availability') return availabilityMeta(props.value)
  if (props.kind === 'loan') return loanStatusMeta(props.value)
  if (props.kind === 'maintenance') return maintenanceStatusMeta(props.value)
  return assetStatusMeta(props.value)
})
</script>
