<template>
  <div class="asset-list-page">
    <header class="page-header">
      <div>
        <h1 class="page-title">实验室资产</h1>
        <p class="text-help muted">
          独立编号的仪器与设备：借用、归还、维护、退役全程可追溯；不按数量扣减，不与消耗品领用混用。
        </p>
      </div>
      <div class="page-header__actions page-header__actions--wrap">
        <el-button plain :icon="Tickets" @click="go('/asset-loans')">借用队列</el-button>
        <el-button plain :icon="Setting" @click="go('/asset-maintenances')">维护记录</el-button>
        <el-button v-if="canManageAssets()" plain :icon="Share" @click="go('/asset-categories')">分类管理</el-button>
        <el-button v-if="canConvertInventory()" plain :icon="Box" @click="openConvert">库存转资产</el-button>
        <el-button v-if="canManageAssets()" type="primary" :icon="Plus" @click="goCreate">新建资产</el-button>
      </div>
    </header>

    <MockStateBanner />

    <RegionState
      v-if="!canAccessAssets()"
      state="permission"
      variant="section"
      description="当前账号无权访问实验室资产"
      sub-title="请使用实验室成员、库存管理员、老师或系统管理员账号登录"
    />

    <RegionState
      v-else-if="loading"
      state="loading"
      variant="section"
      description="正在加载资产列表"
    />

    <RegionState
      v-else-if="loadError"
      state="error"
      variant="section"
      description="资产列表加载失败"
      :error-message="`${loadError}${loadTraceId ? ` · traceId ${loadTraceId}` : ''}`"
      @retry="load"
    />

    <template v-else>
      <section class="filter-panel data-panel">
        <div class="filter-grid">
          <label class="filter-field">
            <span>关键词</span>
            <el-input v-model="filters.keyword" clearable placeholder="资产编号 / 名称 / 型号 / 序列号" @keyup.enter="search" />
          </label>
          <label class="filter-field">
            <span>分类</span>
            <el-select v-model="filters.categoryId" clearable placeholder="全部分类" style="width: 100%">
              <el-option v-for="category in categories" :key="category.id" :label="category.name" :value="category.id" />
            </el-select>
          </label>
          <label class="filter-field">
            <span>状态</span>
            <el-select v-model="filters.status" clearable placeholder="全部状态" style="width: 100%">
              <el-option v-for="(meta, status) in ASSET_STATUS_META" :key="status" :label="meta.label" :value="status" />
            </el-select>
          </label>
          <label class="filter-field">
            <span>可用性</span>
            <el-select v-model="filters.availability" clearable placeholder="全部可用性" style="width: 100%">
              <el-option v-for="(meta, value) in ASSET_AVAILABILITY_META" :key="value" :label="meta.label" :value="value" />
            </el-select>
          </label>
          <label class="filter-field">
            <span>排序</span>
            <el-select v-model="filters.sort" style="width: 100%">
              <el-option label="最近更新优先" value="updateTime,desc" />
              <el-option label="编号升序" value="assetNo,asc" />
              <el-option label="采购日期优先" value="purchaseDate,desc" />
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
            <h2 class="section-title">资产列表</h2>
            <p class="text-help muted">共 {{ total }} 条 · 第 {{ page }} 页 · 每页 {{ pageSize }} 条</p>
          </div>
          <el-tag v-if="filters.status" type="warning" effect="plain">{{ assetStatusMeta(filters.status).label }}筛选</el-tag>
        </header>

        <div v-if="!list.length" class="empty-block">
          <el-empty description="暂无资产">
            <el-button v-if="hasFilters" @click="resetFilters">清空筛选</el-button>
            <el-button v-else-if="canManageAssets()" type="primary" @click="goCreate">新建资产</el-button>
          </el-empty>
        </div>

        <template v-else>
          <el-table class="desktop-only" :data="list" row-key="id" stripe @row-click="goDetail">
            <el-table-column label="资产编号" min-width="160">
              <template #default="{ row }">
                <el-button text type="primary" class="link-button" @click.stop="goDetail(row)">{{ row.assetNo }}</el-button>
              </template>
            </el-table-column>
            <el-table-column label="名称" min-width="200" show-overflow-tooltip>
              <template #default="{ row }">
                <strong>{{ row.name }}</strong>
                <span v-if="row.model" class="text-help muted"> · {{ row.model }}</span>
              </template>
            </el-table-column>
            <el-table-column label="分类" width="120">
              <template #default="{ row }">{{ row.categoryName || '—' }}</template>
            </el-table-column>
            <el-table-column label="状态" width="110">
              <template #default="{ row }"><AssetStatusTag :value="row.status" kind="asset" size="small" /></template>
            </el-table-column>
            <el-table-column label="可用性" width="110">
              <template #default="{ row }"><AssetStatusTag :value="row.availability" kind="availability" size="small" /></template>
            </el-table-column>
            <el-table-column label="位置" min-width="150" show-overflow-tooltip>
              <template #default="{ row }">{{ row.location || '—' }}</template>
            </el-table-column>
            <el-table-column label="责任人" width="110">
              <template #default="{ row }">{{ row.responsibleUserName || `用户 ${row.responsibleUserId}` }}</template>
            </el-table-column>
            <el-table-column v-if="canViewAssetCost()" label="采购价" width="120" align="right">
              <template #default="{ row }">{{ formatMoney(row.purchasePrice) }}</template>
            </el-table-column>
            <el-table-column label="最近更新" width="170">
              <template #default="{ row }">{{ formatDateTime(row.updateTime) }}</template>
            </el-table-column>
            <el-table-column label="version" width="90" align="center">
              <template #default="{ row }"><span class="version-text">v{{ row.version }}</span></template>
            </el-table-column>
          </el-table>

          <div class="mobile-only mobile-cards">
            <article v-for="row in list" :key="row.id" class="mobile-card" @click="goDetail(row)">
              <div class="mobile-card__top">
                <strong>{{ row.name }}</strong>
                <AssetStatusTag :value="row.status" kind="asset" size="small" />
              </div>
              <p class="text-help muted">{{ row.assetNo }} · v{{ row.version }}</p>
              <div class="mobile-card__meta">
                <span>{{ row.categoryName || '未分类' }}</span>
                <span>{{ row.location || '位置未知' }}</span>
              </div>
              <div class="mobile-card__foot">
                <AssetStatusTag :value="row.availability" kind="availability" size="small" />
                <span class="text-help muted">{{ row.responsibleUserName || '—' }}</span>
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

    <el-dialog v-model="convertVisible" title="库存转资产" width="520px">
      <el-alert type="info" :closable="false" show-icon title="一次性把 1 件未预占库存转为独立资产；不支持反向转库存。" />
      <el-form :model="convertForm" label-width="96px" class="dialog-form">
        <el-form-item label="批次 ID" required>
          <el-input v-model="convertForm.batchId" placeholder="W46 未预占可用批次 ID" />
        </el-form-item>
        <el-form-item label="资产名称" required>
          <el-input v-model="convertForm.name" maxlength="120" />
        </el-form-item>
        <el-form-item label="分类" required>
          <el-select v-model="convertForm.categoryId" placeholder="选择分类" style="width: 100%">
            <el-option v-for="category in activeCategories" :key="category.id" :label="category.name" :value="category.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="存放位置" required>
          <el-input v-model="convertForm.location" maxlength="200" />
        </el-form-item>
        <el-form-item label="责任人" required>
          <el-input v-model="convertForm.responsibleUserId" placeholder="用户 ID" />
        </el-form-item>
        <el-form-item label="来源">
          <el-select v-model="convertForm.purchaseSource" style="width: 100%">
            <el-option v-for="(meta, value) in PURCHASE_SOURCE_META" :key="value" :label="meta.label" :value="value" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="convertVisible = false">取消</el-button>
        <el-button type="primary" :loading="converting" @click="submitConvert">确认转换</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Box, Plus, Setting, Share, Tickets } from '@element-plus/icons-vue'
