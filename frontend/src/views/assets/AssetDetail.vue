<template>
  <div class="asset-detail-page">
    <header class="page-header">
      <div>
        <h1 class="page-title">
          {{ asset ? asset.name : '资产详情' }}
          <span v-if="asset" class="text-help muted"> · {{ asset.assetNo }}</span>
        </h1>
        <p class="text-help muted">独立编号资产；借用需库管确认交接，维护期间禁止借出。</p>
      </div>
      <div class="page-header__actions page-header__actions--wrap">
        <el-button plain :icon="Back" @click="router.push('/assets')">返回列表</el-button>
        <el-button v-if="actions.borrow" type="primary" :icon="Box" @click="openBorrow">申请借用</el-button>
        <el-button v-if="actions.maintenance" plain :icon="Tools" @click="openMaintenance">登记维护</el-button>
        <el-button v-if="actions.edit" plain :icon="Edit" @click="router.push(`/assets/${asset.id}/edit`)">编辑</el-button>
        <el-button v-if="actions.retire" plain type="warning" @click="retire">退役</el-button>
        <el-button v-if="actions.markLost" plain type="danger" @click="markLost">标记遗失</el-button>
        <el-button v-if="actions.recover" plain type="danger" @click="openRecover">恢复资产</el-button>
      </div>
    </header>

    <MockStateBanner />

    <RegionState
      v-if="loading"
      state="loading"
      variant="section"
      description="正在加载资产详情"
    />

    <RegionState
      v-else-if="notFound"
      state="permission"
      variant="section"
      :description="notFoundMessage"
      sub-title="资产不存在或当前账号无权查看；不可见资源统一返回 404。"
    />

    <RegionState
      v-else-if="loadError"
      state="error"
      variant="section"
      description="资产详情加载失败"
      :error-message="`${loadError}${loadTraceId ? ` · traceId ${loadTraceId}` : ''}`"
      @retry="load"
    />

    <template v-else-if="asset">
      <section class="detail-grid">
        <article class="data-panel detail-card">
          <ComponentImage
            :media-id="asset.primaryMediaId"
            :placeholder-key="asset.placeholderKey"
            alt="资产主图"
            ratio="4 / 3"
            show-label
          />
          <div class="detail-card__badges">
            <AssetStatusTag :value="asset.status" kind="asset" />
            <AssetStatusTag :value="asset.availability" kind="availability" />
            <el-tag type="info" effect="plain">v{{ asset.version }}</el-tag>
          </div>
          <p class="text-help muted">{{ assetStatusMeta(asset.status).desc }}</p>
        </article>

        <article class="data-panel detail-card">
          <h2 class="section-title">基本信息</h2>
          <el-descriptions :column="2" border size="small">
            <el-descriptions-item label="资产编号">{{ asset.assetNo }}</el-descriptions-item>
            <el-descriptions-item label="分类">{{ asset.categoryName || '—' }}</el-descriptions-item>
            <el-descriptions-item label="型号">{{ asset.model || '—' }}</el-descriptions-item>
            <el-descriptions-item label="序列号">{{ asset.serialNo || '—' }}</el-descriptions-item>
            <el-descriptions-item label="存放位置">{{ asset.location || '—' }}</el-descriptions-item>
            <el-descriptions-item label="责任人">{{ asset.responsibleUserName || `用户 ${asset.responsibleUserId}` }}</el-descriptions-item>
            <el-descriptions-item label="关联项目">{{ asset.projectName || '公共实验室资产' }}</el-descriptions-item>
            <el-descriptions-item label="最近更新">{{ formatDateTime(asset.updateTime) }}</el-descriptions-item>
          </el-descriptions>
          <el-alert
            v-if="asset.status === 'BORROWED'"
            class="detail-alert"
            type="warning"
            :closable="false"
            show-icon
            title="资产已借出，归还验收前不可登记维护或退役。"
          />
          <el-alert
            v-else-if="asset.status === 'MAINTENANCE'"
            class="detail-alert"
            type="primary"
            :closable="false"
            show-icon
            title="资产维护中，禁止借出；完成维护后才可恢复借用。"
          />
          <el-alert
            v-else-if="asset.status === 'LOST'"
            class="detail-alert"
            type="danger"
            :closable="false"
            show-icon
            title="资产已登记遗失，仅系统管理员可恢复。"
          />
          <el-alert
            v-else-if="asset.status === 'RETIRED'"
            class="detail-alert"
            type="info"
            :closable="false"
            show-icon
            title="资产已退役，终态不可恢复。"
          />
        </article>
      </section>

      <section v-if="canViewAssetCost()" class="data-panel detail-card">
        <h2 class="section-title">采购与来源（按权限显示）</h2>
        <el-descriptions :column="3" border size="small">
          <el-descriptions-item label="来源">{{ purchaseSourceMeta(asset.purchaseSource).label }}</el-descriptions-item>
          <el-descriptions-item label="采购价">{{ formatMoney(asset.purchasePrice) }}</el-descriptions-item>
          <el-descriptions-item label="采购日期">{{ asset.purchaseDate || '—' }}</el-descriptions-item>
          <el-descriptions-item label="采购单">{{ asset.purchaseRequestId || '—' }}</el-descriptions-item>
          <el-descriptions-item label="来源说明" :span="2">{{ asset.purchaseSourceNote || '—' }}</el-descriptions-item>
        </el-descriptions>
      </section>

      <section v-if="asset.notes" class="data-panel detail-card">
        <h2 class="section-title">备注</h2>
        <p class="detail-note">{{ asset.notes }}</p>
      </section>

      <section class="data-panel">
        <header class="list-panel__header">
          <div>
            <h2 class="section-title">借用记录</h2>
            <p class="text-help muted">逾期由数据库时间派生，不自动结束借用、不生成费用。</p>
          </div>
          <el-button text type="primary" @click="router.push(`/asset-loans?assetId=${asset.id}`)">查看全部</el-button>
        </header>
        <el-table v-if="loans.length" :data="loans" row-key="id" size="small" @row-click="goLoan">
          <el-table-column prop="loanNo" label="借用单号" min-width="170" />
          <el-table-column label="借用人" width="110">
            <template #default="{ row }">{{ row.borrowerName || `用户 ${row.borrowerUserId}` }}</template>
          </el-table-column>
          <el-table-column label="状态" width="130">
            <template #default="{ row }"><AssetStatusTag :value="row.status" kind="loan" size="small" /></template>
          </el-table-column>
          <el-table-column label="应还时间" width="170">
            <template #default="{ row }">{{ formatDateTime(row.dueAt) }}</template>
          </el-table-column>
          <el-table-column label="逾期" width="110">
            <template #default="{ row }">
              <el-tag v-if="row.overdue" type="danger" size="small">{{ formatOverdueDuration(row.overdueDurationMinutes) }}</el-tag>
              <span v-else class="text-help muted">否</span>
            </template>
          </el-table-column>
          <el-table-column label="version" width="80" align="center">
            <template #default="{ row }">v{{ row.version }}</template>
          </el-table-column>
        </el-table>
        <el-empty v-else description="暂无借用记录" :image-size="72" />
      </section>

      <section class="data-panel">
        <header class="list-panel__header">
          <div>
            <h2 class="section-title">维护记录</h2>
            <p class="text-help muted">维护记录追加保留；完成动作包含验收，去向为入库或退役。</p>
          </div>
          <el-button text type="primary" @click="router.push(`/asset-maintenances?assetId=${asset.id}`)">查看全部</el-button>
        </header>
        <el-table v-if="maintenances.length" :data="maintenances" row-key="id" size="small" @row-click="goMaintenance">
          <el-table-column prop="maintenanceNo" label="维护单号" min-width="170" />
          <el-table-column label="类型" width="100">
            <template #default="{ row }"><el-tag size="small" effect="plain">{{ maintenanceTypeMeta(row.type).label }}</el-tag></template>
          </el-table-column>
          <el-table-column label="状态" width="120">
            <template #default="{ row }"><AssetStatusTag :value="row.status" kind="maintenance" size="small" /></template>
          </el-table-column>
          <el-table-column label="结果" width="120">
            <template #default="{ row }">{{ row.result ? maintenanceResultMeta(row.result).label : '—' }}</template>
          </el-table-column>
          <el-table-column label="登记时间" width="170">
            <template #default="{ row }">{{ formatDateTime(row.reportedAt) }}</template>
          </el-table-column>
          <el-table-column label="version" width="80" align="center">
            <template #default="{ row }">v{{ row.version }}</template>
          </el-table-column>
        </el-table>
        <el-empty v-else description="暂无维护记录" :image-size="72" />
      </section>
    </template>

    <el-dialog v-model="borrowVisible" title="申请借用" width="480px">
      <el-form :model="borrowForm" label-width="90px" class="dialog-form">
        <el-form-item label="借用用途" required>
          <el-input v-model="borrowForm.purpose" type="textarea" :rows="3" maxlength="500" show-word-limit />
        </el-form-item>
        <el-form-item label="应还时间" required>
          <el-date-picker
            v-model="borrowForm.dueAt"
            type="datetime"
            value-format="YYYY-MM-DDTHH:mm:ss+08:00"
            placeholder="选择归还时间"
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="关联项目">
          <el-input v-model="borrowForm.projectId" placeholder="可选，项目 ID" />
        </el-form-item>
        <el-alert type="info" :closable="false" show-icon title="提交后资产仍为 IN_STOCK，待库管确认交接后才变为 BORROWED。" />
      </el-form>
      <template #footer>
        <el-button @click="borrowVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitBorrow">提交申请</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="maintenanceVisible" title="登记维护" width="520px">
      <el-form :model="maintenanceForm" label-width="90px" class="dialog-form">
        <el-form-item label="维护类型" required>
          <el-select v-model="maintenanceForm.type" style="width: 100%">
            <el-option v-for="(meta, value) in MAINTENANCE_TYPE_META" :key="value" :label="meta.label" :value="value" />
          </el-select>
        </el-form-item>
        <el-form-item label="问题描述" required>
          <el-input v-model="maintenanceForm.problemDescription" type="textarea" :rows="4" maxlength="2000" show-word-limit />
        </el-form-item>
        <el-alert type="warning" :closable="false" show-icon title="登记维护会立即把资产置为 MAINTENANCE 并禁止借出。" />
      </el-form>
      <template #footer>
        <el-button @click="maintenanceVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitMaintenance">提交维护</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="recoverVisible" title="恢复遗失资产" width="520px">
      <el-form :model="recoverForm" label-width="100px" class="dialog-form">
        <el-form-item label="恢复去向" required>
          <el-radio-group v-model="recoverForm.disposition">
            <el-radio value="IN_STOCK">验收入库</el-radio>
            <el-radio value="MAINTENANCE">转维护</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="恢复原因" required>
          <el-input v-model="recoverForm.reason" maxlength="500" />
        </el-form-item>
        <el-form-item label="当前位置" required>
          <el-input v-model="recoverForm.location" maxlength="200" />
        </el-form-item>
        <el-form-item label="检查结果" required>
          <el-input v-model="recoverForm.inspectionNote" type="textarea" :rows="3" maxlength="2000" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="recoverVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitRecover">确认恢复</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Back, Box, Edit, Tools } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import MockStateBanner from '@/components/MockStateBanner.vue'
