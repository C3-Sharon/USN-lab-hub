<template>
  <div class="loan-return-page">
    <header class="page-header">
      <div>
        <h1 class="page-title">归还验收</h1>
        <p class="text-help muted">库管验收事实；非完好验收会原子生成维护记录，资产进入 MAINTENANCE。</p>
      </div>
      <div class="page-header__actions">
        <el-button plain :icon="Back" @click="router.push(`/asset-loans/${route.params.id}`)">返回借用详情</el-button>
      </div>
    </header>

    <MockStateBanner />

    <RegionState v-if="loading" state="loading" variant="section" description="正在加载归还信息" />

    <RegionState
      v-else-if="notFound"
      state="permission"
      variant="section"
      description="借用记录不存在或当前账号无权验收"
      sub-title="仅库存管理员或系统管理员可确认归还"
    />

    <RegionState
      v-else-if="loadError"
      state="error"
      variant="section"
      description="归还信息加载失败"
      :error-message="loadError"
      @retry="load"
    />

    <template v-else-if="loan">
      <el-alert
        v-if="!canConfirmReturnLoan(loan)"
        type="info"
        :closable="false"
        show-icon
        :title="`当前状态 ${loanStatusMeta(loan.status).label}，不可执行归还验收。`"
      />

      <section class="detail-grid">
        <article class="data-panel detail-card">
          <h2 class="section-title">借用与申报</h2>
          <el-descriptions :column="1" border size="small">
            <el-descriptions-item label="借用单号">{{ loan.loanNo }}</el-descriptions-item>
            <el-descriptions-item label="资产">{{ loan.assetName }}（{{ loan.assetNo }}）</el-descriptions-item>
            <el-descriptions-item label="借用人">{{ loan.borrowerName || `用户 ${loan.borrowerUserId}` }}</el-descriptions-item>
            <el-descriptions-item label="申报状况">
              {{ loan.returnReportedCondition ? loanConditionMeta(loan.returnReportedCondition).label : '—' }}
            </el-descriptions-item>
            <el-descriptions-item label="归还说明">{{ loan.returnNote || '—' }}</el-descriptions-item>
            <el-descriptions-item label="发起归还时间">{{ formatDateTime(loan.returnRequestedAt) }}</el-descriptions-item>
            <el-descriptions-item label="应还时间">{{ formatDateTime(loan.dueAt) }}</el-descriptions-item>
            <el-descriptions-item label="逾期">
              <el-tag v-if="loan.overdue" type="danger" size="small">{{ formatOverdueDuration(loan.overdueDurationMinutes) }}</el-tag>
              <span v-else>否</span>
            </el-descriptions-item>
          </el-descriptions>
        </article>

        <article class="data-panel detail-card">
          <h2 class="section-title">验收结论</h2>
          <el-form :model="form" label-width="90px">
            <el-form-item label="验收状况" required>
              <el-radio-group v-model="form.acceptedCondition">
                <el-radio v-for="(meta, value) in LOAN_CONDITION_META" :key="value" :value="value">{{ meta.label }}</el-radio>
              </el-radio-group>
            </el-form-item>
            <el-form-item v-if="form.acceptedCondition !== 'NORMAL'" label="异常说明" required>
              <el-input v-model="form.acceptedNote" type="textarea" :rows="3" maxlength="1000" placeholder="与申报不一致或非完好时必须说明" />
            </el-form-item>
            <el-alert
              v-if="form.acceptedCondition !== 'NORMAL'"
              type="warning"
              :closable="false"
              show-icon
              title="非完好验收：借用单结束为 RETURNED，资产原子转为 MAINTENANCE 并生成维护记录。"
            />
            <el-alert v-else type="success" :closable="false" show-icon title="完好验收：资产回到 IN_STOCK，可再次借用。" />
          </el-form>
          <div class="return-actions">
            <el-button type="primary" :loading="submitting" :disabled="!canConfirmReturnLoan(loan)" @click="submit">
              确认归还验收
            </el-button>
          </div>
        </article>
      </section>
    </template>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Back } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import MockStateBanner from '@/components/MockStateBanner.vue'
import RegionState from '@/components/RegionState.vue'
import {
  LOAN_CONDITION_META,
  canConfirmReturnLoan,
  confirmAssetReturn,
  formatOverdueDuration,
  getAsset,
  getAssetLoan,
  loanConditionMeta,
  loanStatusMeta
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

const form = reactive({
  acceptedCondition: 'NORMAL',
  acceptedNote: ''
})

async function load() {
  loading.value = true
  loadError.value = ''
  loadTraceId.value = ''
  notFound.value = false
  try {
    const detail = await getAssetLoan(route.params.id)
    loan.value = detail
    form.acceptedCondition = detail.returnReportedCondition || 'NORMAL'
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

async function submit() {
  if (form.acceptedCondition !== 'NORMAL' && form.acceptedNote.trim().length < 2) {
    ElMessage.warning('非完好验收必须填写说明')
    return
  }
  submitting.value = true
  try {
    const result = await confirmAssetReturn(loan.value.id, {
      loanVersion: loan.value.version,
      assetVersion: asset.value?.version ?? null,
      acceptedCondition: form.acceptedCondition,
      acceptedNote: form.acceptedNote || null
    }, createIdempotencyKey('w47-confirm-return'))
    if (result?.maintenanceId) {
      await ElMessageBox.alert('借用已结束，资产进入维护并已生成维护记录。', '归还验收完成', { confirmButtonText: '查看维护记录' })
      router.push(`/asset-maintenances/${result.maintenanceId}`)
      return
    }
    ElMessage.success('归还验收完成，资产已回库')
    router.push(`/asset-loans/${loan.value.id}`)
  } catch (error) {
    if (isAssetVersionConflict(error)) {
      promptVersionConflict(load)
    } else {
      notifyApiError(error)
    }
  } finally {
    submitting.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.loan-return-page {
  display: flex;
  flex-direction: column;
  gap: var(--usn-space-3);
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

.return-actions {
  display: flex;
  justify-content: flex-end;
}
</style>
