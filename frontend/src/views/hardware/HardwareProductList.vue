<template>
  <div class="hardware-product-list-page">
    <header class="page-header">
      <div>
        <h1 class="page-title">自研硬件产品</h1>
        <p class="text-help muted">
          硬件产品字段与版本档案：产品可被项目关联；版本发布后内容不可改、废弃不破坏既有项目引用。BOM、打板、装配与板卡实例在后续周次。
        </p>
      </div>
      <div class="page-header__actions page-header__actions--wrap">
        <el-button v-if="canManageHardware()" type="primary" :icon="Plus" @click="goCreate">新建产品</el-button>
      </div>
    </header>

    <MockStateBanner />

    <RegionState
      v-if="!canAccessHardware()"
      state="permission"
      variant="section"
      description="当前账号无权访问自研硬件"
      sub-title="请使用实验室成员、老师、库存管理员或系统管理员账号登录"
    />

    <RegionState
      v-else-if="loading"
      state="loading"
      variant="section"
      description="正在加载硬件产品列表"
    />

    <RegionState
      v-else-if="loadError"
      state="error"
      variant="section"
      description="硬件产品列表加载失败"
      :error-message="`${loadError}${loadTraceId ? ` · traceId ${loadTraceId}` : ''}`"
      @retry="load"
    />

    <template v-else>
      <section class="filter-panel data-panel">
        <div class="filter-grid">
          <label class="filter-field">
            <span>关键词</span>
            <el-input v-model="filters.keyword" clearable placeholder="产品编码 / 名称 / 描述" @keyup.enter="search" />
          </label>
          <label class="filter-field">
            <span>状态</span>
            <el-select v-model="filters.status" clearable placeholder="全部状态" style="width: 100%">
              <el-option v-for="(meta, status) in PRODUCT_STATUS_META" :key="status" :label="meta.label" :value="status" />
            </el-select>
          </label>
          <label class="filter-field">
            <span>分类</span>
            <el-select v-model="filters.category" clearable placeholder="全部分类" style="width: 100%">
              <el-option v-for="(meta, value) in PRODUCT_CATEGORY_META" :key="value" :label="meta.label" :value="value" />
            </el-select>
          </label>
        </div>
        <div class="filter-actions">
          <el-button type="primary" @click="search">查询</el-button>
          <el-button @click="resetFilters">重置</el-button>
        </div>
      </section>

      <section class="list-panel data-panel">
        <header class="list-panel__header">
          <div>
            <h2 class="section-title">产品列表</h2>
            <p class="text-help muted">共 {{ total }} 条 · 第 {{ page }} 页 · 每页 {{ pageSize }} 条</p>
          </div>
          <el-tag v-if="filters.status" type="warning" effect="plain">{{ productStatusMeta(filters.status).label }}筛选</el-tag>
        </header>

        <div v-if="!list.length" class="empty-block">
          <el-empty description="暂无硬件产品">
            <el-button v-if="hasFilters" @click="resetFilters">清空筛选</el-button>
            <el-button v-else-if="canManageHardware()" type="primary" @click="goCreate">新建产品</el-button>
          </el-empty>
        </div>

        <template v-else>
          <el-table class="desktop-only" :data="filteredList" row-key="id" stripe @row-click="goDetail">
            <el-table-column label="产品编码" min-width="140">
              <template #default="{ row }">
                <el-button text type="primary" class="link-button" @click.stop="goDetail(row)">{{ row.productCode }}</el-button>
              </template>
            </el-table-column>
            <el-table-column label="名称" min-width="220" show-overflow-tooltip>
              <template #default="{ row }"><strong>{{ row.name }}</strong></template>
            </el-table-column>
            <el-table-column label="分类" width="130">
              <template #default="{ row }">{{ productCategoryMeta(row.category).label }}</template>
            </el-table-column>
            <el-table-column label="状态" width="100">
              <template #default="{ row }">
                <el-tag :type="productStatusMeta(row.status).tagType" size="small">{{ productStatusMeta(row.status).label }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="关联项目" min-width="160" show-overflow-tooltip>
              <template #default="{ row }">{{ row.projectName || '未关联' }}</template>
            </el-table-column>
            <el-table-column label="负责人" width="120">
              <template #default="{ row }">{{ row.ownerName || '—' }}</template>
            </el-table-column>
            <el-table-column label="最近更新" width="170">
              <template #default="{ row }">{{ formatDateTime(row.updateTime) }}</template>
            </el-table-column>
            <el-table-column label="version" width="90" align="center">
              <template #default="{ row }"><span class="version-text">v{{ row.version }}</span></template>
            </el-table-column>
          </el-table>

          <div class="mobile-only mobile-cards">
            <article v-for="row in filteredList" :key="row.id" class="mobile-card" @click="goDetail(row)">
              <div class="mobile-card__top">
                <strong>{{ row.name }}</strong>
                <el-tag :type="productStatusMeta(row.status).tagType" size="small">{{ productStatusMeta(row.status).label }}</el-tag>
              </div>
              <p class="text-help muted">{{ row.productCode }} · v{{ row.version }}</p>
              <div class="mobile-card__meta">
                <span>{{ productCategoryMeta(row.category).label }}</span>
                <span>{{ row.projectName || '未关联项目' }}</span>
              </div>
              <div class="mobile-card__foot">
                <span class="text-help muted">{{ row.ownerName || '—' }}</span>
              </div>
            </article>
          </div>

          <footer class="table-footer">
            <el-pagination
              v-model:current-page="page"
              v-model:page-size="pageSize"
              :page-sizes="[10, 20, 50]"
              :total="total"
              layout="total, sizes, prev, pager, next"
              background
              @current-change="load"
              @size-change="onPageSizeChange"
            />
          </footer>
        </template>
      </section>
    </template>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Plus } from '@element-plus/icons-vue'
