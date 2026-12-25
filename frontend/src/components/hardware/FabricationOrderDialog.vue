<template>
  <el-dialog
    :model-value="modelValue"
    title="新建打板单"
    width="640px"
    :close-on-click-modal="false"
    destroy-on-close
    @update:model-value="(v) => emit('update:modelValue', v)"
  >
    <el-form label-width="110px" label-position="left">
      <el-form-item label="打板单号" required>
        <el-input v-model="form.orderNo" maxlength="40" placeholder="项目内唯一，如 F1" />
      </el-form-item>
      <el-form-item label="BOM" required>
        <el-select v-model="form.bomId" placeholder="仅可选已发布 BOM" style="width: 100%">
          <el-option v-for="b in publishedBoms" :key="b.id" :label="`${b.bomVersion}（#${b.id}）`" :value="b.id" />
        </el-select>
        <p v-if="!publishedBoms.length" class="text-help muted">当前版本暂无已发布 BOM，请先发布 BOM。</p>
      </el-form-item>
      <el-form-item label="打板时间" required>
        <el-date-picker
          v-model="fabricatedAtLocal"
          type="datetime"
          placeholder="实际打板时间（不得晚于当前）"
          style="width: 100%"
        />
      </el-form-item>
      <el-form-item label="厂家" required>
        <el-input v-model="form.supplier" maxlength="100" placeholder="如 甲厂" />
      </el-form-item>
      <el-form-item label="数量（片）" required>
        <el-input-number v-model="form.quantity" :min="1" :max="10000" :controls="false" style="width: 160px" />
      </el-form-item>
      <el-form-item label="固定附件">
        <el-select v-model="form.attachmentIds" multiple placeholder="仅可选本版本已固定附件" style="width: 100%">
          <el-option
            v-for="a in attachments"
            :key="a.mediaId"
            :label="`${attachmentKindMeta(a.kind).label} · ${a.fileName}`"
            :value="a.mediaId"
          />
        </el-select>
        <p v-if="!attachments.length" class="text-help muted">本版本暂无可选固定附件（可留空）。</p>
      </el-form-item>
    </el-form>

    <el-alert v-if="formError" type="error" :closable="false" show-icon :title="formError" />

    <template #footer>
      <el-button @click="emit('update:modelValue', false)">取消</el-button>
      <el-button type="primary" :loading="saving" @click="submit">保存草稿</el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { attachmentKindMeta } from '@/api/hardwareProduct'
import { createFabricationOrder, localInputToRfc3339 } from '@/api/bomFabrication'
import { createIdempotencyKey } from '@/utils/idempotency'
import { normalizeApiError } from '@/utils/apiError'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  projectId: { type: [Number, String], required: true },
  productId: { type: [Number, String], required: true },
  versionId: { type: [Number, String], required: true },
  boms: { type: Array, default: () => [] },
  attachments: { type: Array, default: () => [] }
})
const emit = defineEmits(['update:modelValue', 'created'])

const form = reactive({ orderNo: '', bomId: null, supplier: '', quantity: 2, attachmentIds: [] })
const fabricatedAtLocal = ref(null)
const formError = ref('')
const saving = ref(false)

const publishedBoms = computed(() => props.boms.filter((b) => b.status === 'PUBLISHED'))

watch(() => props.modelValue, (v) => {
  if (!v) return
  form.orderNo = ''
  form.bomId = null
  form.supplier = ''
  form.quantity = 2
  form.attachmentIds = []
  fabricatedAtLocal.value = null
  formError.value = ''
})

async function submit() {
  formError.value = ''
  if (!form.orderNo.trim()) formError.value = '打板单号必填'
  else if (!form.bomId) formError.value = '请选择已发布 BOM'
  else if (!fabricatedAtLocal.value) formError.value = '打板时间必填'
  else if (!form.supplier.trim()) formError.value = '厂家必填'
  if (formError.value) return
  const fabricatedAt = localInputToRfc3339(fabricatedAtLocal.value)
  if (!fabricatedAt) { formError.value = '打板时间格式非法'; return }
  if (new Date(fabricatedAt).getTime() > Date.now()) { formError.value = '打板时间不得晚于当前时间'; return }

  saving.value = true
  try {
    const created = await createFabricationOrder(
      props.projectId,
      props.productId,
      props.versionId,
      {
        orderNo: form.orderNo.trim(),
        bomId: Number(form.bomId),
        fabricatedAt,
        supplier: form.supplier.trim(),
        quantity: Number(form.quantity),
        attachmentIds: form.attachmentIds.map(Number)
      },
      createIdempotencyKey('w51-order')
    )
    ElMessage.success(`已创建打板单 ${created.orderNo}（草稿）`)
    emit('created', created)
    emit('update:modelValue', false)
  } catch (err) {
    const norm = normalizeApiError(err)
    formError.value = `${norm.msg}${norm.traceId ? ` · traceId ${norm.traceId}` : ''}`
  } finally {
    saving.value = false
  }
}
</script>
