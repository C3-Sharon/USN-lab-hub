<template>
  <div class="serial-rule-editor">
    <!-- 已锁定：始终只读 -->
    <template v-if="rule && rule.locked">
      <el-alert
        type="success"
        :closable="false"
        show-icon
        title="规则已锁定（首批登记后不可修改）"
        description="后续实例只能继承该编号前缀与位数；如需变更请评估新版本规划。"
      />
      <el-descriptions :column="2" border size="small" class="rule-desc">
        <el-descriptions-item label="前缀">{{ rule.prefix }}</el-descriptions-item>
        <el-descriptions-item label="位数">{{ rule.digits }}</el-descriptions-item>
        <el-descriptions-item label="模式">{{ serialRuleModeMeta(rule.mode).label }}</el-descriptions-item>
        <el-descriptions-item label="规则版本">{{ rule.version }}</el-descriptions-item>
      </el-descriptions>
      <el-divider content-position="left">示例</el-divider>
      <div class="serial-chips">
        <el-tag v-for="s in lockedSamples" :key="s" size="small" effect="plain">{{ s }}</el-tag>
      </div>
    </template>

    <!-- 有规则但无编辑权限：只读详情 -->
    <template v-else-if="rule">
      <el-alert
        v-if="!editable"
        class="rule-guide"
        type="info"
        :closable="false"
        show-icon
        title="只读：无规则编辑权限"
        description="规则配置需项目 OWNER 或系统管理员，且版本可写。"
      />
      <el-descriptions :column="2" border size="small" class="rule-desc">
        <el-descriptions-item label="前缀">{{ rule.prefix }}</el-descriptions-item>
        <el-descriptions-item label="位数">{{ rule.digits }}</el-descriptions-item>
        <el-descriptions-item label="模式">{{ serialRuleModeMeta(rule.mode).label }}</el-descriptions-item>
        <el-descriptions-item label="规则版本">{{ rule.version }}</el-descriptions-item>
      </el-descriptions>
      <template v-if="editable">
        <el-divider content-position="left">修改规则</el-divider>
        <el-form label-width="96px" label-position="left">
          <el-form-item label="前缀" required>
            <el-input v-model="form.prefix" maxlength="16" placeholder="如 USN-" style="max-width: 220px" />
          </el-form-item>
          <el-form-item label="位数" required>
            <el-input-number v-model="form.digits" :min="1" :max="9" :controls="true" style="width: 140px" />
            <span class="text-help muted" style="margin-left: 8px">序号范围 1–{{ maxSerialIndex(form.digits) }}，左补零</span>
          </el-form-item>
          <el-form-item label="模式" required>
            <el-radio-group v-model="form.mode">
              <el-radio-button v-for="(meta, mode) in SERIAL_RULE_MODE_META" :key="mode" :value="mode">
                {{ meta.label }}
              </el-radio-button>
            </el-radio-group>
          </el-form-item>
        </el-form>
        <div class="rule-actions">
          <el-button type="primary" :loading="saving" @click="save">保存规则</el-button>
        </div>
      </template>
    </template>

    <!-- 未配置 -->
    <template v-else>
      <el-alert
        class="rule-guide"
        type="info"
        :closable="false"
        show-icon
        title="尚未配置序列号规则"
        :description="editable
          ? '登记裸板批次前必须先配置前缀、位数与模式；首批登记后规则自动锁定。'
          : '当前无可编辑权限或版本不可写，无法配置规则；请联系项目 OWNER。'"
      />
      <el-form v-if="editable" label-width="96px" label-position="left">
        <el-form-item label="前缀" required>
          <el-input v-model="form.prefix" maxlength="16" placeholder="如 USN-" style="max-width: 220px" />
        </el-form-item>
        <el-form-item label="位数" required>
          <el-input-number v-model="form.digits" :min="1" :max="9" :controls="true" style="width: 140px" />
          <span class="text-help muted" style="margin-left: 8px">序号范围 1–{{ maxSerialIndex(form.digits) }}，左补零</span>
        </el-form-item>
        <el-form-item label="模式" required>
          <el-radio-group v-model="form.mode">
            <el-radio-button v-for="(meta, mode) in SERIAL_RULE_MODE_META" :key="mode" :value="mode">
              {{ meta.label }}
            </el-radio-button>
          </el-radio-group>
        </el-form-item>

        <el-form-item :label="form.mode === 'RANGE' ? '预览起始号' : '预览号码'" required>
          <template v-if="form.mode === 'RANGE'">
            <el-input-number v-model="previewStart" :min="1" :max="maxSerialIndex(form.digits)" :controls="false" style="width: 140px" />
            <el-input-number v-model="previewQty" :min="1" :max="20" :controls="false" style="width: 120px; margin-left: 8px" />
          </template>
          <template v-else>
            <el-input v-model="previewNumbersText" placeholder="如 8,12,15" style="max-width: 280px" />
          </template>
        </el-form-item>
      </el-form>

      <div v-if="editable" class="preview-block">
        <span class="text-help muted">预览（非最终发号，服务端结果为准）：</span>
        <div class="serial-chips">
          <el-tag v-for="s in preview.serials" :key="s" size="small" effect="plain">{{ s }}</el-tag>
          <span v-if="preview.error" class="preview-error">{{ preview.error }}</span>
          <span v-else-if="!preview.serials.length" class="text-help muted">暂无预览</span>
        </div>
      </div>

      <div v-if="editable" class="rule-actions">
        <el-button type="primary" :loading="saving" @click="save">保存规则</el-button>
      </div>
    </template>
  </div>
