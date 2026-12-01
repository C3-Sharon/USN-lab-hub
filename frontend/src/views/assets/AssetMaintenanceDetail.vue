<template>
  <div class="maintenance-detail-page">
    <header class="page-header">
      <div>
        <h1 class="page-title">
          维护详情
          <span v-if="item" class="text-help muted"> · {{ item.maintenanceNo }}</span>
        </h1>
        <p class="text-help muted">{{ item ? maintenanceStatusMeta(item.status).desc : '维护登记、处理与验收记录' }}</p>
      </div>
      <div class="page-header__actions page-header__actions--wrap">
        <el-button plain :icon="Back" @click="router.push('/asset-maintenances')">返回列表</el-button>
        <el-button v-if="canManageMaintenance() && item && item.status === 'CREATED'" plain type="warning" @click="cancel">取消维护</el-button>
        <el-button v-if="canManageMaintenance() && item && item.status === 'CREATED'" type="primary" @click="openStart">开始处理</el-button>
        <el-button v-if="canManageMaintenance() && item && item.status === 'IN_PROGRESS'" type="primary" @click="openComplete">完成验收</el-button>
      </div>
    </header>

    <MockStateBanner />

    <RegionState v-if="loading" state="loading" variant="section" description="正在加载维护详情" />

    <RegionState
      v-else-if="notFound"
      state="permission"
      variant="section"
      description="维护记录不存在或当前账号无权查看"
      sub-title="不可见维护统一返回 404"
    />

    <RegionState
      v-else-if="loadError"
      state="error"
      variant="section"
      description="维护详情加载失败"
      :error-message="`${loadError}${loadTraceId ? ` · traceId ${loadTraceId}` : ''}`"
      @retry="load"
    />

    <template v-else-if="item">
      <el-alert
        v-if="item.sourceLoanId"
        type="warning"
        :closable="false"
        show-icon
        title="该维护记录由损坏/缺件归还原子生成，不可覆盖或删除。"
      />

      <section class="detail-grid">
        <article class="data-panel detail-card">
          <h2 class="section-title">维护信息</h2>
          <el-descriptions :column="2" border size="small">
            <el-descriptions-item label="维护单号">{{ item.maintenanceNo }}</el-descriptions-item>
            <el-descriptions-item label="状态">
              <AssetStatusTag :value="item.status" kind="maintenance" size="small" />
            </el-descriptions-item>
            <el-descriptions-item label="类型">{{ maintenanceTypeMeta(item.type).label }}</el-descriptions-item>
            <el-descriptions-item label="version">v{{ item.version }}</el-descriptions-item>
            <el-descriptions-item label="报修人">{{ item.reportedBy ? `用户 ${item.reportedBy}` : '—' }}</el-descriptions-item>
            <el-descriptions-item label="登记时间">{{ formatDateTime(item.reportedAt) }}</el-descriptions-item>
            <el-descriptions-item label="处理人">{{ item.assignedToName || '未指派' }}</el-descriptions-item>
            <el-descriptions-item label="开始时间">{{ formatDateTime(item.startedAt) }}</el-descriptions-item>
            <el-descriptions-item label="问题描述" :span="2">{{ item.problemDescription }}</el-descriptions-item>
          </el-descriptions>
        </article>

        <article class="data-panel detail-card">
          <h2 class="section-title">资产与验收</h2>
          <el-descriptions :column="1" border size="small">
            <el-descriptions-item label="资产">{{ item.assetName }}（{{ item.assetNo }}）</el-descriptions-item>
            <el-descriptions-item label="资产状态" v-if="asset">
              <AssetStatusTag :value="asset.status" kind="asset" size="small" />
            </el-descriptions-item>
            <el-descriptions-item label="维修费用">{{ formatMoney(item.cost) }}</el-descriptions-item>
            <el-descriptions-item label="维护结果">{{ item.result ? maintenanceResultMeta(item.result).label : '—' }}</el-descriptions-item>
            <el-descriptions-item label="完成去向">
              {{ item.completionDisposition ? MAINTENANCE_DISPOSITION_META[item.completionDisposition].label : '—' }}
            </el-descriptions-item>
            <el-descriptions-item label="完成时间">{{ formatDateTime(item.completedAt) }}</el-descriptions-item>
            <el-descriptions-item label="结果说明">{{ item.resultNote || '—' }}</el-descriptions-item>
            <el-descriptions-item label="取消原因">{{ item.cancelReason || '—' }}</el-descriptions-item>
          </el-descriptions>
          <el-button v-if="asset" text type="primary" @click="router.push(`/assets/${asset.id}`)">查看资产详情</el-button>
        </article>
      </section>
    </template>

    <el-dialog v-model="startVisible" title="开始处理维护" width="460px">
      <el-form label-width="90px">
        <el-form-item label="处理人" required>
          <el-input v-model="startForm.assignedToUserId" placeholder="处理人用户 ID" />
        </el-form-item>
        <el-alert type="info" :closable="false" show-icon title="开始后维护进入 IN_PROGRESS，期间资产保持 MAINTENANCE。" />
      </el-form>
      <template #footer>
        <el-button @click="startVisible = false">返回</el-button>
        <el-button type="primary" :loading="submitting" @click="submitStart">开始处理</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="completeVisible" title="完成维护验收" width="540px">
      <el-form label-width="100px">
        <el-form-item label="完成结果" required>
          <el-select v-model="completeForm.result" style="width: 100%">
            <el-option v-for="(meta, value) in MAINTENANCE_RESULT_META" :key="value" :label="meta.label" :value="value" />
          </el-select>
        </el-form-item>
        <el-form-item label="去向" required>
          <el-radio-group v-model="completeForm.disposition">
            <el-radio value="IN_STOCK">验收入库</el-radio>
            <el-radio value="RETIRED" :disabled="!canCompleteToRetired()">确认退役（仅系统管理员）</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="维修费用">
          <el-input v-model="completeForm.cost" placeholder="CNY，可留空；只记录不生成会计凭证" />
        </el-form-item>
        <el-form-item label="结果说明" required>
          <el-input v-model="completeForm.resultNote" type="textarea" :rows="3" maxlength="2000" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="completeVisible = false">返回</el-button>
        <el-button type="primary" :loading="submitting" @click="submitComplete">确认完成</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Back } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import MockStateBanner from '@/components/MockStateBanner.vue'
