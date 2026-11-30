<template>
  <div class="loan-detail-page">
    <header class="page-header">
      <div>
        <h1 class="page-title">
          借用详情
          <span v-if="loan" class="text-help muted"> · {{ loan.loanNo }}</span>
        </h1>
        <p class="text-help muted">{{ loan ? loanStatusMeta(loan.status).desc : '借用申请与归还验收信息' }}</p>
      </div>
      <div class="page-header__actions page-header__actions--wrap">
        <el-button plain :icon="Back" @click="router.push('/asset-loans')">返回队列</el-button>
        <el-button v-if="canCancelLoan(loan)" plain type="warning" @click="openCancel">取消申请</el-button>
        <el-button v-if="canConfirmHandoverLoan(loan)" type="primary" @click="openHandover">确认交接</el-button>
        <el-button v-if="canRequestReturnLoan(loan)" type="primary" @click="openReturn">发起归还</el-button>
        <el-button v-if="canConfirmReturnLoan(loan)" type="danger" @click="router.push(`/asset-loans/${loan.id}/return`)">归还验收</el-button>
      </div>
    </header>

    <MockStateBanner />

    <RegionState v-if="loading" state="loading" variant="section" description="正在加载借用详情" />

    <RegionState
      v-else-if="notFound"
      state="permission"
      variant="section"
      description="借用记录不存在或当前账号无权查看"
      sub-title="不可见借用统一返回 404"
    />

    <RegionState
      v-else-if="loadError"
      state="error"
      variant="section"
      description="借用详情加载失败"
      :error-message="`${loadError}${loadTraceId ? ` · traceId ${loadTraceId}` : ''}`"
      @retry="load"
    />

    <template v-else-if="loan">
      <el-alert
        v-if="loan.overdue"
        type="danger"
        :closable="false"
        show-icon
        :title="`该借用已逾期：${formatOverdueDuration(loan.overdueDurationMinutes)}。逾期不自动结束借用，也不生成费用。`"
      />
      <el-alert
        v-else-if="loan.status === 'RETURN_REQUESTED'"
        type="warning"
        :closable="false"
        show-icon
        title="借用人已申报归还，等待库管验收；资产仍为 BORROWED。"
      />

      <section class="detail-grid">
        <article class="data-panel detail-card">
          <h2 class="section-title">借用信息</h2>
          <el-descriptions :column="2" border size="small">
            <el-descriptions-item label="借用单号">{{ loan.loanNo }}</el-descriptions-item>
            <el-descriptions-item label="状态">
              <AssetStatusTag :value="loan.status" kind="loan" size="small" />
            </el-descriptions-item>
            <el-descriptions-item label="借用人">{{ loan.borrowerName || `用户 ${loan.borrowerUserId}` }}</el-descriptions-item>
            <el-descriptions-item label="应还时间">{{ formatDateTime(loan.dueAt) }}</el-descriptions-item>
            <el-descriptions-item label="关联项目">{{ loan.projectName || '—' }}</el-descriptions-item>
            <el-descriptions-item label="version">v{{ loan.version }}</el-descriptions-item>
            <el-descriptions-item label="借用用途" :span="2">{{ loan.purpose }}</el-descriptions-item>
            <el-descriptions-item label="创建时间" :span="2">{{ formatDateTime(loan.createTime) }}</el-descriptions-item>
          </el-descriptions>
        </article>

        <article class="data-panel detail-card">
          <h2 class="section-title">资产快照</h2>
          <template v-if="asset">
            <el-descriptions :column="1" border size="small">
              <el-descriptions-item label="资产">{{ asset.name }}</el-descriptions-item>
              <el-descriptions-item label="编号">{{ asset.assetNo }}</el-descriptions-item>
              <el-descriptions-item label="状态">
                <AssetStatusTag :value="asset.status" kind="asset" size="small" />
              </el-descriptions-item>
              <el-descriptions-item label="可用性">
                <AssetStatusTag :value="asset.availability" kind="availability" size="small" />
              </el-descriptions-item>
              <el-descriptions-item label="位置">{{ asset.location || '—' }}</el-descriptions-item>
            </el-descriptions>
            <el-button text type="primary" @click="router.push(`/assets/${asset.id}`)">查看资产详情</el-button>
          </template>
          <p v-else class="text-help muted">资产已不可见或已删除，仅保留借用快照。</p>
        </article>
      </section>

      <section class="data-panel detail-card">
        <h2 class="section-title">交接与归还</h2>
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item label="交接状况">{{ loan.handoverCondition || '—' }}</el-descriptions-item>
          <el-descriptions-item label="交接时间">{{ formatDateTime(loan.handedOverAt) }}</el-descriptions-item>
          <el-descriptions-item label="申报归还状况">
            {{ loan.returnReportedCondition ? loanConditionMeta(loan.returnReportedCondition).label : '—' }}
          </el-descriptions-item>
          <el-descriptions-item label="发起归还时间">{{ formatDateTime(loan.returnRequestedAt) }}</el-descriptions-item>
          <el-descriptions-item label="归还说明" :span="2">{{ loan.returnNote || '—' }}</el-descriptions-item>
          <el-descriptions-item label="验收状况">
            {{ loan.acceptedCondition ? loanConditionMeta(loan.acceptedCondition).label : '—' }}
          </el-descriptions-item>
          <el-descriptions-item label="验收时间">{{ formatDateTime(loan.acceptedAt) }}</el-descriptions-item>
          <el-descriptions-item label="验收说明" :span="2">{{ loan.acceptedNote || '—' }}</el-descriptions-item>
          <el-descriptions-item label="取消原因" :span="2">{{ loan.cancelReason || '—' }}</el-descriptions-item>
        </el-descriptions>
      </section>
    </template>

    <el-dialog v-model="cancelVisible" title="取消借用申请" width="460px">
      <el-form label-width="80px">
        <el-form-item label="取消原因">
          <el-input v-model="cancelReason" type="textarea" :rows="3" maxlength="500" placeholder="可选" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="cancelVisible = false">返回</el-button>
        <el-button type="warning" :loading="submitting" @click="submitCancel">确认取消</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="handoverVisible" title="确认实物交接" width="500px">
      <el-form label-width="90px">
        <el-form-item label="交接状况" required>
          <el-input v-model="handoverCondition" type="textarea" :rows="3" maxlength="1000" placeholder="记录主机、配件、外观等交接状况" />
        </el-form-item>
        <el-alert type="warning" :closable="false" show-icon title="确认后资产从 IN_STOCK 原子变为 BORROWED，并回写资产与借用版本。" />
      </el-form>
      <template #footer>
        <el-button @click="handoverVisible = false">返回</el-button>
        <el-button type="primary" :loading="submitting" @click="submitHandover">确认交接</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="returnVisible" title="发起归还" width="500px">
      <el-form label-width="90px">
        <el-form-item label="归还状况" required>
          <el-radio-group v-model="returnCondition">
            <el-radio v-for="(meta, value) in LOAN_CONDITION_META" :key="value" :value="value">{{ meta.label }}</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item v-if="returnCondition !== 'NORMAL'" label="异常说明" required>
          <el-input v-model="returnNote" type="textarea" :rows="3" maxlength="1000" placeholder="损坏或缺件必须说明" />
        </el-form-item>
        <el-alert type="info" :closable="false" show-icon title="发起归还后资产仍为 BORROWED，等待库管验收；损坏/缺件验收后将原子生成维护记录。" />
      </el-form>
      <template #footer>
        <el-button @click="returnVisible = false">返回</el-button>
        <el-button type="primary" :loading="submitting" @click="submitReturn">提交归还</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Back } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import MockStateBanner from '@/components/MockStateBanner.vue'