import RegionState from '@/components/RegionState.vue'
import ComponentImage from '@/components/components/ComponentImage.vue'
import AssetStatusTag from '@/components/assets/AssetStatusTag.vue'
import {
  MAINTENANCE_TYPE_META,
  assetActions,
  assetStatusMeta,
  canViewAssetCost,
  createAssetLoan,
  createAssetMaintenance,
  formatMoney,
  formatOverdueDuration,
  getAsset,
  listAssetLoans,
  listAssetMaintenances,
  maintenanceResultMeta,
  maintenanceTypeMeta,
  markAssetLost,
  purchaseSourceMeta,
  recoverAsset,
  retireAsset
} from '@/api/assetLoanMaintenance'
import { promptVersionConflict, normalizeApiError, notifyApiError, errorTraceId, isAssetNotFound, isAssetVersionConflict } from '@/utils/apiError'
import { formatDateTime } from '@/utils/format'
import { createIdempotencyKey } from '@/utils/idempotency'

const route = useRoute()
const router = useRouter()

const assetId = computed(() => route.params.id)
const loading = ref(false)
const loadError = ref('')
const loadTraceId = ref('')
const notFound = ref(false)
const notFoundMessage = ref('资产不存在')
const asset = ref(null)
const loans = ref([])
const maintenances = ref([])
const submitting = ref(false)

