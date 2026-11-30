<template>
  <div class="loan-list-page">
    <header class="page-header">
      <div>
        <h1 class="page-title">借用队列</h1>
        <p class="text-help muted">申请不改变资产状态；库管确认交接后才进入借出；逾期由数据库时间派生。</p>
      </div>
      <div class="page-header__actions page-header__actions--wrap">
        <el-button plain :icon="Goods" @click="router.push('/assets')">资产列表</el-button>
        <el-button plain :icon="Setting" @click="router.push('/asset-maintenances')">维护记录</el-button>
      </div>
    </header>

    <MockStateBanner />

    <RegionState
      v-if="!canAccessAssets()"
      state="permission"
      variant="section"
      description="当前账号无权访问借用队列"
      sub-title="请使用实验室成员、库存管理员、老师或系统管理员账号登录"
    />

    <RegionState v-else-if="loading" state="loading" variant="section" description="正在加载借用队列" />

    <RegionState
      v-else-if="loadError"
      state="error"
      variant="section"
      description="借用队列加载失败"
      :error-message="`${loadError}${loadTraceId ? ` · traceId ${loadTraceId}` : ''}`"
      @retry="load"
    />

    <template v-else>
      <section class="filter-panel data-panel">
        <div class="filter-grid">
          <label class="filter-field">
            <span>关键词</span>
            <el-input v-model="filters.keyword" clearable placeholder="借用单号 / 资产 / 借用人 / 用途" @keyup.enter="search" />
          </label>
          <label class="filter-field">
            <span>状态</span>
            <el-select v-model="filters.status" clearable placeholder="全部状态" style="width: 100%">
              <el-option v-for="(meta, value) in LOAN_STATUS_META" :key="value" :label="meta.label" :value="value" />
            </el-select>
          </label>
          <label class="filter-field">
            <span>资产 ID</span>
            <el-input v-model="filters.assetId" clearable placeholder="可选，精确筛选" />
          </label>
          <label class="filter-field filter-field--switch">
            <span>逾期</span>
            <el-switch v-model="filters.overdue" active-text="仅看逾期" />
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
            <h2 class="section-title">借用记录</h2>
            <p class="text-help muted">共 {{ total }} 条 · 第 {{ page }} 页</p>
          </div>
          <el-tag v-if="!canHandover()" type="info" effect="plain">成员仅可见本人借用</el-tag>
        </header>

        <div v-if="!list.length" class="empty-block">
          <el-empty description="暂无借用记录">
            <el-button v-if="hasFilters" @click="resetFilters">清空筛选</el-button>
            <el-button v-else type="primary" @click="router.push('/assets')">去资产列表申请</el-button>
          </el-empty>
        </div>

        <template v-else>
          <el-table class="desktop-only" :data="list" row-key="id" stripe @row-click="goDetail">
            <el-table-column label="借用单号" min-width="180">
              <template #default="{ row }">
                <el-button text type="primary" class="link-button" @click.stop="goDetail(row)">{{ row.loanNo }}</el-button>
              </template>
            </el-table-column>
            <el-table-column label="资产" min-width="200" show-overflow-tooltip>
              <template #default="{ row }">
                <strong>{{ row.assetName }}</strong>
                <span class="text-help muted"> · {{ row.assetNo }}</span>
              </template>
            </el-table-column>
            <el-table-column label="借用人" width="110">
              <template #default="{ row }">{{ row.borrowerName || `用户 ${row.borrowerUserId}` }}</template>
            </el-table-column>
            <el-table-column label="用途" min-width="160" show-overflow-tooltip>
              <template #default="{ row }">{{ row.purpose }}</template>
            </el-table-column>
            <el-table-column label="状态" width="130">
              <template #default="{ row }"><AssetStatusTag :value="row.status" kind="loan" size="small" /></template>
            </el-table-column>
            <el-table-column label="应还时间" width="170">
              <template #default="{ row }">{{ formatDateTime(row.dueAt) }}</template>
            </el-table-column>
            <el-table-column label="逾期" width="130">
              <template #default="{ row }">
                <el-tag v-if="row.overdue" type="danger" size="small">{{ formatOverdueDuration(row.overdueDurationMinutes) }}</el-tag>
                <span v-else class="text-help muted">否</span>
              </template>
            </el-table-column>
            <el-table-column label="version" width="80" align="center">
              <template #default="{ row }">v{{ row.version }}</template>
            </el-table-column>
          </el-table>

          <div class="mobile-only mobile-cards">
            <article v-for="row in list" :key="row.id" class="mobile-card" @click="goDetail(row)">
              <div class="mobile-card__top">
                <strong>{{ row.assetName }}</strong>
                <AssetStatusTag :value="row.status" kind="loan" size="small" />
              </div>
              <p class="text-help muted">{{ row.loanNo }}</p>
              <div class="mobile-card__meta">
                <span>{{ row.borrowerName || '—' }}</span>
                <span>{{ formatDateTime(row.dueAt) }}</span>
              </div>
              <div class="mobile-card__foot">
                <el-tag v-if="row.overdue" type="danger" size="small">{{ formatOverdueDuration(row.overdueDurationMinutes) }}</el-tag>
                <span v-else class="text-help muted">未逾期</span>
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
import { Goods, Setting } from '@element-plus/icons-vue'
import MockStateBanner from '@/components/MockStateBanner.vue'
import RegionState from '@/components/RegionState.vue'
import AssetStatusTag from '@/components/assets/AssetStatusTag.vue'
import {
  LOAN_STATUS_META,
  canAccessAssets,
  canHandover,
  formatOverdueDuration,
  listAssetLoans,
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
  assetId: route.query.assetId ? String(route.query.assetId) : '',
  overdue: false
})

const hasFilters = computed(() => Boolean(filters.keyword || filters.status || filters.assetId || filters.overdue))

async function load() {
  loading.value = true
  loadError.value = ''
  loadTraceId.value = ''
  try {
    const response = await listAssetLoans(buildQueryWithoutEmpty({
      keyword: filters.keyword,
      status: filters.status,
      assetId: filters.assetId,
      overdue: filters.overdue ? true : '',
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
  filters.assetId = ''
  filters.overdue = false
  page.value = 1
  load()
}

function onPageSizeChange(size) {
  pageSize.value = size
  page.value = 1
  load()
}

function goDetail(row) {
  router.push(`/asset-loans/${row.id}`)
}

onMounted(load)
</script>

<style scoped>
.loan-list-page {
  display: flex;
  flex-direction: column;
  gap: var(--usn-space-3);
}

.filter-field--switch {
  justify-content: flex-end;
}
</style>
