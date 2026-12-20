<template>
  <div class="stocktake-detail-page">
    <header class="page-header">
      <div>
        <h1 class="page-title">盘点单 #{{ order?.id ?? '…' }}</h1>
        <p class="text-help muted">
          双签留痕、版本屏障与终态只读；通过/驳回均需独立复核人（禁止自审代签）。
        </p>
      </div>
      <div class="page-header__actions">
        <el-button :icon="ArrowLeft" @click="goBack">返回列表</el-button>
      </div>
    </header>

    <MockStateBanner />

    <RegionState
      v-if="!canAccess"
      state="permission"
      variant="section"
      description="当前账号无权访问该盘点"
      sub-title="盘点仅对库存管理员与系统管理员开放；普通成员沿用既有库存汇总与本人领用视图"
    />

    <RegionState
      v-else-if="loading"
      state="loading"
      variant="section"
      description="正在加载盘点单详情"
    />

    <RegionState
      v-else-if="notFound"
      state="error"
      variant="section"
      description="盘点单不存在或不可见"
      :error-message="notFoundTraceId ? `traceId ${notFoundTraceId}` : ''"
      @retry="load"
    />

    <RegionState
      v-else-if="loadError"
      state="error"
      variant="section"
      description="盘点单详情加载失败"
      :error-message="`${loadError}${loadTraceId ? ` · traceId ${loadTraceId}` : ''}`"
      @retry="load"
    />

    <template v-else-if="order">
      <!-- 概要卡片 -->
      <section class="data-panel summary-card">
        <div class="summary-row">
          <div class="summary-item">
            <span class="summary-label">状态</span>
            <el-tag :type="stocktakeStatusMeta(order.status).tagType">{{ statusMeta.label }}</el-tag>
            <p class="text-help muted summary-desc">{{ statusMeta.desc }}</p>
          </div>
          <div class="summary-item">
            <span class="summary-label">版本屏障</span>
            <span class="summary-value">version {{ order.version }}</span>
          </div>
          <div class="summary-item">
            <span class="summary-label">盘点人（counter）</span>
            <span class="summary-value">#{{ order.counterId }}</span>
          </div>
          <div class="summary-item">
            <span class="summary-label">复核人（reviewer）</span>
            <span class="summary-value">
              <span v-if="order.reviewerId">#{{ order.reviewerId }}</span>
              <span v-else class="muted">复核前为空</span>
            </span>
          </div>
        </div>
        <el-alert
          v-if="isSelfReviewer"
          class="self-review-alert"
          type="warning"
          :closable="false"
          show-icon
          title="您是本单盘点人，禁止自审代签"
          description="请联系另一名库存管理员或系统管理员独立复核；管理员身份不解除该限制。"
        />
      </section>

      <!-- 差异提示（刷新后人工确认） -->
      <el-alert
        v-if="conflictMsg"
        class="conflict-alert"
        type="warning"
        :closable="false"
        show-icon
        :title="conflictMsg"
      >
        <template #default>
          已为您刷新到最新版本（version {{ order.version }}）。请人工核对差异后，决定是否继续。
        </template>
      </el-alert>

      <!-- 行明细 -->
      <section class="data-panel">
        <h2 class="section-title">批次明细</h2>
        <p class="text-help muted">
          账面快照为建单时锁定；实际数量与差值由服务端计算，前端不参与最终差值或入账结果。
        </p>
        <el-table :data="order.lines || []" row-key="batchId" stripe>
          <el-table-column prop="batchId" label="批次 ID" width="100" />
          <el-table-column prop="componentName" label="元器件" min-width="180" />
          <el-table-column label="账面数量" width="130">
            <template #default="{ row }">{{ formatQuantity(row.bookQuantity) }} {{ row.unit }}</template>
          </el-table-column>
          <el-table-column label="实盘数量" width="130">
            <template #default="{ row }">
              <span v-if="row.actualQuantity !== null && row.actualQuantity !== undefined">
                {{ formatQuantity(row.actualQuantity) }}
              </span>
              <span v-else class="muted">待录入</span>
            </template>
          </el-table-column>
          <el-table-column label="差值（服务端）" width="130">
            <template #default="{ row }">
              <span v-if="row.deltaQuantity !== null && row.deltaQuantity !== undefined">
                <span :class="deltaClass(row.deltaQuantity)">{{ formatQuantity(row.deltaQuantity) }}</span>
              </span>
              <span v-else class="muted">—</span>
            </template>
          </el-table-column>
          <el-table-column label="差异原因" min-width="180" show-overflow-tooltip>
            <template #default="{ row }">
              <span v-if="row.reason">{{ row.reason }}</span>
              <span v-else class="muted">—</span>
            </template>
          </el-table-column>
        </el-table>
      </section>

      <!-- 复核意见与操作 -->
      <section v-if="order.reviewNote" class="data-panel review-note">
        <h2 class="section-title">复核意见</h2>
        <p>{{ order.reviewNote }}</p>
      </section>

      <!-- 动作区：按状态与权限收敛 -->
      <section v-if="!isTerminal" class="data-panel actions-panel">
        <h2 class="section-title">操作</h2>

        <!-- DRAFT：提示本人录入页，他人只读 -->
        <div v-if="order.status === 'DRAFT'" class="action-hint">
          <el-alert
            :closable="false"
            show-icon
            :type="canSubmit ? 'info' : 'warning'"
            :title="canSubmit ? '草稿可由本人录入实盘并提交' : '草稿等待盘点人本人录入提交'"
            :description="canSubmit ? '' : '您不是该单盘点人，无法代为提交（服务端将拒绝他人提交）。'"
          />
          <el-button v-if="canSubmit" type="primary" :icon="EditPen" @click="goEntry">前往实盘录入</el-button>
        </div>

        <!-- PENDING_REVIEW：独立复核 -->
        <div v-else-if="order.status === 'PENDING_REVIEW'" class="review-actions">
          <template v-if="isSelfReviewer">
            <el-alert type="warning" :closable="false" show-icon title="禁止自审"
              description="您是盘点人，不能复核自己的单据。" />
          </template>
          <template v-else-if="canReview">
            <el-input
              v-model="reviewNote"
              type="textarea"
              :rows="3"
              placeholder="复核意见（驳回必填；通过可留空）"
              maxlength="500"
              show-word-limit
            />
            <div class="review-buttons">
              <el-button type="success" :loading="approving" @click="handleApprove">通过（POSTED 入账）</el-button>
              <el-button type="danger" :loading="rejecting" @click="handleReject">驳回（重建）</el-button>
            </div>
          </template>
          <template v-else>
            <el-alert type="info" :closable="false" show-icon title="等待独立复核"
              description="需另一名库存管理员或系统管理员复核。" />
          </template>
        </div>
      </section>

      <!-- 终态：只读 + 驳回重建入口 -->
      <section v-else class="data-panel terminal-panel">
        <el-alert
          :closable="false"
          show-icon
          :type="order.status === 'POSTED' ? 'success' : 'error'"
          :title="order.status === 'POSTED' ? '已入账（终态只读）' : '已驳回（终态只读，未做任何调整）'"
          :description="order.status === 'POSTED' ? '非零差已写 STOCKTAKE_ADJUSTMENT 流水，预占不动。' : '请按最新账面重建同范围盘点。'"
        />
        <div v-if="canRebuild" class="rebuild-actions">
          <el-button type="primary" :icon="RefreshRight" @click="goRebuild">按最新账面重建盘点</el-button>
        </div>
      </section>
    </template>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowLeft, EditPen, RefreshRight } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import MockStateBanner from '@/components/MockStateBanner.vue'