const actions = computed(() => assetActions(asset.value))

const borrowVisible = ref(false)
const borrowForm = reactive({ purpose: '', dueAt: '', projectId: '' })
const maintenanceVisible = ref(false)
const maintenanceForm = reactive({ type: 'REPAIR', problemDescription: '' })
const recoverVisible = ref(false)
const recoverForm = reactive({ disposition: 'IN_STOCK', reason: '', location: '', inspectionNote: '' })

async function load() {
  loading.value = true
  loadError.value = ''
  loadTraceId.value = ''
  notFound.value = false
  try {
    const detail = await getAsset(assetId.value)
    asset.value = detail
    const [loanResponse, maintenanceResponse] = await Promise.all([
      listAssetLoans({ assetId: assetId.value, pageSize: 50 }).catch(() => ({ items: [] })),
      listAssetMaintenances({ assetId: assetId.value, pageSize: 50 }).catch(() => ({ items: [] }))
    ])
    loans.value = loanResponse?.items || []
    maintenances.value = maintenanceResponse?.items || []
  } catch (error) {
    if (isAssetNotFound(error)) {
      notFound.value = true
      notFoundMessage.value = normalizeApiError(error).msg || '资产不存在'
    } else {
      loadError.value = normalizeApiError(error).msg
      loadTraceId.value = errorTraceId(error)
    }
    asset.value = null
    notifyApiError(error)
  } finally {
    loading.value = false
  }
}

