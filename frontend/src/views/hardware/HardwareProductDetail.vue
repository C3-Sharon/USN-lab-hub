<template>
  <div class="hardware-product-detail-page">
    <header class="page-header">
      <div>
        <el-button plain :icon="ArrowLeft" class="back-button" @click="goBack">返回列表</el-button>
        <h1 class="page-title">{{ product?.name || '硬件产品详情' }}</h1>
        <p class="text-help muted">{{ product?.productCode || '—' }}</p>
      </div>
      <div v-if="product" class="page-header__actions page-header__actions--wrap">
        <el-button
          v-if="canManageHardware() && !isRetired"
          type="primary"
          :icon="Edit"
          @click="goEdit"
        >编辑产品</el-button>
        <el-button v-if="canManageHardware() && !isRetired" plain :icon="Plus" @click="goCreateVersion">新建版本</el-button>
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
      description="正在加载硬件产品"
    />

    <RegionState
      v-else-if="notFound"
      state="error"
      variant="section"
      description="硬件产品不存在"
      :sub-title="'该产品可能已被删除，或当前账号无权查看'"
      @retry="load"
    />

    <RegionState
      v-else-if="loadError"
      state="error"
      variant="section"
      description="硬件产品加载失败"
      :error-message="`${loadError}${loadTraceId ? ` · traceId ${loadTraceId}` : ''}`"
      @retry="load"
    />

    <template v-else-if="product">
      <section class="data-panel product-summary">
        <div class="summary-grid">
          <div class="summary-item">
            <span class="summary-label">产品编码</span>
            <span class="summary-value">{{ product.productCode }}</span>
          </div>
          <div class="summary-item">
            <span class="summary-label">分类</span>
            <span class="summary-value">{{ productCategoryMeta(product.category).label }}</span>
          </div>
          <div class="summary-item">
            <span class="summary-label">状态</span>
            <span class="summary-value">
              <el-tag :type="productStatusMeta(product.status).tagType" size="small">{{ productStatusMeta(product.status).label }}</el-tag>
            </span>
          </div>
          <div class="summary-item">
            <span class="summary-label">负责人</span>
            <span class="summary-value">{{ product.ownerName || '—' }}</span>
          </div>
          <div class="summary-item summary-item--full">
            <span class="summary-label">关联项目</span>
            <span class="summary-value">{{ product.projectName || '未关联项目（可在编辑时关联）' }}</span>
          </div>
          <div class="summary-item summary-item--full">
            <span class="summary-label">描述</span>
            <span class="summary-value">{{ product.description || '—' }}</span>
          </div>
          <div class="summary-item">
            <span class="summary-label">最近更新</span>
            <span class="summary-value">{{ formatDateTime(product.updateTime) }}</span>
          </div>
          <div class="summary-item">
            <span class="summary-label">version</span>
            <span class="summary-value"><span class="version-text">v{{ product.version }}</span></span>
          </div>
        </div>
      </section>

      <section class="data-panel versions-panel">
        <header class="list-panel__header">
          <div>
            <h2 class="section-title">版本列表</h2>
            <p class="text-help muted">共 {{ versions.length }} 个版本 · 发布后内容不可改、废弃不破坏既有项目引用</p>
          </div>
        </header>

        <div v-if="versionsLoading" class="inline-loading">
          <el-skeleton :rows="3" animated />
        </div>

        <div v-else-if="!versions.length" class="empty-block">
          <el-empty description="暂无版本">
            <el-button v-if="canManageHardware() && !isRetired" type="primary" @click="goCreateVersion">新建版本</el-button>
          </el-empty>
        </div>

        <template v-else>
          <el-table :data="versions" row-key="id" stripe>
            <el-table-column label="版本号" min-width="110">
              <template #default="{ row }">
                <el-button text type="primary" class="link-button" @click="goVersionDetail(row)">{{ row.versionNo }}</el-button>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="110">
              <template #default="{ row }">
                <el-tag :type="versionStatusMeta(row.status).tagType" size="small">{{ versionStatusMeta(row.status).label }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="发布说明" min-width="260" show-overflow-tooltip>
              <template #default="{ row }">{{ row.releaseNote || '—' }}</template>
            </el-table-column>
            <el-table-column label="发布时间" width="170">
              <template #default="{ row }">{{ formatDateTime(row.publishedAt) }}</template>
            </el-table-column>
            <el-table-column label="操作" width="110" align="center">
              <template #default="{ row }">
                <el-button v-if="row.status === 'DRAFT' && canManageHardware() && !isRetired" text type="primary" size="small" @click="goVersionDetail(row)">编辑</el-button>
              </template>
            </el-table-column>
          </el-table>
        </template>
      </section>
    </template>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowLeft, Edit, Plus } from '@element-plus/icons-vue'
import MockStateBanner from '@/components/MockStateBanner.vue'
import RegionState from '@/components/RegionState.vue'
import {
  productStatusMeta,
  productCategoryMeta,
  versionStatusMeta,
  canAccessHardware,
  canManageHardware,
  getHardwareProduct,
  listHardwareVersions,
  normalizePage
} from '@/api/hardwareProduct'
import { normalizeApiError, notifyApiError, errorTraceId } from '@/utils/apiError'
import { formatDateTime } from '@/utils/format'

const route = useRoute()
const router = useRouter()
const productId = route.params.id

const loading = ref(false)
const loadError = ref('')
const loadTraceId = ref('')
const notFound = ref(false)
const product = ref(null)
const versions = ref([])
const versionsLoading = ref(false)

const isRetired = computed(() => product.value?.status === 'RETIRED')

function goBack() {
  router.push('/hardware/products')
}
function goEdit() {
  router.push(`/hardware/products/${productId}/edit`)
}
function goCreateVersion() {
  router.push(`/hardware/products/${productId}/versions/new`)
}
function goVersionDetail(version) {
  router.push(`/hardware/versions/${version.id}`)
}

async function loadProduct() {
  loading.value = true
  loadError.value = ''
  loadTraceId.value = ''
  notFound.value = false
  try {
    product.value = await getHardwareProduct(productId)
  } catch (error) {
    const normalized = normalizeApiError(error)
    if (normalized.code === 404) {
      notFound.value = true
    } else {
      loadError.value = normalized.msg
      loadTraceId.value = errorTraceId(error)
    }
    product.value = null
    notifyApiError(error)
  } finally {
    loading.value = false
  }
}

async function loadVersions() {
  versionsLoading.value = true
  try {
    const response = await listHardwareVersions({ productId, pageSize: 50 })
    versions.value = normalizePage(response).list
  } catch {
    versions.value = []
  } finally {
    versionsLoading.value = false
  }
}

onMounted(async () => {
  await loadProduct()
  if (product.value) await loadVersions()
})
</script>

<style scoped>
.hardware-product-detail-page {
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

.inline-loading {
  padding: var(--usn-space-3) 0;
}
</style>
