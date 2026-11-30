<template>
  <div class="maintenance-list-page">
    <header class="page-header">
      <div>
        <h1 class="page-title">维护记录</h1>
        <p class="text-help muted">维护期间资产禁止借出；完成动作包含验收，去向为入库或管理员确认退役。</p>
      </div>
      <div class="page-header__actions page-header__actions--wrap">
        <el-button plain :icon="Goods" @click="router.push('/assets')">资产列表</el-button>
        <el-button plain :icon="Tickets" @click="router.push('/asset-loans')">借用队列</el-button>
      </div>
    </header>

    <MockStateBanner />

    <RegionState
      v-if="!canAccessAssets()"
      state="permission"
      variant="section"
      description="当前账号无权访问维护记录"
      sub-title="请使用实验室成员、库存管理员、老师或系统管理员账号登录"
    />

    <RegionState v-else-if="loading" state="loading" variant="section" description="正在加载维护记录" />

    <RegionState
      v-else-if="loadError"
      state="error"
      variant="section"
      description="维护记录加载失败"
      :error-message="`${loadError}${loadTraceId ? ` · traceId ${loadTraceId}` : ''}`"
      @retry="load"
    />

    <template v-else>
      <section class="filter-panel data-panel">
        <div class="filter-grid">
          <label class="filter-field">
            <span>关键词</span>
            <el-input v-model="filters.keyword" clearable placeholder="维护单号 / 资产 / 问题描述" @keyup.enter="search" />
          </label>
          <label class="filter-field">
            <span>状态</span>
            <el-select v-model="filters.status" clearable placeholder="全部状态" style="width: 100%">
              <el-option v-for="(meta, value) in MAINTENANCE_STATUS_META" :key="value" :label="meta.label" :value="value" />
            </el-select>
          </label>
          <label class="filter-field">
            <span>类型</span>
            <el-select v-model="filters.type" clearable placeholder="全部类型" style="width: 100%">
              <el-option v-for="(meta, value) in MAINTENANCE_TYPE_META" :key="value" :label="meta.label" :value="value" />
            </el-select>
          </label>
          <label class="filter-field">
            <span>资产 ID</span>
            <el-input v-model="filters.assetId" clearable placeholder="可选，精确筛选" />
          </label>
        </div>
        <div class="filter-actions">
          <el-button type="primary" @click="search">查询</el-button>
          <el-button @click="resetFilters">重置</el-button>
        </div>
      </section>

      <section class="data-panel">
        <header class="list-panel__header">
          <div>
            <h2 class="section-title">维护列表</h2>
            <p class="text-help muted">共 {{ total }} 条 · 第 {{ page }} 页</p>
          </div>
        </header>

        <div v-if="!list.length" class="empty-block">
          <el-empty description="暂无维护记录">
            <el-button v-if="hasFilters" @click="resetFilters">清空筛选</el-button>
            <el-button v-else type="primary" @click="router.push('/assets')">去资产详情登记维护</el-button>
          </el-empty>
        </div>

        <template v-else>
          <el-table class="desktop-only" :data="list" row-key="id" stripe @row-click="goDetail">
            <el-table-column label="维护单号" min-width="180">
              <template #default="{ row }">
                <el-button text type="primary" class="link-button" @click.stop="goDetail(row)">{{ row.maintenanceNo }}</el-button>
              </template>
            </el-table-column>
            <el-table-column label="资产" min-width="200" show-overflow-tooltip>
              <template #default="{ row }">
                <strong>{{ row.assetName }}</strong>
                <span class="text-help muted"> · {{ row.assetNo }}</span>
              </template>
            </el-table-column>
            <el-table-column label="类型" width="100">
              <template #default="{ row }"><el-tag size="small" effect="plain">{{ maintenanceTypeMeta(row.type).label }}</el-tag></template>
            </el-table-column>
            <el-table-column label="状态" width="120">
              <template #default="{ row }"><AssetStatusTag :value="row.status" kind="maintenance" size="small" /></template>
            </el-table-column>
            <el-table-column label="处理人" width="110">
              <template #default="{ row }">{{ row.assignedToName || '未指派' }}</template>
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

          <div class="mobile-only mobile-cards">
            <article v-for="row in list" :key="row.id" class="mobile-card" @click="goDetail(row)">
              <div class="mobile-card__top">
                <strong>{{ row.assetName }}</strong>
                <AssetStatusTag :value="row.status" kind="maintenance" size="small" />
              </div>
              <p class="text-help muted">{{ row.maintenanceNo }}</p>
              <div class="mobile-card__meta">
                <span>{{ maintenanceTypeMeta(row.type).label }}</span>
                <span>{{ row.assignedToName || '未指派' }}</span>
              </div>
              <div class="mobile-card__foot">
                <span class="text-help muted">{{ row.result ? maintenanceResultMeta(row.result).label : '未完成' }}</span>
                <span class="text-help muted">v{{ row.version }}</span>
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
import { useRoute, useRouter } from 'vue-router'
import { Goods, Tickets } from '@element-plus/icons-vue'
import MockStateBanner from '@/components/MockStateBanner.vue'
import RegionState from '@/components/RegionState.vue'
import AssetStatusTag from '@/components/assets/AssetStatusTag.vue'
import {
  MAINTENANCE_STATUS_META,
  MAINTENANCE_TYPE_META,
  canAccessAssets,
  listAssetMaintenances,
  maintenanceResultMeta,
  maintenanceTypeMeta,
  normalizePage
} from '@/api/assetLoanMaintenance'
import { normalizeApiError, notifyApiError, errorTraceId } from '@/utils/apiError'
import { buildQueryWithoutEmpty, formatDateTime } from '@/utils/format'

const route = useRoute()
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
  type: '',
  assetId: route.query.assetId ? String(route.query.assetId) : ''
})

const hasFilters = computed(() => Boolean(filters.keyword || filters.status || filters.type || filters.assetId))

async function load() {
  loading.value = true
  loadError.value = ''
  loadTraceId.value = ''
  try {
    const response = await listAssetMaintenances(buildQueryWithoutEmpty({
      keyword: filters.keyword,
      status: filters.status,
      type: filters.type,
      assetId: filters.assetId,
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
  filters.type = ''
  filters.assetId = ''
  page.value = 1
  load()
}

function onPageSizeChange(size) {
  pageSize.value = size
  page.value = 1
  load()
}

function goDetail(row) {
  router.push(`/asset-maintenances/${row.id}`)
}

onMounted(load)
</script>

<style scoped>
.maintenance-list-page {
  display: flex;
  flex-direction: column;
  gap: var(--usn-space-3);
}
</style>