function openBorrow() {
  borrowForm.purpose = ''
  borrowForm.dueAt = ''
  borrowForm.projectId = ''
  borrowVisible.value = true
}

function openMaintenance() {
  maintenanceForm.type = 'REPAIR'
  maintenanceForm.problemDescription = ''
  maintenanceVisible.value = true
}

function openRecover() {
  recoverForm.disposition = 'IN_STOCK'
  recoverForm.reason = ''
  recoverForm.location = asset.value?.location || ''
  recoverForm.inspectionNote = ''
  recoverVisible.value = true
}

async function handleWriteError(error) {
  if (isAssetVersionConflict(error)) {
    promptVersionConflict(load)
  } else {
    notifyApiError(error)
  }
}

async function submitBorrow() {
  submitting.value = true
  try {
    await createAssetLoan({
      assetId: asset.value.id,
      purpose: borrowForm.purpose,
      dueAt: borrowForm.dueAt,
      projectId: borrowForm.projectId ? Number(borrowForm.projectId) : null
    }, createIdempotencyKey('w47-loan'))
    borrowVisible.value = false
    ElMessage.success('借用申请已提交，等待库管确认交接')
    load()
  } catch (error) {
    await handleWriteError(error)
  } finally {
    submitting.value = false
  }
}

async function submitMaintenance() {
  submitting.value = true
  try {
    await createAssetMaintenance({
      assetId: asset.value.id,
      assetVersion: asset.value.version,
      type: maintenanceForm.type,
      problemDescription: maintenanceForm.problemDescription
    }, createIdempotencyKey('w47-maintenance'))
    maintenanceVisible.value = false
    ElMessage.success('维护已登记，资产进入 MAINTENANCE')
    load()
  } catch (error) {
    await handleWriteError(error)
  } finally {
    submitting.value = false
  }
}