import RegionState from '@/components/RegionState.vue'
import {
  stocktakeStatusMeta,
  formatQuantity,
  getStocktake,
  approveStocktake,
  rejectStocktake,
  isTerminalStocktake,
  canAccessStocktake,
  isStocktakeCounter,
  canSubmitStocktake,
  canReviewStocktake,
  canRebuildStocktake,
  stocktakeActions
} from '@/api/inventoryStocktake'
import {
  normalizeApiError,
  isStocktakeNotFound,
  isStocktakeSelfReview,
  isStocktakeInsufficientStock,
  isStocktakeBookChanged,
  isStocktakeVersionConflict,
  isStocktakeConcurrentConflict,
  isStocktakeTransactionFailed,
  isStocktakeIdempotencyReused
} from '@/utils/apiError'

const route = useRoute()
const router = useRouter()

const loading = ref(false)
const loadError = ref('')
const loadTraceId = ref('')
const notFound = ref(false)
const notFoundTraceId = ref('')
const order = ref(null)
const reviewNote = ref('')
const approving = ref(false)
const rejecting = ref(false)
const conflictMsg = ref('')

// 复核幂等键：超时/冲突重试复用同一键同一请求
let approveIdemKey = ''
let rejectIdemKey = ''

const canAccess = computed(() => canAccessStocktake())
const statusMeta = computed(() => stocktakeStatusMeta(order.value?.status))
const isTerminal = computed(() => isTerminalStocktake(order.value?.status))
const isSelfReviewer = computed(() => isStocktakeCounter(order.value))
const canSubmit = computed(() => canSubmitStocktake(order.value))
const canReview = computed(() => canReviewStocktake(order.value))
const canRebuild = computed(() => canRebuildStocktake(order.value))

function deltaClass(d) {
  const n = Number(d)
  if (n > 0) return 'delta delta--plus'
  if (n < 0) return 'delta delta--minus'
  return 'delta'
}

async function load() {
  if (!canAccess.value) return
  loading.value = true
  loadError.value = ''
  loadTraceId.value = ''
  notFound.value = false
  notFoundTraceId.value = ''
  try {
    order.value = await getStocktake(route.params.id)
  } catch (err) {
    const norm = normalizeApiError(err)
    if (isStocktakeNotFound(err)) {
      notFound.value = true
      notFoundTraceId.value = norm.traceId
    } else {
      loadError.value = norm.msg
      loadTraceId.value = norm.traceId
    }
  } finally {
    loading.value = false
  }
}

