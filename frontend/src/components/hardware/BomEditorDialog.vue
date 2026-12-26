<template>
  <el-dialog
    :model-value="modelValue"
    title="新建 BOM 快照"
    width="820px"
    :close-on-click-modal="false"
    destroy-on-close
    @update:model-value="(v) => emit('update:modelValue', v)"
  >
    <el-form label-width="96px" label-position="left">
      <el-form-item label="BOM 版本号" required>
        <el-input v-model="form.bomVersion" maxlength="40" placeholder="版本内唯一编号，如 B1" style="max-width: 260px" />
      </el-form-item>
    </el-form>

    <div class="bom-lines-head">
      <span class="section-title">物料行（1–500）</span>
      <el-button size="small" :icon="Plus" @click="addLine">添加物料</el-button>
    </div>

    <div class="bom-lines-scroll">
      <el-table :data="form.lines" size="small" empty-text="尚未添加物料" row-key="__key">
        <el-table-column label="元器件" min-width="220">
          <template #default="{ row }">
            <el-select
              v-model="row.componentId"
              filterable
              remote
              :remote-method="searchComponents"
              :loading="componentLoading"
              placeholder="搜索目录物料"
              style="width: 100%"
              @change="onComponentChange(row)"
            >
              <el-option
                v-for="c in componentOptions"
                :key="c.id"
                :label="`${c.name} · ${c.mpn || c.catalogCode}`"
                :value="c.id"
              />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="每板用量" width="130">
          <template #default="{ row }">
            <el-input-number v-model="row.quantity" :min="0.001" :precision="3" :controls="false" style="width: 110px" />
          </template>
        </el-table-column>
        <el-table-column label="单位" width="90">
          <template #default="{ row }">
            <el-tag size="small" effect="plain">{{ row.unit || '—' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="位号（逗号分隔）" min-width="150">
          <template #default="{ row }">
            <el-input v-model="row.designators" maxlength="255" placeholder="R1,R2" />
          </template>
        </el-table-column>
        <el-table-column label="备注" min-width="140">
          <template #default="{ row }">
            <el-input v-model="row.note" maxlength="500" placeholder="可选" />
          </template>
        </el-table-column>
        <el-table-column label="操作" width="70" fixed="right">
          <template #default="{ $index }">
            <el-button link type="danger" size="small" @click="removeLine($index)">移除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <el-alert
      v-if="formError"
      class="bom-error"
      type="error"
      :closable="false"
      show-icon
      :title="formError"
    />
    <p class="text-help muted">单位取自目录 baseUnit，随物料自动带出；发布后整份快照只读，修正须另建不同 bomVersion。</p>

    <template #footer>
      <el-button @click="emit('update:modelValue', false)">取消</el-button>
      <el-button type="primary" :loading="saving" @click="submit">保存草稿</el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { reactive, ref, watch } from 'vue'
import { Plus } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { listComponents } from '@/api/components'
import { createBom } from '@/api/bomFabrication'
import { createIdempotencyKey } from '@/utils/idempotency'
import { normalizeApiError } from '@/utils/apiError'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  projectId: { type: [Number, String], required: true },
  productId: { type: [Number, String], required: true },
  versionId: { type: [Number, String], required: true }
})
const emit = defineEmits(['update:modelValue', 'created'])

const form = reactive({ bomVersion: '', lines: [] })
const formError = ref('')
const saving = ref(false)
const componentOptions = ref([])
const componentLoading = ref(false)

let lineKey = 0

function reset() {
  form.bomVersion = ''
  form.lines = []
  formError.value = ''
  lineKey = 0
}

watch(() => props.modelValue, (v) => { if (v) reset() })

async function searchComponents(keyword) {
  componentLoading.value = true
  try {
    const data = await listComponents({ page: 1, pageSize: 30, keyword: keyword || undefined })
    componentOptions.value = data.list || []
  } catch {
    componentOptions.value = []
  } finally {
    componentLoading.value = false
  }
}

function addLine() {
  lineKey += 1
  form.lines.push({ __key: `l${lineKey}`, componentId: null, quantity: 1, unit: '', designators: '', note: '' })
  if (!componentOptions.value.length) searchComponents('')
}

function removeLine(index) {
  form.lines.splice(index, 1)
}

function onComponentChange(row) {
  const c = componentOptions.value.find((x) => x.id === row.componentId)
  row.unit = c?.baseUnit || ''
}

function validate() {
  if (!form.bomVersion.trim()) return 'BOM 版本号必填'
  if (form.lines.length < 1) return '至少添加一行物料'
  if (form.lines.length > 500) return '物料行不得超过 500'
  const comps = new Set()
  const desigs = new Set()
  for (const [i, line] of form.lines.entries()) {
    if (!line.componentId) return `第 ${i + 1} 行未选择元器件`
    if (comps.has(line.componentId)) return `同一元器件只能一行：第 ${i + 1} 行重复`
    comps.add(line.componentId)
    if (!(Number(line.quantity) > 0)) return `第 ${i + 1} 行用量须大于 0`
    if (!line.unit) return `第 ${i + 1} 行单位缺失（未带出目录 baseUnit）`
    if (line.designators) {
      for (const raw of String(line.designators).split(',')) {
        const d = raw.trim().toLowerCase()
        if (!d) continue
        if (desigs.has(d)) return `位号重复：${raw.trim()}`
        desigs.add(d)
      }
    }
  }
  return ''
}

async function submit() {
  formError.value = validate()
  if (formError.value) return
  saving.value = true
  try {
    const created = await createBom(
      props.projectId,
      props.productId,
      props.versionId,
      {
        bomVersion: form.bomVersion.trim(),
        lines: form.lines.map((l) => ({
          componentId: Number(l.componentId),
          quantity: Number(l.quantity),
          unit: l.unit,
          designators: l.designators?.trim() || null,
          note: l.note?.trim() || null
        }))
      },
      createIdempotencyKey('w51-bom')
    )
    ElMessage.success(`已创建 BOM ${created.bomVersion}（草稿）`)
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

<style scoped>
.bom-lines-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 8px;
}
.bom-lines-scroll {
  max-width: 100%;
  overflow-x: auto;
}
.bom-error {
  margin-top: 8px;
}
</style>
