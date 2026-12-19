<template>
  <div class="stocktake-list-page">
    <header class="page-header">
      <div>
        <h1 class="page-title">资源盘点</h1>
        <p class="text-help muted">
          锁账面快照 → 本人实盘录入提交 → 另一名库存管理员或管理员独立双签复核。仅 POSTED 入账，驳回重建。
        </p>
      </div>
      <div class="page-header__actions page-header__actions--wrap">
        <el-button v-if="canCreate" type="primary" :icon="Plus" @click="goCreate">新建盘点</el-button>
      </div>
    </header>

    <MockStateBanner />

    <RegionState
      v-if="!canAccess"
      state="permission"
      variant="section"
      description="当前账号无权访问盘点"
      sub-title="盘点仅对库存管理员与系统管理员开放；普通成员沿用既有库存汇总与本人领用视图"
    />

    <RegionState
      v-else-if="loading"
      state="loading"
      variant="section"
      description="正在加载盘点单列表"
    />

    <RegionState
      v-else-if="loadError"
      state="error"
      variant="section"
      description="盘点单列表加载失败"
      :error-message="`${loadError}${loadTraceId ? ` · traceId ${loadTraceId}` : ''}`"
      @retry="load"
    />

    <template v-else>
      <section class="filter-panel data-panel">
        <div class="filter-grid">
          <label class="filter-field">
            <span>状态</span>
            <el-select v-model="filters.status" clearable placeholder="全部状态" style="width: 100%">
              <el-option
                v-for="(meta, status) in STOCKTAKE_STATUS_META"
                :key="status"
                :label="meta.label"
                :value="status"
              />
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
            <h2 class="section-title">盘点单</h2>
            <p class="text-help muted">共 {{ total }} 条 · 第 {{ page }} 页 · 每页 {{ pageSize }} 条</p>
          </div>
          <el-tag v-if="filters.status" type="warning" effect="plain">
            {{ stocktakeStatusMeta(filters.status).label }}筛选
          </el-tag>
        </header>

        <div v-if="!list.length" class="empty-block">
          <el-empty description="暂无盘点单">
            <el-button v-if="canCreate" type="primary" @click="goCreate">新建盘点</el-button>
          </el-empty>
        </div>

        <el-table v-else :data="list" row-key="id" stripe @row-click="goDetail">
          <el-table-column prop="id" label="单号" width="90" />
          <el-table-column label="状态" width="120">
            <template #default="{ row }">
              <el-tag :type="stocktakeStatusMeta(row.status).tagType">
                {{ stocktakeStatusMeta(row.status).label }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="盘点人" width="140">
            <template #default="{ row }">#{{ row.counterId }}</template>
          </el-table-column>
          <el-table-column label="复核人" width="140">
            <template #default="{ row }">
              <span v-if="row.reviewerId">#{{ row.reviewerId }}</span>
              <span v-else class="muted">待复核</span>
            </template>
          </el-table-column>
          <el-table-column label="版本" prop="version" width="80" />
          <el-table-column label="复核意见" min-width="180" show-overflow-tooltip>
            <template #default="{ row }">
              <span v-if="row.reviewNote">{{ row.reviewNote }}</span>
              <span v-else class="muted">—</span>
            </template>
          </el-table-column>
        </el-table>

        <div v-if="total > pageSize" class="pager">
          <el-pagination
            layout="prev, pager, next"
            :total="total"
            :page-size="pageSize"
            :current-page="page"
            @current-change="onPageChange"
          />
        </div>
      </section>
    </template>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { Plus } from '@element-plus/icons-vue'
import MockStateBanner from '@/components/MockStateBanner.vue'
import RegionState from '@/components/RegionState.vue'
import { ElMessage } from 'element-plus'
import {
  STOCKTAKE_STATUS_META,
  stocktakeStatusMeta,
  listStocktakes,
  canAccessStocktake,
  canCreateStocktake
} from '@/api/inventoryStocktake'
import { normalizeApiError } from '@/utils/apiError'

const router = useRouter()

const loading = ref(false)
const loadError = ref('')
const loadTraceId = ref('')
const list = ref([])
const total = ref(0)
const page = ref(1)
const pageSize = ref(20)
const filters = ref({ status: '' })

const canAccess = computed(() => canAccessStocktake())
const canCreate = computed(() => canCreateStocktake())

async function load() {
  loading.value = true
  loadError.value = ''
  loadTraceId.value = ''
  try {
    const data = await listStocktakes({ page: page.value, pageSize: pageSize.value, status: filters.value.status || undefined })
    list.value = data.items || []
    total.value = data.total || 0
  } catch (err) {
    const norm = normalizeApiError(err)
    loadError.value = norm.msg
    loadTraceId.value = norm.traceId
    if (!canAccess.value) loadError.value = '无权访问盘点列表'
  } finally {
    loading.value = false
  }
}

function search() {
  page.value = 1
  load()
}

function resetFilters() {
  filters.value = { status: '' }
  search()
}

function onPageChange(p) {
  page.value = p
  load()
}

function goDetail(row) {
  router.push({ path: `/inventory/stocktakes/${row.id}` })
}

function goCreate() {
  router.push({ path: '/inventory/stocktakes/new' })
}

onMounted(() => {
  if (canAccess.value) load()
})
</script>

<style scoped>
.stocktake-list-page {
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
.page-header__actions--wrap {
  flex-wrap: wrap;
}
.filter-panel,
.list-panel {
  padding: var(--usn-space-4);
}
.filter-grid {
  display: flex;
  gap: var(--usn-space-3);
  flex-wrap: wrap;
}
.filter-field {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 200px;
}
.filter-field span {
  font-size: 13px;
  color: var(--usn-text-secondary);
}
.filter-actions {
  margin-top: var(--usn-space-3);
  display: flex;
  gap: var(--usn-space-2);
}
.list-panel__header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: var(--usn-space-3);
}
.empty-block {
  padding: var(--usn-space-6) 0;
}
.pager {
  margin-top: var(--usn-space-3);
  display: flex;
  justify-content: flex-end;
}
.muted {
  color: var(--usn-text-secondary);
}
</style>