import RegionState from '@/components/RegionState.vue'
import AssetStatusTag from '@/components/assets/AssetStatusTag.vue'
import {
  LOAN_CONDITION_META,
  cancelAssetLoan,
  canCancelLoan,
  canConfirmHandoverLoan,
  canConfirmReturnLoan,
  canRequestReturnLoan,
  confirmHandover,
  formatOverdueDuration,
  getAsset,
  getAssetLoan,
  loanConditionMeta,
  loanStatusMeta,
  requestAssetReturn
} from '@/api/assetLoanMaintenance'
import { promptVersionConflict, normalizeApiError, notifyApiError, errorTraceId, isAssetNotFound, isAssetVersionConflict } from '@/utils/apiError'
import { formatDateTime } from '@/utils/format'
import { createIdempotencyKey } from '@/utils/idempotency'

const route = useRoute()
const router = useRouter()

const loan = ref(null)
const asset = ref(null)
const loading = ref(false)
const loadError = ref('')
const loadTraceId = ref('')
const notFound = ref(false)
const submitting = ref(false)

const cancelVisible = ref(false)
const cancelReason = ref('')
const handoverVisible = ref(false)
const handoverCondition = ref('')
const returnVisible = ref(false)
const returnCondition = ref('NORMAL')
const returnNote = ref('')