import RegionState from '@/components/RegionState.vue'
import AssetStatusTag from '@/components/assets/AssetStatusTag.vue'
import {
  MAINTENANCE_DISPOSITION_META,
  MAINTENANCE_RESULT_META,
  canCompleteToRetired,
  canManageMaintenance,
  cancelAssetMaintenance,
  completeAssetMaintenance,
  formatMoney,
  getAsset,
  getAssetMaintenance,
  maintenanceResultMeta,
  maintenanceStatusMeta,
  maintenanceTypeMeta,
  startAssetMaintenance
} from '@/api/assetLoanMaintenance'
import { promptVersionConflict, normalizeApiError, notifyApiError, errorTraceId, isAssetNotFound, isAssetVersionConflict } from '@/utils/apiError'
import { formatDateTime } from '@/utils/format'
import { createIdempotencyKey } from '@/utils/idempotency'

const route = useRoute()
const router = useRouter()

const item = ref(null)
const asset = ref(null)
const loading = ref(false)
const loadError = ref('')
const loadTraceId = ref('')
const notFound = ref(false)
const submitting = ref(false)

const startVisible = ref(false)
const startForm = reactive({ assignedToUserId: '' })
const completeVisible = ref(false)
const completeForm = reactive({ result: 'REPAIRED', disposition: 'IN_STOCK', cost: '', resultNote: '' })

async function load() {
  loading.value = true
  loadError.value = ''
  loadTraceId.value = ''
  notFound.value = false
  try {
    const detail = await getAssetMaintenance(route.params.id)
    item.value = detail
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
    item.value = null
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

function openStart() {
  startForm.assignedToUserId = ''
  startVisible.value = true
}

function openComplete() {
  completeForm.result = 'REPAIRED'
  completeForm.disposition = 'IN_STOCK'
  completeForm.cost = ''
  completeForm.resultNote = ''
  completeVisible.value = true
}

async function submitStart() {
  if (!startForm.assignedToUserId) {
    ElMessage.warning('请填写处理人')
    return
  }
  submitting.value = true
  try {
    await startAssetMaintenance(item.value.id, {
      version: item.value.version,
      assignedToUserId: Number(startForm.assignedToUserId)
    }, createIdempotencyKey('w47-maintenance-start'))
    startVisible.value = false
    ElMessage.success('维护已开始')
    load()
  } catch (error) {
    await handleWriteError(error)
  } finally {
    submitting.value = false
  }
}

async function submitComplete() {
  if (completeForm.resultNote.trim().length < 2) {
    ElMessage.warning('请填写结果说明')
    return
  }
  submitting.value = true
  try {
    await completeAssetMaintenance(item.value.id, {
      version: item.value.version,
      result: completeForm.result,
      disposition: completeForm.disposition,
      cost: completeForm.cost === '' ? null : Number(completeForm.cost),
      resultNote: completeForm.resultNote
    }, createIdempotencyKey('w47-maintenance-complete'))
    completeVisible.value = false
    ElMessage.success('维护已完成')
    load()
  } catch (error) {
    await handleWriteError(error)
  } finally {
    submitting.value = false
  }
}

async function cancel() {
  try {
    const { value } = await ElMessageBox.prompt('取消后资产回到 IN_STOCK；已开始的维护必须完成并记录结果。', '取消维护', {
      confirmButtonText: '确认取消',
      cancelButtonText: '返回',
      inputPlaceholder: '取消原因',
      inputValidator: (input) => (input && input.trim().length >= 2 ? true : '原因至少 2 个字符')
    })
    await cancelAssetMaintenance(item.value.id, { version: item.value.version, reason: value }, createIdempotencyKey('w47-maintenance-cancel'))
    ElMessage.success('维护已取消')
    load()
  } catch (error) {
    if (error === 'cancel' || error === 'close') return
    handleWriteError(error)
  }
}

onMounted(load)
</script>

<style scoped>
.maintenance-detail-page {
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