import MockStateBanner from '@/components/MockStateBanner.vue'
import RegionState from '@/components/RegionState.vue'
import AssetStatusTag from '@/components/assets/AssetStatusTag.vue'
import {
  ASSET_AVAILABILITY_META,
  ASSET_STATUS_META,
  PURCHASE_SOURCE_META,
  assetStatusMeta,
  canAccessAssets,
  canConvertInventory,
  canManageAssets,
  canViewAssetCost,
  createAssetFromInventory,
  formatMoney,
  listAssetCategories,
  listAssets,
  normalizePage
} from '@/api/assetLoanMaintenance'
import { normalizeApiError, notifyApiError, errorTraceId } from '@/utils/apiError'
import { buildQueryWithoutEmpty, formatDateTime } from '@/utils/format'
import { createIdempotencyKey } from '@/utils/idempotency'

const router = useRouter()

const loading = ref(false)
const loadError = ref('')
const loadTraceId = ref('')
const list = ref([])
const total = ref(0)
const page = ref(1)
const pageSize = ref(20)
const categories = ref([])

const filters = reactive({
  keyword: '',
  categoryId: '',
  status: '',
  availability: '',
  sort: 'updateTime,desc'
})

const hasFilters = computed(() => Boolean(filters.keyword || filters.categoryId || filters.status || filters.availability))
const activeCategories = computed(() => categories.value.filter((item) => item.status === 'ACTIVE'))

