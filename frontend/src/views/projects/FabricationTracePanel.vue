<template>
  <el-drawer
    :model-value="modelValue"
    :title="`追溯 · ${versionNo || ''}`"
    size="min(920px, 100vw)"
    class="trace-drawer"
    destroy-on-close
    @update:model-value="(v) => emit('update:modelValue', v)"
  >
    <div class="trace-context">
      <el-tag size="small" effect="plain">项目 #{{ projectId }}</el-tag>
      <el-tag size="small" effect="plain">产品 #{{ productId }}</el-tag>
      <el-tag size="small" effect="plain">版本 {{ versionNo }} · #{{ versionId }}</el-tag>
      <el-tag v-if="versionStatus === 'DEPRECATED'" size="small" type="warning" effect="plain">版本已废弃（只读）</el-tag>
      <el-tag v-if="!canDraft" size="small" type="info" effect="plain">只读</el-tag>
    </div>

    <MockStateBanner />

    <el-alert
      v-if="!versionWritable && !loading"
      class="readonly-alert"
      type="info"
      :closable="false"
      show-icon
      :title="readonlyReason"
      description="可查看历史 BOM、打板单与批次；新建与写操作需 ACTIVE 产品下已发布（PUBLISHED）且已关联的版本。"
    />

    <RegionState
      v-if="loading"
      state="loading"
      variant="section"
      description="正在加载 BOM、打板单与规则"
    />
    <RegionState
      v-else-if="loadError"
      state="error"
      variant="section"
      description="追溯数据加载失败"
      :error-message="`${loadError}${loadTraceId ? ` · traceId ${loadTraceId}` : ''}`"
      @retry="loadAll"
    />

    <el-tabs v-else v-model="activeTab" class="trace-tabs">
      <!-- BOM -->
      <el-tab-pane label="BOM 快照" name="bom">
        <div class="tab-toolbar">
          <span class="text-help muted">共 {{ boms.length }} 份 BOM · 发布后只读，修正另建版本</span>
          <el-button v-if="canDraft" type="primary" size="small" :icon="Plus" @click="bomDialog = true">
            新建 BOM
          </el-button>
        </div>

        <div v-if="!boms.length" class="empty-hint">
          <el-empty description="暂无 BOM 快照" :image-size="80">
            <el-button v-if="canDraft" type="primary" size="small" @click="bomDialog = true">新建 BOM</el-button>
          </el-empty>
        </div>

        <el-table v-else :data="boms" size="small" row-key="id" stripe @row-click="toggleBom">
          <el-table-column type="expand">
            <template #default="{ row }">
              <div class="bom-detail">
                <el-table :data="row.lines" size="small" border>
                  <el-table-column label="元器件" min-width="200">
                    <template #default="{ row: line }">{{ componentLabel(line.componentId) }}</template>
                  </el-table-column>
                  <el-table-column label="每板用量" prop="quantity" width="110" />
                  <el-table-column label="单位" prop="unit" width="80" />
                  <el-table-column label="位号" min-width="140">
                    <template #default="{ row: line }">{{ line.designators || '—' }}</template>
                  </el-table-column>
                  <el-table-column label="备注" min-width="140">
                    <template #default="{ row: line }">{{ line.note || '—' }}</template>
                  </el-table-column>
                </el-table>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="BOM 版本" prop="bomVersion" width="130" />
          <el-table-column label="状态" width="100">
            <template #default="{ row }">
              <el-tag :type="bomStatusMeta(row.status).tagType" size="small" effect="light">
                {{ bomStatusMeta(row.status).label }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="物料行" width="90">
            <template #default="{ row }">{{ row.lines?.length || 0 }} 行</template>
          </el-table-column>
          <el-table-column label="版本" prop="version" width="70" />
          <el-table-column label="操作" width="120" fixed="right">
            <template #default="{ row }">
              <el-button
                v-if="bomActions(row, access).publish"
                link
                type="primary"
                size="small"
                @click.stop="publish(row)"
              >发布</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <!-- 打板单 -->
      <el-tab-pane label="打板单" name="orders">
        <div class="tab-toolbar">
          <span class="text-help muted">共 {{ orders.length }} 张打板单 · 只能引用已发布 BOM，事后登记打板时间</span>
          <el-button v-if="canDraft" type="primary" size="small" :icon="Plus" @click="openOrderDialog">
            新建打板单
          </el-button>
        </div>

        <div v-if="!orders.length" class="empty-hint">
          <el-empty description="暂无打板单" :image-size="80" />
        </div>

        <div v-else class="table-scroll">
          <el-table :data="orders" size="small" row-key="id" stripe>
            <el-table-column label="单号" prop="orderNo" width="110" />
            <el-table-column label="BOM" width="100">
              <template #default="{ row }">{{ bomLabel(row.bomId) }}</template>
            </el-table-column>
            <el-table-column label="打板时间" width="170">
              <template #default="{ row }">{{ formatLocalTime(row.fabricatedAt) }}</template>
            </el-table-column>
            <el-table-column label="厂家" prop="supplier" min-width="110" />
            <el-table-column label="数量" width="70" prop="quantity" />
            <el-table-column label="已产/剩余" width="110">
              <template #default="{ row }">{{ row.producedQuantity }} / {{ remainingQuantity(row) }}</template>
            </el-table-column>
            <el-table-column label="状态" width="100">
              <template #default="{ row }">
                <el-tag :type="fabOrderStatusMeta(row.status).tagType" size="small" effect="light">
                  {{ fabOrderStatusMeta(row.status).label }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="220" fixed="right">
              <template #default="{ row }">
                <el-button v-if="fabricationOrderActions(row, access).confirm" link type="primary" size="small" @click="confirm(row)">确认</el-button>
                <el-button v-if="fabricationOrderActions(row, access).cancel" link type="danger" size="small" @click="cancel(row)">取消</el-button>
                <el-button
                  v-if="fabricationOrderActions(row, access).register"
                  link
                  type="primary"
                  size="small"
                  @click="openRegister(row)"
                >登记批次</el-button>
                <el-button link size="small" @click="focusOrderBatches(row)">批次</el-button>
              </template>
            </el-table-column>
          </el-table>
        </div>
        <p class="text-help muted">
          时间按本地时区展示（当前 {{ tzLabel }}），接口返回为 UTC。
        </p>
      </el-tab-pane>

      <!-- 序列化规则 -->
      <el-tab-pane label="序列化规则" name="rule">
        <SerialRuleEditor
          :project-id="projectId"
          :product-id="productId"
          :version-id="versionId"
          :rule="rule"
          :can-edit="canDecide"
          @saved="onRuleSaved"
        />
      </el-tab-pane>

      <!-- 裸板批次 -->
      <el-tab-pane label="裸板批次" name="batches">
        <div class="tab-toolbar">
          <el-select v-model="selectedOrderId" placeholder="选择打板单查看批次" size="small" style="width: 240px" @change="loadBatches">
            <el-option v-for="o in orders" :key="o.id" :label="`${o.orderNo} · ${fabOrderStatusMeta(o.status).label}`" :value="o.id" />
          </el-select>
          <span v-if="!orders.length" class="text-help muted">暂无可选打板单</span>
        </div>

        <div v-if="selectedOrder" class="trace-breadcrumb">
          <span class="crumb-label">追溯路径：</span>
          <el-tag size="small" effect="plain">批次</el-tag>
          <span class="crumb-arrow">→</span>
          <el-tag size="small" effect="plain">打板单 {{ selectedOrder.orderNo }}</el-tag>
          <span class="crumb-arrow">→</span>
          <el-tag size="small" effect="plain">BOM {{ bomLabel(selectedOrder.bomId) }}</el-tag>
          <span class="crumb-arrow">→</span>
          <el-tag size="small" effect="plain">版本 {{ versionNo }}</el-tag>
        </div>

        <div v-if="!selectedOrderId" class="empty-hint">
          <el-empty description="请选择打板单查看其裸板批次" :image-size="80" />
        </div>
        <RegionState v-else-if="batchLoading" state="loading" variant="table" description="正在加载批次" />
        <RegionState
          v-else-if="batchError"
          state="error"
          variant="table"
          description="批次加载失败"
          :error-message="`${batchError}${batchTraceId ? ` · traceId ${batchTraceId}` : ''}`"
          @retry="loadBatches"
        />
        <div v-else-if="!batches.length" class="empty-hint">
          <el-empty description="该打板单暂无批次" :image-size="80">
            <el-button
              v-if="canRegisterFromEmpty(selectedOrder, access)"
              type="primary"
              size="small"
              @click="openRegister(selectedOrder)"
            >登记批次</el-button>
          </el-empty>
        </div>
        <div v-else class="table-scroll">
          <el-table :data="batches" size="small" row-key="id" stripe>
            <el-table-column label="批次号" prop="batchNo" width="110" />
            <el-table-column label="数量" prop="quantity" width="80" />
            <el-table-column label="规则" width="90">
              <template #default="{ row }">#{{ row.ruleId }}</template>
            </el-table-column>
            <el-table-column label="状态" width="100">
              <template #default="{ row }">
                <el-tag :type="batchStatusMeta(row.status).tagType" size="small" effect="light">
                  {{ batchStatusMeta(row.status).label }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="序列号" min-width="220">
              <template #default="{ row }">
                <div class="serial-list">
                  <el-tag v-for="s in row.serials" :key="s" size="small" effect="plain">{{ s }}</el-tag>
                </div>
              </template>
            </el-table-column>
          </el-table>
        </div>
      </el-tab-pane>
    </el-tabs>

    <BomEditorDialog
      v-model="bomDialog"
      :project-id="projectId"
      :product-id="productId"
      :version-id="versionId"
      @created="onChanged"
    />
    <FabricationOrderDialog
      v-model="orderDialog"
      :project-id="projectId"
      :product-id="productId"
      :version-id="versionId"
      :boms="boms"
      :attachments="attachments"
      @created="onOrderChanged"
    />
    <BatchRegisterDialog
      v-model="registerDialog"
      :project-id="projectId"
      :product-id="productId"
      :version-id="versionId"
      :order="selectedOrder"
      :rule="rule"
      @registered="onBatchRegistered"
    />
  </el-drawer>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { Plus } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import MockStateBanner from '@/components/MockStateBanner.vue'
import RegionState from '@/components/RegionState.vue'
import BomEditorDialog from '@/components/hardware/BomEditorDialog.vue'
import FabricationOrderDialog from '@/components/hardware/FabricationOrderDialog.vue'
import BatchRegisterDialog from '@/components/hardware/BatchRegisterDialog.vue'
import SerialRuleEditor from '@/components/hardware/SerialRuleEditor.vue'
import {
  bomStatusMeta,
  fabOrderStatusMeta,
  batchStatusMeta,
  formatLocalTime,
  localTimezoneOffsetLabel,
  remainingQuantity,
  deriveTraceAccess,
  bomActions,
  fabricationOrderActions,
  canRegisterFromEmpty,
  listBoms,
  publishBom,
  listFabricationOrders,
  confirmFabricationOrder,
  cancelFabricationOrder,
  listBatches,
  getSerialRule
} from '@/api/bomFabrication'
import { createIdempotencyKey } from '@/utils/idempotency'
import { normalizeApiError } from '@/utils/apiError'
import { listComponents } from '@/api/components'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  projectId: { type: [Number, String], required: true },
  productId: { type: [Number, String], required: true },
  versionId: { type: [Number, String], required: true },
  versionNo: { type: String, default: '' },
  versionStatus: { type: String, default: '' },
  projectRole: { type: String, default: '' },
  productStatus: { type: String, default: 'ACTIVE' },
  projectStatus: { type: String, default: 'ACTIVE' },
  versionLinked: { type: Boolean, default: false },
  attachments: { type: Array, default: () => [] }
})
const emit = defineEmits(['update:modelValue'])

const loading = ref(false)
const loadError = ref('')
const loadTraceId = ref('')
const activeTab = ref('bom')

const boms = ref([])
const orders = ref([])
const rule = ref(null)
const batches = ref([])
const selectedOrderId = ref(null)
const componentNames = ref({})
const batchLoading = ref(false)
const batchError = ref('')
const batchTraceId = ref('')

const bomDialog = ref(false)
const orderDialog = ref(false)
const registerDialog = ref(false)

const tzLabel = localTimezoneOffsetLabel()

// 统一派生写权限：角色 × 产品 ACTIVE × 版本 PUBLISHED × 已显式关联本项目 × 项目非只读
const access = computed(() =>
  deriveTraceAccess({
    projectRole: props.projectRole,
    productStatus: props.productStatus,
    versionStatus: props.versionStatus,
    projectStatus: props.projectStatus,
    versionLinked: props.versionLinked
  })
)
const canDraft = computed(() => access.value.canDraft)
const canDecide = computed(() => access.value.canDecide)
const versionWritable = computed(() => access.value.versionWritable)
const readonlyReason = computed(() => {
  if (props.productStatus !== 'ACTIVE') return '产品已归档（只读）'
  if (props.versionStatus === 'DEPRECATED') return '版本已废弃（只读）'
  if (props.versionStatus === 'DRAFT') return '版本仍是草稿（需发布后可写）'
  if (['PAUSED', 'COMPLETED', 'ARCHIVED'].includes(props.projectStatus)) return '项目处于只读状态（暂停/完成/归档）'
  if (!props.versionLinked) return '该版本未关联本项目（只读）'
  return '当前只读'
})

const selectedOrder = computed(() => orders.value.find((o) => o.id === Number(selectedOrderId.value)) || null)

// 事件处理层的统一守卫：与模板可见性使用同一 access 派生，防止程序化触发越权写
function guardDraft() {
  if (!access.value.canDraft) {
    ElMessage.warning(readonlyReason.value === '当前只读' ? '无新建权限' : readonlyReason.value)
    return false
  }
  return true
}

function guardDecide() {
  if (!access.value.canDecide) {
    ElMessage.warning(readonlyReason.value === '当前只读' ? '无决策权限' : readonlyReason.value)
    return false
  }
  return true
}

function componentLabel(componentId) {
  return componentNames.value[Number(componentId)] || `#${componentId}`
}

function bomLabel(bomId) {
  const b = boms.value.find((x) => x.id === Number(bomId))
  return b ? `${b.bomVersion}` : `#${bomId}`
}

function toggleBom(row) {
  // el-table expand 由点击行触发；此处保留占位以支持后续行内跳转
  void row
}

async function loadComponentNames() {
  try {
    const data = await listComponents({ page: 1, pageSize: 100 })
    const map = {}
    for (const c of data.list || []) map[c.id] = `${c.name}${c.mpn ? ` · ${c.mpn}` : ''}`
    componentNames.value = map
  } catch {
    componentNames.value = {}
  }
}

async function loadAll() {
  loading.value = true
  loadError.value = ''
  loadTraceId.value = ''
  try {
    const [bomList, orderList, ruleData] = await Promise.all([
      listBoms(props.projectId, props.productId, props.versionId),
      listFabricationOrders(props.projectId, props.productId, props.versionId),
      getSerialRule(props.projectId, props.productId, props.versionId)
    ])
    boms.value = bomList || []
    orders.value = orderList || []
    rule.value = ruleData || null
    loadComponentNames()
    if (!selectedOrderId.value && orders.value.length) {
      selectedOrderId.value = orders.value[0].id
      await loadBatches()
    }
  } catch (err) {
    const norm = normalizeApiError(err)
    loadError.value = norm.msg
    loadTraceId.value = norm.traceId
  } finally {
    loading.value = false
  }
}

async function loadBatches() {
  if (!selectedOrderId.value) return
  batchLoading.value = true
  batchError.value = ''
  batchTraceId.value = ''
  try {
    batches.value = (await listBatches(props.projectId, props.productId, props.versionId, selectedOrderId.value)) || []
  } catch (err) {
    const norm = normalizeApiError(err)
    batchError.value = norm.msg
    batchTraceId.value = norm.traceId
  } finally {
    batchLoading.value = false
  }
}

async function refreshOrders() {
  orders.value = (await listFabricationOrders(props.projectId, props.productId, props.versionId)) || []
}

async function refreshRule() {
  rule.value = (await getSerialRule(props.projectId, props.productId, props.versionId)) || null
}

async function publish(row) {
  if (!guardDecide()) return
  try {
    await ElMessageBox.confirm(`发布 BOM ${row.bomVersion} 后整份快照只读，修正需另建新版本。确认发布？`, '发布确认', {
      confirmButtonText: '确认发布',
      cancelButtonText: '取消',
      type: 'warning'
    })
  } catch {
    return
  }
  try {
    await publishBom(props.projectId, props.productId, props.versionId, row.id, createIdempotencyKey('w51-pub'), row.version)
    ElMessage.success(`BOM ${row.bomVersion} 已发布`)
    await loadAll()
  } catch (err) {
    const norm = normalizeApiError(err)
    ElMessage.error(`${norm.msg}${norm.traceId ? ` · traceId ${norm.traceId}` : ''}`)
    await loadAll()
  }
}

async function confirm(row) {
  try {
    await cancelOrConfirm('confirm', row)
  } catch { /* 已处理 */ }
}

async function cancel(row) {
  if (!guardDecide()) return
  try {
    await ElMessageBox.confirm(`确认取消打板单 ${row.orderNo}？取消为终态，需新编号重建。`, '取消确认', {
      confirmButtonText: '确认取消',
      cancelButtonText: '返回',
      type: 'warning'
    })
  } catch {
    return
  }
  try {
    await cancelFabricationOrder(props.projectId, props.productId, props.versionId, row.id, createIdempotencyKey('w51-cancel'), row.version)
    ElMessage.success(`打板单 ${row.orderNo} 已取消`)
    await loadAll()
  } catch (err) {
    const norm = normalizeApiError(err)
    ElMessage.error(`${norm.msg}${norm.traceId ? ` · traceId ${norm.traceId}` : ''}`)
    await loadAll()
  }
}

async function cancelOrConfirm(action, row) {
  if (!guardDecide()) return
  try {
    await confirmFabricationOrder(props.projectId, props.productId, props.versionId, row.id, createIdempotencyKey('w51-confirm'), row.version)
    ElMessage.success(`打板单 ${row.orderNo} 已确认`)
    await loadAll()
  } catch (err) {
    const norm = normalizeApiError(err)
    ElMessage.error(`${norm.msg}${norm.traceId ? ` · traceId ${norm.traceId}` : ''}`)
    await loadAll()
  }
}

function openOrderDialog() {
  if (!guardDraft()) return
  if (!boms.value.some((b) => b.status === 'PUBLISHED')) {
    ElMessage.warning('当前版本暂无已发布 BOM，请先发布 BOM')
    return
  }
  orderDialog.value = true
}

function openRegister(order) {
  if (!guardDecide()) return
  if (!rule.value) {
    ElMessage.warning('请先配置序列化规则')
    activeTab.value = 'rule'
    return
  }
  selectedOrderId.value = order.id
  registerDialog.value = true
}

function focusOrderBatches(order) {
  selectedOrderId.value = order.id
  activeTab.value = 'batches'
  loadBatches()
}

async function onChanged() {
  await loadAll()
}

async function onOrderChanged() {
  await loadAll()
}

async function onBatchRegistered() {
  await loadAll()
  await loadBatches()
}

async function onRuleSaved(saved) {
  rule.value = saved
  await refreshRule()
}

watch(
  () => props.modelValue,
  (v) => {
    if (v) {
      activeTab.value = 'bom'
      selectedOrderId.value = null
      batches.value = []
      loadAll()
    }
  }
)
</script>

<style scoped>
.trace-context {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: 12px;
}
.trace-tabs {
  margin-top: 4px;
}
@media (max-width: 640px) {
  .trace-tabs :deep(.el-tabs__nav-wrap) {
    overflow-x: auto;
    scrollbar-width: none;
  }
  .trace-tabs :deep(.el-tabs__nav-wrap::-webkit-scrollbar) {
    display: none;
  }
  .trace-tabs :deep(.el-tabs__item) {
    flex-shrink: 0;
    padding-left: 14px;
    padding-right: 14px;
  }
}
.tab-toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  margin-bottom: 8px;
}
.empty-hint {
  padding: 8px 0;
}
.table-scroll {
  max-width: 100%;
  overflow-x: auto;
}
.bom-detail {
  padding: 8px 12px;
  background: var(--el-fill-color-lighter);
}
.trace-breadcrumb {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 4px;
  margin-bottom: 8px;
}
.crumb-label {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.crumb-arrow {
  color: var(--el-text-color-secondary);
}
.serial-list {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  max-width: 100%;
}
</style>