async function submitRecover() {
  submitting.value = true
  try {
    await recoverAsset(asset.value.id, {
      assetVersion: asset.value.version,
      disposition: recoverForm.disposition,
      reason: recoverForm.reason,
      location: recoverForm.location,
      inspectionNote: recoverForm.inspectionNote
    }, createIdempotencyKey('w47-recover'))
    recoverVisible.value = false
    ElMessage.success('资产已恢复')
    load()
  } catch (error) {
    await handleWriteError(error)
  } finally {
    submitting.value = false
  }
}

async function retire() {
  try {
    const { value } = await ElMessageBox.prompt('请填写退役原因，退役后不可恢复。', '退役资产', {
      confirmButtonText: '确认退役',
      cancelButtonText: '取消',
      inputPlaceholder: '退役原因',
      inputValidator: (input) => (input && input.trim().length >= 2 ? true : '原因至少 2 个字符')
    })
    await retireAsset(asset.value.id, { assetVersion: asset.value.version, reason: value }, createIdempotencyKey('w47-retire'))
    ElMessage.success('资产已退役')
    load()
  } catch (error) {
    if (error === 'cancel' || error === 'close') return
    handleWriteError(error)
  }
}

async function markLost() {
  try {
    const { value } = await ElMessageBox.prompt('请填写遗失原因，标记后仅管理员可恢复。', '标记遗失', {
      confirmButtonText: '确认标记',
      cancelButtonText: '取消',
      inputPlaceholder: '遗失原因',
      inputValidator: (input) => (input && input.trim().length >= 2 ? true : '原因至少 2 个字符')
    })
    const activeLoan = loans.value.find((item) => ['REQUESTED', 'BORROWED', 'RETURN_REQUESTED'].includes(item.status))
    await markAssetLost(asset.value.id, {
      assetVersion: asset.value.version,
      reason: value,
      loanId: activeLoan?.id ?? null,
      loanVersion: activeLoan?.version ?? null
    }, createIdempotencyKey('w47-lost'))
    ElMessage.success('资产已标记遗失')
    load()
  } catch (error) {
    if (error === 'cancel' || error === 'close') return
    handleWriteError(error)
  }
}

function goLoan(row) {
  router.push(`/asset-loans/${row.id}`)
}
function goMaintenance(row) {
  router.push(`/asset-maintenances/${row.id}`)
}

onMounted(load)
</script>

<style scoped>
.asset-detail-page {
  display: flex;
  flex-direction: column;
  gap: var(--usn-space-3);
}

.page-header__actions--wrap {
  flex-wrap: wrap;
}

.detail-grid {
  display: grid;
  grid-template-columns: minmax(240px, 320px) minmax(0, 1fr);
  gap: var(--usn-space-3);
}

.detail-card {
  padding: var(--usn-space-4);
  display: flex;
  flex-direction: column;
  gap: var(--usn-space-3);
}

.detail-card__badges {
  display: flex;
  flex-wrap: wrap;
  gap: var(--usn-space-2);
}

.detail-alert {
  margin-top: var(--usn-space-2);
}

.detail-note {
  margin: 0;
  white-space: pre-wrap;
  line-height: 1.7;
}

.dialog-form {
  margin-top: var(--usn-space-2);
}

@media (max-width: 768px) {
  .detail-grid {
    grid-template-columns: 1fr;
  }
}
</style>