const convertVisible = ref(false)
const converting = ref(false)
const convertForm = reactive({
  batchId: '',
  name: '',
  categoryId: '',
  location: '',
  responsibleUserId: '',
  purchaseSource: 'PURCHASE'
})

function go(path) {
  router.push(path)
}
function goCreate() {
  router.push('/assets/new')
}
function goDetail(row) {
  router.push(`/assets/${row.id}`)
}

async function loadCategories() {
  try {
    const response = await listAssetCategories()
    categories.value = response?.items || []
  } catch {
    categories.value = []
  }
}

async function load() {
  loading.value = true
  loadError.value = ''
  loadTraceId.value = ''
  try {
    const [sortBy, sortOrder] = filters.sort.split(',')
    const response = await listAssets(buildQueryWithoutEmpty({
      keyword: filters.keyword,
      categoryId: filters.categoryId,
      status: filters.status,
      availability: filters.availability,
      sortBy,
      sortOrder,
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
  filters.categoryId = ''
  filters.status = ''
  filters.availability = ''
  filters.sort = 'updateTime,desc'
  page.value = 1
  load()
}

function onPageSizeChange(size) {
  pageSize.value = size
  page.value = 1
  load()
}

function openConvert() {
  convertForm.batchId = ''
  convertForm.name = ''
  convertForm.categoryId = ''
  convertForm.location = ''
  convertForm.responsibleUserId = ''
  convertForm.purchaseSource = 'PURCHASE'
  convertVisible.value = true
}

async function submitConvert() {
  converting.value = true
  try {
    const asset = await createAssetFromInventory({
      batchId: convertForm.batchId,
      name: convertForm.name,
      categoryId: convertForm.categoryId,
      location: convertForm.location,
      responsibleUserId: convertForm.responsibleUserId,
      purchaseSource: convertForm.purchaseSource
    }, createIdempotencyKey('w47-convert'))
    convertVisible.value = false
    router.push(`/assets/${asset.id}`)
  } catch (error) {
    notifyApiError(error)
  } finally {
    converting.value = false
  }
}

onMounted(async () => {
  await loadCategories()
  load()
})
</script>

<style scoped>
.asset-list-page {
  display: flex;
  flex-direction: column;
  gap: var(--usn-space-3);
}

.page-header__actions--wrap {
  flex-wrap: wrap;
}

.dialog-form {
  margin-top: var(--usn-space-3);
}
</style>