async function refreshAfterConflict() {
  try {
    const fresh = await getStocktake(route.params.id)
    order.value = fresh
  } catch { /* 保留 */ }
}

async function handleApprove() {
  if (!order.value) return
  approving.value = true
  conflictMsg.value = ''
  approveIdemKey = approveIdemKey || `stocktake-${order.value.id}-approve`
  try {
    const updated = await approveStocktake(order.value.id, reviewNote.value, order.value.version, approveIdemKey)
    order.value = updated
    ElMessage.success(`已通过并入账，版本 ${updated.version}`)
  } catch (err) {
    const norm = normalizeApiError(err)
    if (isStocktakeSelfReview(err)) {
      ElMessage.error('禁止自审代签')
    } else if (isStocktakeVersionConflict(err) || isStocktakeBookChanged(err) || isStocktakeConcurrentConflict(err)) {
      conflictMsg.value = norm.msg
      await refreshAfterConflict()
    } else if (isStocktakeTransactionFailed(err)) {
      conflictMsg.value = `${norm.msg}（已回滚，版本不变，可同键重试一次）`
      await refreshAfterConflict()
    } else if (isStocktakeIdempotencyReused(err)) {
      ElMessage.error('幂等键已复用且请求体不同，请确认未改意见后换键重试')
      approveIdemKey = ''
    } else {
      ElMessage.error(norm.msg)
    }
  } finally {
    approving.value = false
  }
}

async function handleReject() {
  if (!order.value) return
  const note = String(reviewNote.value || '').trim()
  if (!note) {
    ElMessage.warning('驳回意见必填（去空白非空）')
    return
  }
  try {
    await ElMessageBox.confirm('确认驳回该盘点？驳回后未做任何账变，需按最新账面重建。', '驳回确认', {
      confirmButtonText: '确认驳回',
      cancelButtonText: '取消',
      type: 'warning'
    })
  } catch {
    return
  }
  rejecting.value = true
  conflictMsg.value = ''
  rejectIdemKey = rejectIdemKey || `stocktake-${order.value.id}-reject`
  try {
    const updated = await rejectStocktake(order.value.id, note, order.value.version, rejectIdemKey)
    order.value = updated
    ElMessage.success(`已驳回，版本 ${updated.version}`)
  } catch (err) {
    const norm = normalizeApiError(err)
    if (isStocktakeSelfReview(err)) {
      ElMessage.error('禁止自审代签')
    } else if (isStocktakeVersionConflict(err) || isStocktakeBookChanged(err) || isStocktakeConcurrentConflict(err)) {
      conflictMsg.value = norm.msg
      await refreshAfterConflict()
    } else if (isStocktakeIdempotencyReused(err)) {
      ElMessage.error('幂等键已复用且请求体不同')
      rejectIdemKey = ''
    } else {
      ElMessage.error(norm.msg)
    }
  } finally {
    rejecting.value = false
  }
}

function goEntry() {
  router.push({ path: `/inventory/stocktakes/${order.value.id}/edit` })
}

function goRebuild() {
  // 重建 = 按最新账面新建同范围盘点（D11：驳回重建）
  router.push({ path: '/inventory/stocktakes/new', query: { rebuildFrom: order.value.id } })
}

function goBack() {
  router.push({ path: '/inventory/stocktakes' })
}

onMounted(load)
</script>

<style scoped>
.stocktake-detail-page {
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
.summary-card,
.data-panel {
  padding: var(--usn-space-4);
}
.summary-row {
  display: flex;
  gap: var(--usn-space-6);
  flex-wrap: wrap;
}
.summary-item {
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.summary-label {
  font-size: 13px;
  color: var(--usn-text-secondary);
}
.summary-value {
  font-weight: 600;
}
.summary-desc {
  max-width: 320px;
}
.self-review-alert,
.conflict-alert {
  margin-top: var(--usn-space-3);
}
.review-note p {
  margin: 0;
}
.actions-panel {
  display: flex;
  flex-direction: column;
  gap: var(--usn-space-3);
}
.action-hint {
  display: flex;
  flex-direction: column;
  gap: var(--usn-space-2);
}
.review-actions {
  display: flex;
  flex-direction: column;
  gap: var(--usn-space-3);
}
.review-buttons {
  display: flex;
  gap: var(--usn-space-2);
}
.terminal-panel {
  display: flex;
  flex-direction: column;
  gap: var(--usn-space-3);
}
.muted {
  color: var(--usn-text-secondary);
}
.delta--plus {
  color: var(--usn-success, #3c9);
  font-weight: 600;
}
.delta--minus {
  color: var(--usn-danger, #f56c6c);
  font-weight: 600;
}
</style>