</template>

<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import {
  SERIAL_RULE_MODE_META,
  serialRuleModeMeta,
  maxSerialIndex,
  previewRangeSerials,
  previewListSerials,
  validatePrefix,
  validateDigits,
  saveSerialRule,
  canEditSerialRule
} from '@/api/bomFabrication'
import { createIdempotencyKey } from '@/utils/idempotency'
import { normalizeApiError } from '@/utils/apiError'

const props = defineProps({
  projectId: { type: [Number, String], required: true },
  productId: { type: [Number, String], required: true },
  versionId: { type: [Number, String], required: true },
  rule: { type: Object, default: null },
  // 是否允许编辑：仅可决策（含版本可写）时由父组件传 true；默认 false
  canEdit: { type: Boolean, default: false }
})
const emit = defineEmits(['saved'])

const form = reactive({ prefix: 'USN-', digits: 4, mode: 'RANGE' })
const previewStart = ref(1)
const previewQty = ref(3)
const previewNumbersText = ref('1,2,3')
const saving = ref(false)

watch(
  () => props.rule,
  (r) => {
    if (r) {
      form.prefix = r.prefix
      form.digits = r.digits
      form.mode = r.mode
    }
  },
  { immediate: true }
)

// 仅可决策 + 规则未锁定时允许编辑与保存
const editable = computed(() => canEditSerialRule(props.rule, { canDecide: props.canEdit }))

const preview = computed(() => {
  if (form.mode === 'RANGE') {
    return previewRangeSerials({ prefix: form.prefix, digits: form.digits, start: previewStart.value, quantity: previewQty.value })
  }
  const numbers = previewNumbersText.value.split(',').map((s) => s.trim()).filter(Boolean).map(Number)
  return previewListSerials({ prefix: form.prefix, digits: form.digits, numbers })
})

const lockedSamples = computed(() => {
  if (!props.rule) return []
  const { prefix, digits } = props.rule
  return [1, 2, 3].map((n) => `${prefix}${String(n).padStart(Number(digits), '0')}`)
})

async function save() {
  if (!editable.value) {
    ElMessage.warning('无规则编辑权限（需项目 OWNER/系统管理员且版本可写、规则未锁定）')
    return
  }
  const pErr = validatePrefix(form.prefix)
  if (pErr) return ElMessage.warning(pErr)
  const dErr = validateDigits(form.digits)
  if (dErr) return ElMessage.warning(dErr)
  saving.value = true
  try {
    const payload = { prefix: form.prefix.trim(), digits: Number(form.digits), mode: form.mode }
    const opts = props.rule
      ? { ifMatch: props.rule.version }
      : { ifNoneMatch: '*' }
    const saved = await saveSerialRule(props.projectId, props.productId, props.versionId, payload, createIdempotencyKey('w51-rule'), opts)
    ElMessage.success('序列号规则已保存')
    emit('saved', saved)
  } catch (err) {
    const norm = normalizeApiError(err)
    ElMessage.error(`${norm.msg}${norm.traceId ? ` · traceId ${norm.traceId}` : ''}`)
  } finally {
    saving.value = false
  }
}
</script>

<style scoped>
.rule-desc {
  margin-top: 12px;
}
.serial-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 8px;
  max-width: 100%;
  overflow-x: auto;
}
.preview-block {
  margin-top: 8px;
}
.preview-error {
  color: var(--el-color-danger);
  font-size: 12px;
}
.rule-actions {
  margin-top: 16px;
}
.rule-guide {
  margin-bottom: 12px;
}
</style>