import MockStateBanner from '@/components/MockStateBanner.vue'
import RegionState from '@/components/RegionState.vue'
import {
  PRODUCT_STATUS_META,
  PRODUCT_CATEGORY_META,
  productStatusMeta,
  productCategoryMeta,
  canAccessHardware,
  canManageHardware,
  listHardwareProducts,
  normalizePage
} from '@/api/hardwareProduct'
import { normalizeApiError, notifyApiError, errorTraceId } from '@/utils/apiError'
import { buildQueryWithoutEmpty, formatDateTime } from '@/utils/format'

const router = useRouter()

const loading = ref(false)
const loadError = ref('')
const loadTraceId = ref('')
const list = ref([])
const total = ref(0)
const page = ref(1)
const pageSize = ref(20)

const filters = reactive({
  keyword: '',
  status: '',
  category: ''
})

const hasFilters = computed(() => Boolean(filters.keyword || filters.status || filters.category))

// 前端兜底过滤分类（后端按 status/keyword 过滤；分类在列表字段内客户端过滤即可）
const filteredList = computed(() => {
  if (!filters.category) return list.value
  return list.value.filter((item) => item.category === filters.category)
})

function goCreate() {
  router.push('/hardware/products/new')
}
function goDetail(row) {
  router.push(`/hardware/products/${row.id}`)
}

async function load() {
  loading.value = true
  loadError.value = ''
  loadTraceId.value = ''
  try {
    const response = await listHardwareProducts(buildQueryWithoutEmpty({
      keyword: filters.keyword,
      status: filters.status,
      sort: 'updateTime,desc',
      page: page.value,
      pageSize: pageSize.value
    }))
    const normalized = normalizePage(response)
    list.value = normalized.list
    total.value = normalized.total
  } catch (error) {
    loadError.value = normalizeApiError(error).msg
    loadTraceId.value = errorTraceId(error)
    list.value = []
    total.value = 0
    notifyApiError(error)
  } finally {
    loading.value = false
  }
}

function search() {
  page.value = 1
  load()
}

function resetFilters() {
  filters.keyword = ''
  filters.status = ''
  filters.category = ''
  page.value = 1
  load()
}

function onPageSizeChange(size) {
  pageSize.value = size
  page.value = 1
  load()
}

onMounted(load)
</script>

<style scoped>
.hardware-product-list-page {
  display: flex;
  flex-direction: column;
  gap: var(--usn-space-3);
}

.page-header__actions--wrap {
  flex-wrap: wrap;
}
</style>
