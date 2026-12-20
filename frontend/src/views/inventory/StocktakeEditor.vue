<template>
  <div class="stocktake-editor-page">
    <header class="page-header">
      <div>
        <h1 class="page-title">新建盘点</h1>
        <p class="text-help muted">
          录入批次 → 建单锁定账面快照（DRAFT，version 0）→ 实盘数量一次提交（PENDING_REVIEW）。
          差值由服务端计算，前端不发送也不决定最终差值。
        </p>
      </div>
    </header>

    <MockStateBanner />

    <RegionState
      v-if="!canCreate"
      state="permission"
      variant="section"
      description="当前账号无权建单"
      sub-title="仅库存管理员可创建盘点；管理员身份不替代建单"
    />

    <template v-else>
      <!-- 第一步：录入批次并建单 -->
      <section v-if="!order" class="data-panel create-panel">
        <h2 class="section-title">选择批次</h2>
        <p class="text-help muted">按批次 ID 加入盘点范围；同一批次不可重复，至少一行。</p>

        <div class="batch-input-row">
          <el-input
            v-model="batchIdInput"
            placeholder="批次 ID（正整数）"
            style="width: 220px"
            @keyup.enter="addBatch"
          />
          <el-button :icon="Plus" @click="addBatch">加入批次</el-button>
        </div>
        <el-alert v-if="batchError" :title="batchError" type="warning" :closable="false" show-icon />

        <el-table :data="batchRows" row-key="batchId" stripe style="margin-top: 16px">
          <el-table-column prop="batchId" label="批次 ID" width="120" />
          <el-table-column prop="componentName" label="元器件" min-width="200" />
          <el-table-column prop="unit" label="单位" width="80" />
          <el-table-column label="操作" width="100">
            <template #default="{ row }">
              <el-button link type="danger" @click="removeBatch(row.batchId)">移除</el-button>
            </template>
          </el-table-column>
        </el-table>

        <div class="create-actions">
          <el-button @click="goBack">返回</el-button>
          <el-button type="primary" :loading="creating" :disabled="!batchRows.length" @click="handleCreate">
            建单并锁定账面
          </el-button>
        </div>
      </section>

      <!-- 第二步：实盘录入并提交 -->
      <section v-else class="data-panel entry-panel">
        <header class="entry-header">
          <div>
            <h2 class="section-title">实盘录入</h2>
            <p class="text-help muted">
              单号 #{{ order.id }} · 当前版本 {{ order.version }} · 批次集合须与建单一致后提交
            </p>
          </div>
          <el-tag :type="stocktakeStatusMeta(order.status).tagType">
            {{ stocktakeStatusMeta(order.status).label }}
          </el-tag>
        </header>

        <el-alert
          v-if="conflictMsg"
          class="entry-alert"
          type="warning"
          :closable="false"
          show-icon
          :title="conflictMsg"
        >
          <template #default>
            已自动刷新单据。请人工核对最新账面后，决定是否用 <b>原幂等键</b> 重新提交。
            <el-button link type="primary" @click="retryWithSameKey">用原键重试提交</el-button>
          </template>
        </el-alert>

        <el-table :data="entryRows" row-key="batchId" stripe>
          <el-table-column prop="batchId" label="批次 ID" width="100" />
          <el-table-column prop="componentName" label="元器件" min-width="180" />
          <el-table-column label="账面快照" width="130">
            <template #default="{ row }">{{ formatQuantity(row.bookQuantity) }} {{ row.unit }}</template>
          </el-table-column>
          <el-table-column label="预占" width="100">
            <template #default="{ row }">{{ formatQuantity(row.reservedQuantity) }}</template>
          </el-table-column>
          <el-table-column label="实盘数量 *" width="180">
            <template #default="{ row }">
              <el-input-number
                v-model="row.actualQuantity"
                :min="0"
                :precision="3"
                :controls="false"
                placeholder="非负，最多 3 位小数"
                style="width: 160px"
              />
            </template>
          </el-table-column>
          <el-table-column label="差异原因（非零差必填）" min-width="220">
            <template #default="{ row }">
              <el-input
                v-model="row.reason"
                :placeholder="diffOf(row) === 0 ? '零差可留空' : '非零差异必填'"
                clearable
              />
            </template>
          </el-table-column>
        </el-table>

        <el-alert v-if="entryError" :title="entryError" type="error" :closable="false" show-icon
          :description="entryTraceId ? `traceId ${entryTraceId}` : ''" />

        <div class="entry-actions">
          <el-button @click="goBack">取消</el-button>
          <el-button type="primary" :loading="submitting" @click="handleSubmit">
            提交盘点（防重：提交中不可重复点击）
          </el-button>
        </div>
      </section>
    </template>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Plus } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import MockStateBanner from '@/components/MockStateBanner.vue'