async function load() {
  loading.value = true
  loadError.value = ''
  loadTraceId.value = ''
  notFound.value = false
  try {
    const detail = await getAssetLoan(route.params.id)
    loan.value = detail
    if (detail.assetId) {
      asset.value = await getAsset(detail.assetId).catch(() => null)
    }
  } catch (error) {
    if (isAssetNotFound(error)) {
      notFound.value = true
    } else {
      loadError.value = normalizeApiError(error).msg
      loadTraceId.value = errorTraceId(error)
    }
    loan.value = null
    notifyApiError(error)
  } finally {
    loading.value = false
  }
}

async function handleWriteError(error) {
  if (isAssetVersionConflict(error)) {
    promptVersionConflict(load)
  } else {
    notifyApiError(error)
  }
}

function openCancel() {
  cancelReason.value = ''
  cancelVisible.value = true
}

function openHandover() {
  handoverCondition.value = ''
  handoverVisible.value = true
}

function openReturn() {
  returnCondition.value = 'NORMAL'
  returnNote.value = ''
  returnVisible.value = true
}

async function submitCancel() {
  submitting.value = true
  try {
    await cancelAssetLoan(loan.value.id, { loanVersion: loan.value.version, reason: cancelReason.value }, createIdempotencyKey('w47-loan-cancel'))
    cancelVisible.value = false
    ElMessage.success('借用申请已取消')
    load()
  } catch (error) {
    await handleWriteError(error)
  } finally {
    submitting.value = false
  }
}

async function submitHandover() {
  if (!handoverCondition.value.trim()) {
    ElMessage.warning('请填写交接状况')
    return
  }
  submitting.value = true
  try {
    await confirmHandover(loan.value.id, {
      loanVersion: loan.value.version,
      assetVersion: asset.value?.version ?? null,
      condition: handoverCondition.value
    }, createIdempotencyKey('w47-handover'))
    handoverVisible.value = false
    ElMessage.success('已确认交接，资产进入借出中')
    load()
  } catch (error) {
    await handleWriteError(error)
  } finally {
    submitting.value = false
  }
}

async function submitReturn() {
  if (returnCondition.value !== 'NORMAL' && returnNote.value.trim().length < 2) {
    ElMessage.warning('损坏或缺件必须填写说明')
    return
  }
  submitting.value = true
  try {
    await requestAssetReturn(loan.value.id, {
      loanVersion: loan.value.version,
      condition: returnCondition.value,
      note: returnNote.value || null
    }, createIdempotencyKey('w47-return'))
    returnVisible.value = false
    ElMessage.success('已发起归还，等待库管验收')
    load()
  } catch (error) {
    await handleWriteError(error)
  } finally {
    submitting.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.loan-detail-page {
  display: flex;
  flex-direction: column;
  gap: var(--usn-space-3);
}

.page-header__actions--wrap {
  flex-wrap: wrap;
}

.detail-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(320px, 1fr));
  gap: var(--usn-space-3);
}

.detail-card {
  padding: var(--usn-space-4);
  display: flex;
  flex-direction: column;
  gap: var(--usn-space-3);
}
</style>
