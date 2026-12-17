<template>
  <div class="hardware-version-detail-page">
    <header class="page-header">
      <div>
        <el-button plain :icon="ArrowLeft" class="back-button" @click="goBack">返回</el-button>
        <h1 class="page-title">{{ version ? `${version.productName} · ${version.versionNo}` : '版本详情' }}</h1>
        <p class="text-help muted">已发布/已废弃版本内容不可修改；废弃不破坏既有项目引用。</p>
      </div>
      <div v-if="version" class="page-header__actions page-header__actions--wrap">
        <el-button
          v-if="version.status === 'DRAFT' && canManageHardware()"
          plain
          :icon="Edit"
          @click="goEdit"
        >编辑版本</el-button>
        <el-button
          v-if="version.status === 'DRAFT' && canPublishVersion()"
          type="primary"
          :icon="CircleCheck"
          :loading="acting"
          @click="publish"
        >发布版本</el-button>
        <el-button
          v-if="version.status === 'PUBLISHED' && canPublishVersion()"
          type="warning"
          :icon="Remove"
          :loading="acting"
          @click="deprecate"
        >废弃版本</el-button>
      </div>
    </header>

    <MockStateBanner />

    <RegionState
      v-if="!canAccessHardware()"
      state="permission"
      variant="section"
      description="当前账号无权访问自研硬件"
    />

    <RegionState
      v-else-if="loading"
      state="loading"
      variant="section"
      description="正在加载版本"
    />

    <RegionState
      v-else-if="notFound"
      state="error"
      variant="section"
      description="硬件版本不存在"
      @retry="load"
    />

    <RegionState
      v-else-if="loadError"
      state="error"
      variant="section"
      description="版本加载失败"
      :error-message="`${loadError}${loadTraceId ? ` · traceId ${loadTraceId}` : ''}`"
      @retry="load"
    />

    <template v-else-if="version">
      <section class="data-panel version-summary">
        <div class="summary-grid">
          <div class="summary-item">
            <span class="summary-label">所属产品</span>
            <span class="summary-value">
              <el-button text type="primary" class="link-button" @click="goProduct">{{ version.productName }}</el-button>
            </span>
          </div>
          <div class="summary-item">
            <span class="summary-label">版本号</span>
            <span class="summary-value">{{ version.versionNo }}</span>
          </div>
          <div class="summary-item">
            <span class="summary-label">状态</span>
            <span class="summary-value">
              <el-tag :type="versionStatusMeta(version.status).tagType" size="small">{{ versionStatusMeta(version.status).label }}</el-tag>
            </span>
          </div>
          <div class="summary-item">
            <span class="summary-label">发布人</span>
            <span class="summary-value">{{ version.publishedByName || '—' }}</span>
          </div>
          <div class="summary-item">
            <span class="summary-label">发布时间</span>
            <span class="summary-value">{{ formatDateTime(version.publishedAt) }}</span>
          </div>
          <div class="summary-item">
            <span class="summary-label">最近更新</span>
            <span class="summary-value">{{ formatDateTime(version.updateTime) }}</span>
          </div>
          <div class="summary-item summary-item--full">
            <span class="summary-label">发布说明</span>
            <span class="summary-value">{{ version.releaseNote || '—' }}</span>
          </div>
        </div>
      </section>
    </template>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowLeft, CircleCheck, Edit, Remove } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import MockStateBanner from '@/components/MockStateBanner.vue'
import RegionState from '@/components/RegionState.vue'
import {
  versionStatusMeta,
  canAccessHardware,
  canManageHardware,
  canPublishVersion,
  getHardwareVersion,
  publishHardwareVersion,
  deprecateHardwareVersion
} from '@/api/hardwareProduct'
import { normalizeApiError, notifyApiError, errorTraceId } from '@/utils/apiError'
import { formatDateTime } from '@/utils/format'
import { createIdempotencyKey } from '@/utils/idempotency'

const route = useRoute()
const router = useRouter()
const versionId = route.params.id

const loading = ref(false)
const loadError = ref('')
const loadTraceId = ref('')
const notFound = ref(false)
const acting = ref(false)
const version = ref(null)

const productId = computed(() => version.value?.productId)

function goBack() {
  if (productId.value) router.push(`/hardware/products/${productId.value}`)
  else router.push('/hardware/products')
}
function goProduct() {
  if (productId.value) router.push(`/hardware/products/${productId.value}`)
}
function goEdit() {
  router.push(`/hardware/versions/${versionId}/edit`)
}

async function load() {
  loading.value = true
  loadError.value = ''
  loadTraceId.value = ''
  notFound.value = false
  try {
    version.value = await getHardwareVersion(versionId)
  } catch (error) {
    const normalized = normalizeApiError(error)
    if (normalized.code === 404) notFound.value = true
    else {
      loadError.value = normalized.msg
      loadTraceId.value = errorTraceId(error)
    }
    version.value = null
    notifyApiError(error)
  } finally {
    loading.value = false
  }
}

async function publish() {
  acting.value = true
  try {
    const updated = await publishHardwareVersion(versionId, { version: version.value.version }, createIdempotencyKey('w49-pub'))
    version.value = updated
    ElMessage.success('版本已发布')
  } catch (error) {
    notifyApiError(error)
  } finally {
    acting.value = false
  }
}

async function deprecate() {
  acting.value = true
  try {
    const updated = await deprecateHardwareVersion(versionId, { version: version.value.version }, createIdempotencyKey('w49-dep'))
    version.value = updated
    ElMessage.success('版本已废弃')
  } catch (error) {
    notifyApiError(error)
  } finally {
    acting.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.hardware-version-detail-page {
  display: flex;
  flex-direction: column;
  gap: var(--usn-space-3);
}

.back-button {
  margin-bottom: var(--usn-space-2);
}

.summary-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
  gap: var(--usn-space-3);
}

.summary-item {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.summary-item--full {
  grid-column: 1 / -1;
}

.summary-label {
  font-size: 12px;
  color: var(--usn-ink-500);
}

.summary-value {
  font-size: 14px;
  color: var(--usn-ink-900);
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
</style>