import RegionState from '@/components/RegionState.vue'
import {
  stocktakeStatusMeta,
  formatQuantity,
  createStocktake,
  submitStocktake,
  getStocktake,
  canCreateStocktake
} from '@/api/inventoryStocktake'
import {
  normalizeApiError,
  isStocktakeInsufficientStock,
  isStocktakeBookChanged,
  isStocktakeVersionConflict,
  isStocktakeConcurrentConflict,
  isStocktakeTransactionFailed,
  isStocktakeIdempotencyReused
} from '@/utils/apiError'

const router = useRouter()
const route = useRoute()

const canCreate = computed(() => canCreateStocktake())

// 第一步状态
const batchIdInput = ref('')
const batchRows = ref([])
const batchError = ref('')
const creating = ref(false)

// 第二步状态
const order = ref(null)
const entryRows = ref([])
const submitting = ref(false)
const entryError = ref('')
const entryTraceId = ref('')
const conflictMsg = ref('')
// 提交幂等键：超时/失败重试必须复用同一键同一请求（D11 §一致性与恢复）
let submitIdemKey = ''

function addBatch() {
  batchError.value = ''
  const bid = Number(batchIdInput.value)
  if (!Number.isInteger(bid) || bid <= 0) {
    batchError.value = '批次 ID 必须为正整数'
    return
  }
  if (batchRows.value.some((r) => Number(r.batchId) === bid)) {
    batchError.value = '同一批次不可重复加入'
    return
  }
  batchRows.value.push({
    batchId: bid,
    componentName: `批次 #${bid}`,
    unit: '个',
    reservedQuantity: 0
  })
  batchIdInput.value = ''
}

function removeBatch(batchId) {
  batchRows.value = batchRows.value.filter((r) => Number(r.batchId) !== Number(batchId))
}

async function handleCreate() {
  creating.value = true
  entryError.value = ''
  try {
    const created = await createStocktake({ batchIds: batchRows.value.map((r) => Number(r.batchId)) })
    order.value = created
    // 初始化实盘录入行（草稿：actualQuantity 为 null）
    entryRows.value = (created.lines || []).map((l) => ({
      batchId: l.batchId,
      componentName: l.componentName,
      unit: l.unit,
      bookQuantity: l.bookQuantity,
      reservedQuantity: l.reservedQuantity ?? 0,
      actualQuantity: null,
      reason: l.reason || ''
    }))
    ElMessage.success(`已建单 #${created.id}，版本 ${created.version}，账面快照已锁定`)
  } catch (err) {
    const norm = normalizeApiError(err)
    entryError.value = norm.msg
    entryTraceId.value = norm.traceId
  } finally {
    creating.value = false
  }
}

function diffOf(row) {
  if (row.actualQuantity === null || row.actualQuantity === undefined) return null
  return Number(row.actualQuantity) - Number(row.bookQuantity || 0)
}

// 提交前前端预检：非负、四位小数拒绝、非零差必填（服务端为最终判定）
function validateEntry() {
  for (const row of entryRows.value) {
    if (row.actualQuantity === null || row.actualQuantity === undefined || row.actualQuantity === '') {
      return `批次 ${row.batchId} 实盘数量缺失`
    }
    const num = Number(row.actualQuantity)
    if (Number.isNaN(num) || num < 0) return `批次 ${row.batchId} 实盘数量非法（须非负）`
    const decimals = String(row.actualQuantity).includes('.') ? String(row.actualQuantity).split('.')[1].length : 0
    if (decimals > 3) return `批次 ${row.batchId} 实盘数量超过 3 位小数`
    if (diffOf(row) !== 0 && !(row.reason && String(row.reason).trim())) {
      return `批次 ${row.batchId} 差异 ${diffOf(row)}，必须填写原因`
    }
  }
  return ''
}

