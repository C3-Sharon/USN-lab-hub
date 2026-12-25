<template>
  <el-dialog
    :model-value="modelValue"
    :title="`登记裸板批次 · ${order?.orderNo || ''}`"
    width="640px"
    :close-on-click-modal="false"
    destroy-on-close
    @update:model-value="(v) => emit('update:modelValue', v)"
  >
    <el-descriptions :column="3" size="small" border class="batch-order-desc">
      <el-descriptions-item label="订单数量">{{ order?.quantity }} 片</el-descriptions-item>
      <el-descriptions-item label="已产">{{ order?.producedQuantity }} 片</el-descriptions-item>
      <el-descriptions-item label="剩余可登记">
        <span :class="{ 'remain-zero': remaining === 0 }">{{ remaining }} 片</span>
      </el-descriptions-item>
    </el-descriptions>

    <el-alert
      v-if="!rule"
      type="warning"
      :closable="false"
      show-icon
      title="尚未配置序列号规则"
      description="请先在「序列化规则」页签配置规则，再登记批次。"
    />
    <el-alert
      v-else-if="!rule.locked"
      type="info"
      :closable="false"
      show-icon
      title="规则尚未锁定"
      description="首批登记成功后规则将自动锁定并递增版本。"
    />

    <el-form v-if="rule" label-width="110px" label-position="left" style="margin-top: 12px">
      <el-form-item label="批次号" required>
        <el-input v-model="form.batchNo" maxlength="40" placeholder="项目内唯一，如 P1" />
      </el-form-item>
      <el-form-item label="本批数量" required>
        <el-input-number v-model="form.quantity" :min="1" :max="Math.max(1, remaining)" :controls="false" style="width: 140px" />
        <span class="text-help muted" style="margin-left: 8px">不得超过剩余 {{ remaining }} 片</span>
      </el-form-item>
      <el-form-item v-if="rule.mode === 'RANGE'" label="起始号" required>
        <el-input-number v-model="form.start" :min="1" :max="maxSerialIndex(rule.digits)" :controls="false" style="width: 160px" />
      </el-form-item>
      <el-form-item v-else label="号码列表" required>
        <el-input v-model="form.numbersText" placeholder="如 8,12,15（长度须等于本批数量）" />
      </el-form-item>
    </el-form>

    <template v-if="rule">
      <div class="preview-block">
        <span class="text-help muted">序列号预览（非最终发号，服务端结果为准）：</span>
        <div class="serial-chips">
          <el-tag v-for="s in preview.serials" :key="s" size="small" effect="plain">{{ s }}</el-tag>
          <span v-if="preview.error" class="preview-error">{{ preview.error }}</span>
        </div>
      </div>
      <el-alert v-if="formError" class="batch-error" type="error" :closable="false" show-icon :title="formError" />
      <p class="text-help muted">提交携带 ruleVersion={{ rule.version }}（防止预览后规则变化）；超时重试将复用同一幂等键与原请求。</p>
    </template>

    <template #footer>
      <el-button @click="emit('update:modelValue', false)">取消</el-button>
      <el-button type="primary" :loading="saving" :disabled="!rule || remaining === 0" @click="submit">登记批次</el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import {
  remainingQuantity,
  maxSerialIndex,
  previewRangeSerials,
  previewListSerials,
  registerBatch
} from '@/api/bomFabrication'
import { createIdempotencyKey } from '@/utils/idempotency'
import { normalizeApiError } from '@/utils/apiError'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  projectId: { type: [Number, String], required: true },
  productId: { type: [Number, String], required: true },
  versionId: { type: [Number, String], required: true },
  order: { type: Object, default: null },
  rule: { type: Object, default: null }
})
const emit = defineEmits(['update:modelValue', 'registered'])

const form = reactive({ batchNo: '', quantity: 1, start: 1, numbersText: '' })
const formError = ref('')
const saving = ref(false)
// 同一批次的幂等键：超时重试复用同一键与原请求
let idemKey = ''

const remaining = computed(() => remainingQuantity(props.order))

const preview = computed(() => {
  if (!props.rule) return { serials: [], error: '' }
  if (props.rule.mode === 'RANGE') {
    return previewRangeSerials({ prefix: props.rule.prefix, digits: props.rule.digits, start: form.start, quantity: form.quantity })
  }
  const numbers = form.numbersText.split(',').map((s) => s.trim()).filter(Boolean).map(Number)
  const res = previewListSerials({ prefix: props.rule.prefix, digits: props.rule.digits, numbers })
  if (!res.error && res.serials.length !== Number(form.quantity)) {
    return { serials: res.serials, error: '号码个数须等于本批数量' }
  }
  return res
})

watch(() => props.modelValue, (v) => {
  if (!v) return
  form.batchNo = ''
  form.quantity = Math.min(1, remaining.value) || 1
  form.start = 1
  form.numbersText = ''
  formError.value = ''
  idemKey = ''
})

async function submit() {
  formError.value = ''
  if (!form.batchNo.trim()) { formError.value = '批次号必填'; return }
  if (Number(form.quantity) > remaining.value) { formError.value = `超过剩余可登记 ${remaining.value} 片`; return }
  if (preview.value.error) { formError.value = preview.value.error; return }
  if (!idemKey) idemKey = createIdempotencyKey('w51-batch')
  saving.value = true
  try {
    const payload = {
      batchNo: form.batchNo.trim(),
      quantity: Number(form.quantity),
      ruleVersion: props.rule.version
    }
    if (props.rule.mode === 'RANGE') {
      payload.start = Number(form.start)
    } else {
      payload.numbers = form.numbersText.split(',').map((s) => s.trim()).filter(Boolean).map(Number)
    }
    const batch = await registerBatch(props.projectId, props.productId, props.versionId, props.order.id, payload, idemKey, props.order.version)
    ElMessage.success(`已登记批次 ${batch.batchNo}，订单版本 +1`)
    emit('registered', batch)
    emit('update:modelValue', false)
  } catch (err) {
    const norm = normalizeApiError(err)
    formError.value = `${norm.msg}${norm.traceId ? ` · traceId ${norm.traceId}` : ''}`
    // 版本/规则过期后需刷新并人工确认，故清除幂等键以便重新发起
    if (norm.reason === 'STALE_VERSION' || norm.reason === 'SERIAL_CONFLICT') idemKey = ''
  } finally {
    saving.value = false
  }
}
</script>

<style scoped>
.batch-order-desc {
  margin-bottom: 12px;
}
.preview-block {
  margin-top: 8px;
}
.serial-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 6px;
  max-width: 100%;
  overflow-x: auto;
}
.preview-error {
  color: var(--el-color-danger);
  font-size: 12px;
}
.batch-error {
  margin-top: 8px;
}
.remain-zero {
  color: var(--el-color-danger);
  font-weight: 600;
}
</style>