async function refreshOrder() {
  if (!order.value) return
  const fresh = await getStocktake(order.value.id)
  order.value = fresh
  entryRows.value = (fresh.lines || []).map((l) => ({
    batchId: l.batchId,
    componentName: l.componentName,
    unit: l.unit,
    bookQuantity: l.bookQuantity,
    reservedQuantity: l.reservedQuantity ?? 0,
    actualQuantity: l.actualQuantity,
    reason: l.reason || ''
  }))
}

async function doSubmit(reuseKey) {
  const invalid = validateEntry()
  if (invalid) {
    entryError.value = invalid
    return
  }
  submitting.value = true
  entryError.value = ''
  entryTraceId.value = ''
  conflictMsg.value = ''
  // 首次提交生成幂等键；超时/冲突重试复用同一键同一请求体
  if (!reuseKey) submitIdemKey = submitIdemKey || `stocktake-${order.value.id}-submit`
  try {
    const lines = entryRows.value.map((r) => ({
      batchId: r.batchId,
      actualQuantity: Number(r.actualQuantity),
      reason: r.reason
    }))
    const updated = await submitStocktake(order.value.id, lines, order.value.version, submitIdemKey)
    order.value = updated
    ElMessage.success(`已提交复核，版本 ${updated.version}`)
    router.push({ path: `/inventory/stocktakes/${updated.id}` })
  } catch (err) {
    const norm = normalizeApiError(err)
    // 刷新类冲突：先刷新单据，再由人工确认是否用原键重试
    if (
      isStocktakeVersionConflict(err) ||
      isStocktakeBookChanged(err) ||
      isStocktakeConcurrentConflict(err) ||
      isStocktakeTransactionFailed(err)
    ) {
      conflictMsg.value = norm.msg
      try {
        await refreshOrder()
      } catch { /* 保留当前单据 */ }
    } else if (isStocktakeIdempotencyReused(err)) {
      // 同键异请求：说明请求体已变化，必须换键
      entryError.value = '幂等键已复用且请求体不同，请确认未改内容后换键重试'
      submitIdemKey = ''
    } else {
      entryError.value = norm.msg
      entryTraceId.value = norm.traceId
      if (isStocktakeInsufficientStock(err)) {
        entryError.value = `${norm.msg}（实盘不得低于批次预占）`
      }
    }
  } finally {
    submitting.value = false
  }
}

function handleSubmit() {
  doSubmit(false)
}

async function retryWithSameKey() {
  await doSubmit(true)
}

function goBack() {
  router.push({ path: '/inventory/stocktakes' })
}

// 支持从详情页「前往实盘录入」进入已有 DRAFT 继续录入
onMounted(async () => {
  const editId = route.params.id
  if (!editId) return
  try {
    const existing = await getStocktake(editId)
    if (existing.status !== 'DRAFT') {
      ElMessage.warning('该单不是草稿，已跳回详情')
      router.replace({ path: `/inventory/stocktakes/${editId}` })
      return
    }
    order.value = existing
    entryRows.value = (existing.lines || []).map((l) => ({
      batchId: l.batchId,
      componentName: l.componentName,
      unit: l.unit,
      bookQuantity: l.bookQuantity,
      reservedQuantity: l.reservedQuantity ?? 0,
      actualQuantity: l.actualQuantity,
      reason: l.reason || ''
    }))
  } catch (err) {
    const norm = normalizeApiError(err)
    entryError.value = norm.msg
    entryTraceId.value = norm.traceId
  }
})
</script>

<style scoped>
.stocktake-editor-page {
  display: flex;
  flex-direction: column;
  gap: var(--usn-space-4);
}
.page-header {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: var(--usn-space-3);
  flex-wrap: wrap;
}
.create-panel,
.entry-panel {
  padding: var(--usn-space-4);
  display: flex;
  flex-direction: column;
  gap: var(--usn-space-3);
}
.batch-input-row {
  display: flex;
  gap: var(--usn-space-2);
  align-items: center;
}
.create-actions,
.entry-actions {
  margin-top: var(--usn-space-3);
  display: flex;
  justify-content: flex-end;
  gap: var(--usn-space-2);
}
.entry-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.entry-alert {
  margin-bottom: var(--usn-space-2);
}
.entry-panel .entry-alert + .el-table {
  margin-top: 0;
}
</style>
