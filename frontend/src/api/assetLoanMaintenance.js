import request from '@/utils/request'
import { getMockEnabled } from '@/utils/mock'
import { userStore, currentRoles } from '@/store/user'
import { ROLE } from '@/utils/permission'
import { idempotencyHeaders, requestDigest } from '@/utils/idempotency'
import { currentMockScenario, mockDelay, mockTraceId } from '@/utils/mockScenario'

/**
 * 实验室资产借用与维护 API（第 11 周 M03-W04）
 *
 * 契约来源：docs/contracts/ASSET_LOAN_MAINTENANCE_API.md（FROZEN，2026-11-30）
 *
 * 真实端点（契约 §10）：
 *   GET/POST            /api/assets
 *   POST                /api/assets/from-inventory
 *   GET/PUT             /api/assets/{assetId}
 *   POST                /api/assets/{assetId}/retire|mark-lost|recover
 *   GET/POST            /api/assets/{assetId}/images
 *   GET/POST            /api/asset-categories
 *   PUT                 /api/asset-categories/{id}
 *   POST                /api/asset-categories/{id}/deactivate|restore
 *   GET/POST            /api/asset-loans
 *   GET                 /api/asset-loans/{loanId}
 *   POST                /api/asset-loans/{loanId}/cancel|confirm-handover|request-return|confirm-return
 *   GET/POST            /api/asset-maintenances
 *   GET                 /api/asset-maintenances/{id}
 *   POST                /api/asset-maintenances/{id}/start|complete|cancel
 *
 * 边界：资产按独立编号借还，不按数量扣减；待交接期间资产状态仍为 IN_STOCK，
 * 但派生 availability=HELD_FOR_HANDOVER；逾期由数据库时间派生；普通成员不返回
 * 采购价格/来源/日期/采购单；不存在与不可见统一 404；mock 默认关闭（VITE_USE_MOCK）。
 */

// ========== 枚举（契约 §3 / §4 / §5 / §6） ==========

export const ASSET_STATUS = Object.freeze({
  IN_STOCK: 'IN_STOCK',
  BORROWED: 'BORROWED',
  MAINTENANCE: 'MAINTENANCE',
  RETIRED: 'RETIRED',
  LOST: 'LOST'
})

export const ASSET_STATUS_META = Object.freeze({
  [ASSET_STATUS.IN_STOCK]: { label: '在库', tagType: 'success', desc: '实物在库；无进行中借用/维护时可借' },
  [ASSET_STATUS.BORROWED]: { label: '借出中', tagType: 'warning', desc: '已确认交接给借用人' },
  [ASSET_STATUS.MAINTENANCE]: { label: '维护中', tagType: 'primary', desc: '已登记维护，禁止借出' },
  [ASSET_STATUS.RETIRED]: { label: '已退役', tagType: 'info', desc: '终态，不再恢复' },
  [ASSET_STATUS.LOST]: { label: '遗失', tagType: 'danger', desc: '仅系统管理员可恢复' }
})

export const ASSET_AVAILABILITY = Object.freeze({
  AVAILABLE: 'AVAILABLE',
  HELD_FOR_HANDOVER: 'HELD_FOR_HANDOVER',
  BORROWED: 'BORROWED',
  MAINTENANCE: 'MAINTENANCE',
  RETIRED: 'RETIRED',
  LOST: 'LOST'
})

export const ASSET_AVAILABILITY_META = Object.freeze({
  [ASSET_AVAILABILITY.AVAILABLE]: { label: '可借用', tagType: 'success' },
  [ASSET_AVAILABILITY.HELD_FOR_HANDOVER]: { label: '待交接', tagType: 'warning' },
  [ASSET_AVAILABILITY.BORROWED]: { label: '借出中', tagType: 'warning' },
  [ASSET_AVAILABILITY.MAINTENANCE]: { label: '维护中', tagType: 'primary' },
  [ASSET_AVAILABILITY.RETIRED]: { label: '已退役', tagType: 'info' },
  [ASSET_AVAILABILITY.LOST]: { label: '遗失', tagType: 'danger' }
})

export const PURCHASE_SOURCE = Object.freeze({
  PURCHASE: 'PURCHASE',
  DONATION: 'DONATION',
  TRANSFER: 'TRANSFER',
  SELF_BUILT: 'SELF_BUILT',
  OTHER: 'OTHER'
})

export const PURCHASE_SOURCE_META = Object.freeze({
  [PURCHASE_SOURCE.PURCHASE]: { label: '采购' },
  [PURCHASE_SOURCE.DONATION]: { label: '捐赠' },
  [PURCHASE_SOURCE.TRANSFER]: { label: '调拨' },
  [PURCHASE_SOURCE.SELF_BUILT]: { label: '自制' },
  [PURCHASE_SOURCE.OTHER]: { label: '其他' }
})

export const ASSET_CATEGORY_STATUS = Object.freeze({
  ACTIVE: 'ACTIVE',
  INACTIVE: 'INACTIVE'
})

export const ASSET_CATEGORY_STATUS_META = Object.freeze({
  [ASSET_CATEGORY_STATUS.ACTIVE]: { label: '启用', tagType: 'success' },
  [ASSET_CATEGORY_STATUS.INACTIVE]: { label: '已停用', tagType: 'info' }
})

export const LOAN_STATUS = Object.freeze({
  REQUESTED: 'REQUESTED',
  BORROWED: 'BORROWED',
  RETURN_REQUESTED: 'RETURN_REQUESTED',
  RETURNED: 'RETURNED',
  CANCELED: 'CANCELED',
  LOST: 'LOST'
})

export const LOAN_STATUS_META = Object.freeze({
  [LOAN_STATUS.REQUESTED]: { label: '待交接', tagType: 'warning', desc: '资产仍 IN_STOCK，等待库管确认实物交接' },
  [LOAN_STATUS.BORROWED]: { label: '借出中', tagType: 'primary', desc: '已确认交接，资产 BORROWED' },
  [LOAN_STATUS.RETURN_REQUESTED]: { label: '待归还验收', tagType: 'warning', desc: '借用人已申报归还，等待库管验收' },
  [LOAN_STATUS.RETURNED]: { label: '已归还', tagType: 'success', desc: '终态；资产回 IN_STOCK 或转 MAINTENANCE' },
  [LOAN_STATUS.CANCELED]: { label: '已取消', tagType: 'info', desc: '终态；仅 REQUESTED 可取消' },
  [LOAN_STATUS.LOST]: { label: '遗失', tagType: 'danger', desc: '终态；管理员遗失处理' }
})

export const LOAN_CONDITION = Object.freeze({
  NORMAL: 'NORMAL',
  DAMAGED: 'DAMAGED',
  MISSING_PARTS: 'MISSING_PARTS'
})

export const LOAN_CONDITION_META = Object.freeze({
  [LOAN_CONDITION.NORMAL]: { label: '完好', tagType: 'success' },
  [LOAN_CONDITION.DAMAGED]: { label: '损坏', tagType: 'danger' },
  [LOAN_CONDITION.MISSING_PARTS]: { label: '缺件', tagType: 'warning' }
})

export const MAINTENANCE_TYPE = Object.freeze({
  REPAIR: 'REPAIR',
  MAINTENANCE: 'MAINTENANCE',
  INSPECTION: 'INSPECTION'
})

export const MAINTENANCE_TYPE_META = Object.freeze({
  [MAINTENANCE_TYPE.REPAIR]: { label: '维修', tagType: 'danger' },
  [MAINTENANCE_TYPE.MAINTENANCE]: { label: '保养', tagType: 'warning' },
  [MAINTENANCE_TYPE.INSPECTION]: { label: '巡检', tagType: 'info' }
})

export const MAINTENANCE_STATUS = Object.freeze({
  CREATED: 'CREATED',
  IN_PROGRESS: 'IN_PROGRESS',
  COMPLETED: 'COMPLETED',
  CANCELED: 'CANCELED'
})

export const MAINTENANCE_STATUS_META = Object.freeze({
  [MAINTENANCE_STATUS.CREATED]: { label: '待处理', tagType: 'warning', desc: '资产 MAINTENANCE，尚未开始' },
  [MAINTENANCE_STATUS.IN_PROGRESS]: { label: '处理中', tagType: 'primary', desc: '已指派处理人并开始' },
  [MAINTENANCE_STATUS.COMPLETED]: { label: '已完成', tagType: 'success', desc: '终态；资产回 IN_STOCK 或 RETIRED' },
  [MAINTENANCE_STATUS.CANCELED]: { label: '已取消', tagType: 'info', desc: '终态；资产回 IN_STOCK' }
})

export const MAINTENANCE_RESULT = Object.freeze({
  REPAIRED: 'REPAIRED',
  MAINTAINED: 'MAINTAINED',
  PASSED: 'PASSED',
  UNREPAIRABLE: 'UNREPAIRABLE',
  NO_FAULT: 'NO_FAULT'
})

export const MAINTENANCE_RESULT_META = Object.freeze({
  [MAINTENANCE_RESULT.REPAIRED]: { label: '已修复', tagType: 'success' },
  [MAINTENANCE_RESULT.MAINTAINED]: { label: '已保养', tagType: 'success' },
  [MAINTENANCE_RESULT.PASSED]: { label: '巡检通过', tagType: 'success' },
  [MAINTENANCE_RESULT.UNREPAIRABLE]: { label: '不可修复', tagType: 'danger' },
  [MAINTENANCE_RESULT.NO_FAULT]: { label: '未发现故障', tagType: 'info' }
})

export const MAINTENANCE_DISPOSITION = Object.freeze({
  IN_STOCK: 'IN_STOCK',
  RETIRED: 'RETIRED'
})

export const MAINTENANCE_DISPOSITION_META = Object.freeze({
  [MAINTENANCE_DISPOSITION.IN_STOCK]: { label: '验收入库' },
  [MAINTENANCE_DISPOSITION.RETIRED]: { label: '确认退役' }
})

export function assetStatusMeta(status) {
  return ASSET_STATUS_META[status] || { label: status || '未知', tagType: 'info', desc: '' }
}

export function availabilityMeta(value) {
  return ASSET_AVAILABILITY_META[value] || { label: value || '—', tagType: 'info' }
}

export function loanStatusMeta(status) {
  return LOAN_STATUS_META[status] || { label: status || '—', tagType: 'info', desc: '' }
}

export function loanConditionMeta(value) {
  return LOAN_CONDITION_META[value] || { label: value || '—', tagType: 'info' }
}

export function maintenanceTypeMeta(value) {
  return MAINTENANCE_TYPE_META[value] || { label: value || '—', tagType: 'info' }
}

export function maintenanceStatusMeta(status) {
  return MAINTENANCE_STATUS_META[status] || { label: status || '—', tagType: 'info', desc: '' }
}

export function maintenanceResultMeta(value) {
  return MAINTENANCE_RESULT_META[value] || { label: value || '—', tagType: 'info' }
}

export function purchaseSourceMeta(value) {
  return PURCHASE_SOURCE_META[value] || { label: value || '—' }
}

export function categoryStatusMeta(value) {
  return ASSET_CATEGORY_STATUS_META[value] || { label: value || '—', tagType: 'info' }
}

export function isTerminalLoanStatus(status) {
  return [LOAN_STATUS.RETURNED, LOAN_STATUS.CANCELED, LOAN_STATUS.LOST].includes(status)
}

export function isTerminalMaintenanceStatus(status) {
  return [MAINTENANCE_STATUS.COMPLETED, MAINTENANCE_STATUS.CANCELED].includes(status)
}

// ========== 展示格式 ==========

export function formatMoney(value) {
  if (value == null || value === '') return '—'
  return `¥${Number(value).toFixed(2)}`
}

export function formatAssetVersion(version) {
  return version == null ? '—' : `v${version}`
}

export function formatOverdueDuration(minutes) {
  const total = Number(minutes || 0)
  if (total <= 0) return '未逾期'
  const days = Math.floor(total / 1440)
  const hours = Math.floor((total % 1440) / 60)
  if (days > 0) return `逾期 ${days} 天${hours ? ` ${hours} 小时` : ''}`
  if (hours > 0) return `逾期 ${hours} 小时`
  return `逾期 ${total} 分钟`
}

// ========== 权限（契约 §7；前端只控制 UI，真正鉴权以后端为准） ==========

export function currentUserId() {
  return userStore.userInfo?.id ?? null
}

export function hasRole(role) {
  return currentRoles().includes(role)
}

export function canAccessAssets() {
  return currentRoles().some((role) => Object.values(ROLE).includes(role))
}

export function canManageAssets() {
  return hasRole(ROLE.SYSTEM_ADMIN) || hasRole(ROLE.STOCK_KEEPER)
}

export function canViewAssetCost() {
  return hasRole(ROLE.SYSTEM_ADMIN) || hasRole(ROLE.TEACHER) || hasRole(ROLE.STOCK_KEEPER)
}

export function canHandover() {
  return hasRole(ROLE.SYSTEM_ADMIN) || hasRole(ROLE.STOCK_KEEPER)
}

export function canManageMaintenance() {
  return hasRole(ROLE.SYSTEM_ADMIN) || hasRole(ROLE.STOCK_KEEPER)
}

export function canReportMaintenance() {
  return canAccessAssets()
}

export function canRetireAsset() {
  return hasRole(ROLE.SYSTEM_ADMIN)
}

export function canMarkLost() {
  return hasRole(ROLE.SYSTEM_ADMIN)
}

export function canRecoverAsset() {
  return hasRole(ROLE.SYSTEM_ADMIN)
}

export function canCreateLoan() {
  return canAccessAssets()
}

export function canConvertInventory() {
  return hasRole(ROLE.SYSTEM_ADMIN) || hasRole(ROLE.STOCK_KEEPER)
}

export function canCompleteToRetired() {
  return hasRole(ROLE.SYSTEM_ADMIN)
}

export function isLoanBorrower(loan) {
  if (!loan) return false
  return Number(loan.borrowerUserId) === Number(currentUserId())
}

export function canCancelLoan(loan) {
  return loan?.status === LOAN_STATUS.REQUESTED && (isLoanBorrower(loan) || hasRole(ROLE.SYSTEM_ADMIN))
}

export function canConfirmHandoverLoan(loan) {
  return loan?.status === LOAN_STATUS.REQUESTED && canHandover()
}

export function canRequestReturnLoan(loan) {
  return loan?.status === LOAN_STATUS.BORROWED
    && (isLoanBorrower(loan) || hasRole(ROLE.SYSTEM_ADMIN) || hasRole(ROLE.STOCK_KEEPER))
}

export function canConfirmReturnLoan(loan) {
  return loan?.status === LOAN_STATUS.RETURN_REQUESTED && canHandover()
}

export function assetActions(asset) {
  return {
    edit: canManageAssets() && !isTerminalAssetStatus(asset?.status),
    borrow: asset?.availability === ASSET_AVAILABILITY.AVAILABLE && canCreateLoan(),
    maintenance: asset?.status === ASSET_STATUS.IN_STOCK && canReportMaintenance(),
    retire: asset?.status === ASSET_STATUS.IN_STOCK && canRetireAsset(),
    markLost: [ASSET_STATUS.IN_STOCK, ASSET_STATUS.BORROWED].includes(asset?.status) && canMarkLost(),
    recover: asset?.status === ASSET_STATUS.LOST && canRecoverAsset()
  }
}

export function isTerminalAssetStatus(status) {
  return [ASSET_STATUS.RETIRED].includes(status)
}

// ========== 派生字段 / 脱敏 ==========

const SENSITIVE_ASSET_FIELDS = [
  'purchaseSource',
  'purchaseSourceNote',
  'purchaseRequestId',
  'purchaseDate',
  'purchasePrice'
]

/** 普通成员不得收到采购价格/来源/采购单/日期；后端负责省略，前端只做兜底展示 */
export function publicAsset(asset) {
  if (!asset) return asset
  const copy = { ...asset }
  if (!canViewAssetCost()) {
    for (const field of SENSITIVE_ASSET_FIELDS) {
      copy[field] = null
    }
  }
  return copy
}

/** 使用数据库时间派生 availability；IN_STOCK 但有进行中借用时为 HELD_FOR_HANDOVER */
export function deriveAvailability(asset, loans = []) {
  if (!asset) return null
  if (asset.status === ASSET_STATUS.BORROWED) return ASSET_AVAILABILITY.BORROWED
  if (asset.status === ASSET_STATUS.MAINTENANCE) return ASSET_AVAILABILITY.MAINTENANCE
  if (asset.status === ASSET_STATUS.RETIRED) return ASSET_AVAILABILITY.RETIRED
  if (asset.status === ASSET_STATUS.LOST) return ASSET_AVAILABILITY.LOST
  const activeLoan = loans.find(
    (loan) => Number(loan.assetId) === Number(asset.id)
      && [LOAN_STATUS.REQUESTED, LOAN_STATUS.BORROWED, LOAN_STATUS.RETURN_REQUESTED].includes(loan.status)
  )
  return activeLoan ? ASSET_AVAILABILITY.HELD_FOR_HANDOVER : ASSET_AVAILABILITY.AVAILABLE
}

export function isLoanOverdue(loan, now = Date.now()) {
  if (!loan?.dueAt) return false
  if (![LOAN_STATUS.BORROWED, LOAN_STATUS.RETURN_REQUESTED].includes(loan.status)) return false
  return Date.parse(loan.dueAt) < now
}

export function loanOverdueMinutes(loan, now = Date.now()) {
  if (!isLoanOverdue(loan, now)) return 0
  return Math.max(0, Math.floor((now - Date.parse(loan.dueAt)) / 60000))
}

export function publicLoan(loan, now = Date.now()) {
  if (!loan) return loan
  return {
    ...loan,
    overdue: isLoanOverdue(loan, now),
    overdueDurationMinutes: loanOverdueMinutes(loan, now)
  }
}

// ========== Mock 基础数据 ==========

const MOCK_USERS = {
  1: '系统管理员',
  2: '李同学',
  3: '王老师',
  4: '张库管',
  5: '赵旁观',
  12: '李老师'
}

const MOCK_USER_PROJECTS = {
  2: [10],
  5: []
}

const MOCK_PROJECT_NAMES = { 10: '智能气象站' }

function userName(id) {
  return MOCK_USERS[id] || (id ? `用户 ${id}` : '未知用户')
}

function nowIso() {
  return new Date().toISOString()
}

const MOCK_CATEGORIES = [
  { id: 21, code: 'OSCILLOSCOPE', name: '示波器', parentId: null, status: 'ACTIVE', sortOrder: 10, version: 1, createdBy: 1, updatedBy: 1, createTime: '2026-11-20T09:00:00+08:00', updateTime: '2026-11-20T09:00:00+08:00' },
  { id: 22, code: 'SOLDERING', name: '焊接设备', parentId: null, status: 'ACTIVE', sortOrder: 20, version: 1, createdBy: 1, updatedBy: 1, createTime: '2026-11-20T09:00:00+08:00', updateTime: '2026-11-20T09:00:00+08:00' },
  { id: 23, code: 'POWER_METER', name: '功率与电源', parentId: null, status: 'ACTIVE', sortOrder: 30, version: 2, createdBy: 1, updatedBy: 1, createTime: '2026-11-20T09:00:00+08:00', updateTime: '2026-11-24T10:00:00+08:00' },
  { id: 24, code: 'EDGE_TERMINAL', name: '边缘终端', parentId: null, status: 'ACTIVE', sortOrder: 40, version: 1, createdBy: 1, updatedBy: 1, createTime: '2026-11-20T09:00:00+08:00', updateTime: '2026-11-20T09:00:00+08:00' },
  { id: 25, code: 'LEGACY_METER', name: '旧款仪表（停用）', parentId: null, status: 'INACTIVE', sortOrder: 90, version: 2, createdBy: 1, updatedBy: 1, createTime: '2026-11-18T09:00:00+08:00', updateTime: '2026-11-22T09:00:00+08:00' }
]

function categoryName(categoryId) {
  const category = MOCK_CATEGORIES.find((item) => item.id === Number(categoryId))
  return category ? category.name : null
}

function categoryCode(categoryId) {
  const category = MOCK_CATEGORIES.find((item) => item.id === Number(categoryId))
  return category ? category.code : 'ASSET'
}

function placeholderKeyFor(assetNo, categoryId) {
  const first = String(assetNo || '').replace(/[^A-Za-z0-9]/g, '').charAt(0) || 'A'
  return `asset:${categoryCode(categoryId)}:${first}`
}

function baseAsset(overrides) {
  const categoryId = overrides.categoryId
  const assetNo = overrides.assetNo
  return {
    model: null,
    serialNo: null,
    projectId: null,
    projectName: null,
    purchaseSourceNote: null,
    purchaseRequestId: null,
    purchaseDate: null,
    purchasePrice: null,
    sourceInventoryBatchId: null,
    sourceMovementId: null,
    mediaIds: [],
    primaryMediaId: null,
    imageState: 'PLACEHOLDER',
    placeholderKey: placeholderKeyFor(assetNo, categoryId),
    notes: null,
    version: 1,
    createdBy: 1,
    updatedBy: 1,
    createTime: '2026-11-25T10:00:00+08:00',
    updateTime: '2026-11-25T10:00:00+08:00',
    ...overrides,
    categoryName: categoryName(categoryId)
  }
}

const MOCK_ASSETS = [
  baseAsset({
    id: 9001,
    assetNo: 'AST-2026-000231',
    name: 'RIGOL DS1054Z 示波器',
    categoryId: 21,
    model: 'DS1054Z',
    serialNo: 'DS1ZA000001',
    location: 'A201-仪器柜-03',
    status: 'IN_STOCK',
    availability: 'AVAILABLE',
    responsibleUserId: 12,
    responsibleUserName: userName(12),
    purchaseSource: 'PURCHASE',
    purchaseRequestId: 501,
    purchaseDate: '2026-09-10',
    purchasePrice: 2399.0,
    notes: '探头 4 支，电源线 1 根'
  }),
  baseAsset({
    id: 9002,
    assetNo: 'AST-2026-000232',
    name: '恒温焊台',
    categoryId: 22,
    model: 'T12-A',
    serialNo: 'T12A-2026-02',
    location: 'A201-工作台-01',
    status: 'IN_STOCK',
    availability: 'HELD_FOR_HANDOVER',
    responsibleUserId: 12,
    responsibleUserName: userName(12),
    purchaseSource: 'PURCHASE',
    purchaseDate: '2026-08-15',
    purchasePrice: 680.0
  }),
  baseAsset({
    id: 9003,
    assetNo: 'AST-2026-000233',
    name: '功率分析仪',
    categoryId: 23,
    model: 'PA3000',
    serialNo: 'PA3000-2026-07',
    location: 'B301-仪器柜-01',
    status: 'BORROWED',
    availability: 'BORROWED',
    responsibleUserId: 12,
    responsibleUserName: userName(12),
    purchaseSource: 'PURCHASE',
    purchaseRequestId: 502,
    purchaseDate: '2026-07-01',
    purchasePrice: 12800.0,
    projectId: 10,
    projectName: MOCK_PROJECT_NAMES[10]
  }),
  baseAsset({
    id: 9004,
    assetNo: 'AST-2026-000234',
    name: '边缘计算终端',
    categoryId: 24,
    model: 'ET-200',
    serialNo: 'ET200-2026-01',
    location: 'B301-机架-02',
    status: 'MAINTENANCE',
    availability: 'MAINTENANCE',
    responsibleUserId: 12,
    responsibleUserName: userName(12),
    purchaseSource: 'PURCHASE',
    purchaseDate: '2026-06-20',
    purchasePrice: 5600.0,
    projectId: 10,
    projectName: MOCK_PROJECT_NAMES[10]
  }),
  baseAsset({
    id: 9005,
    assetNo: 'AST-2026-000235',
    name: '旧款万用表',
    categoryId: 25,
    model: 'UT61E',
    serialNo: null,
    location: '仓库-退役区',
    status: 'RETIRED',
    availability: 'RETIRED',
    responsibleUserId: 12,
    responsibleUserName: userName(12),
    purchaseSource: 'TRANSFER',
    purchaseSourceNote: '从电子实验室调拨',
    notes: '已退役，仅供历史查询'
  }),
  baseAsset({
    id: 9006,
    assetNo: 'AST-2026-000236',
    name: '便携示波器',
    categoryId: 21,
    model: 'DS2202',
    serialNo: 'DS2202-2025-11',
    location: '未知',
    status: 'LOST',
    availability: 'LOST',
    responsibleUserId: 12,
    responsibleUserName: userName(12),
    purchaseSource: 'PURCHASE',
    purchaseDate: '2025-11-05',
    purchasePrice: 3200.0,
    notes: '2026-11-18 登记遗失'
  }),
  baseAsset({
    id: 9007,
    assetNo: 'AST-2026-000237',
    name: '直流稳压电源',
    categoryId: 23,
    model: 'DP832',
    serialNo: 'DP832-2026-03',
    location: 'B301-仪器柜-02',
    status: 'IN_STOCK',
    availability: 'AVAILABLE',
    responsibleUserId: 12,
    responsibleUserName: userName(12),
    purchaseSource: 'DONATION',
    purchaseSourceNote: '校友捐赠',
    projectId: 10,
    projectName: MOCK_PROJECT_NAMES[10]
  }),
  baseAsset({
    id: 9008,
    assetNo: 'AST-2026-000238',
    name: '数字示波器（借出中）',
    categoryId: 21,
    model: 'MSO5074',
    serialNo: 'MSO5074-2026-04',
    location: 'A201-仪器柜-04',
    status: 'BORROWED',
    availability: 'BORROWED',
    responsibleUserId: 12,
    responsibleUserName: userName(12),
    purchaseSource: 'PURCHASE',
    purchaseDate: '2026-04-12',
    purchasePrice: 8600.0
  }),
  baseAsset({
    id: 9009,
    assetNo: 'AST-2026-000239',
    name: '数据采集卡',
    categoryId: 24,
    model: 'USB-6363',
    serialNo: 'USB6363-2026-02',
    location: 'B301-机架-03',
    status: 'BORROWED',
    availability: 'BORROWED',
    responsibleUserId: 12,
    responsibleUserName: userName(12),
    purchaseSource: 'PURCHASE',
    purchaseDate: '2026-02-18',
    purchasePrice: 4100.0,
    projectId: 10,
    projectName: MOCK_PROJECT_NAMES[10]
  }),
  baseAsset({
    id: 9010,
    assetNo: 'AST-2026-000240',
    name: '热风返修台',
    categoryId: 22,
    model: '861DW',
    serialNo: '861DW-2026-01',
    location: 'A201-工作台-02',
    status: 'MAINTENANCE',
    availability: 'MAINTENANCE',
    responsibleUserId: 12,
    responsibleUserName: userName(12),
    purchaseSource: 'SELF_BUILT',
    purchaseSourceNote: '实验室自制改装',
    notes: '加热芯异常，待处理'
  })
]

const MOCK_LOANS = [
  {
    id: 3001,
    loanNo: 'LOAN-20261128-000031',
    assetId: 9002,
    assetNo: 'AST-2026-000232',
    assetName: '恒温焊台',
    borrowerUserId: 2,
    borrowerName: userName(2),
    projectId: null,
    projectName: null,
    purpose: '焊接传感器底板',
    dueAt: '2026-12-05T18:00:00+08:00',
    status: 'REQUESTED',
    handoverCondition: null,
    handoverMediaIds: [],
    handedOverBy: null,
    handedOverAt: null,
    returnReportedCondition: null,
    returnNote: null,
    returnMediaIds: [],
    returnRequestedAt: null,
    acceptedCondition: null,
    acceptedNote: null,
    acceptedBy: null,
    acceptedAt: null,
    cancelReason: null,
    canceledBy: null,
    canceledAt: null,
    version: 1,
    createTime: '2026-11-28T10:00:00+08:00',
    updateTime: '2026-11-28T10:00:00+08:00'
  },
  {
    id: 3002,
    loanNo: 'LOAN-20261118-000022',
    assetId: 9003,
    assetNo: 'AST-2026-000233',
    assetName: '功率分析仪',
    borrowerUserId: 2,
    borrowerName: userName(2),
    projectId: 10,
    projectName: MOCK_PROJECT_NAMES[10],
    purpose: '气象站功耗测试',
    dueAt: '2026-11-20T18:00:00+08:00',
    status: 'BORROWED',
    handoverCondition: '主机与电源线完好',
    handoverMediaIds: [],
    handedOverBy: 4,
    handedOverAt: '2026-11-18T15:00:00+08:00',
    returnReportedCondition: null,
    returnNote: null,
    returnMediaIds: [],
    returnRequestedAt: null,
    acceptedCondition: null,
    acceptedNote: null,
    acceptedBy: null,
    acceptedAt: null,
    cancelReason: null,
    canceledBy: null,
    canceledAt: null,
    version: 2,
    createTime: '2026-11-18T09:00:00+08:00',
    updateTime: '2026-11-18T15:00:00+08:00'
  },
  {
    id: 3003,
    loanNo: 'LOAN-20261125-000028',
    assetId: 9008,
    assetNo: 'AST-2026-000238',
    assetName: '数字示波器（借出中）',
    borrowerUserId: 2,
    borrowerName: userName(2),
    projectId: null,
    projectName: null,
    purpose: '课程实验信号测量',
    dueAt: '2026-12-08T18:00:00+08:00',
    status: 'BORROWED',
    handoverCondition: '主机、探头 2 支完好',
    handoverMediaIds: [],
    handedOverBy: 4,
    handedOverAt: '2026-11-25T14:00:00+08:00',
    returnReportedCondition: null,
    returnNote: null,
    returnMediaIds: [],
    returnRequestedAt: null,
    acceptedCondition: null,
    acceptedNote: null,
    acceptedBy: null,
    acceptedAt: null,
    cancelReason: null,
    canceledBy: null,
    canceledAt: null,
    version: 2,
    createTime: '2026-11-25T09:30:00+08:00',
    updateTime: '2026-11-25T14:00:00+08:00'
  },
  {
    id: 3004,
    loanNo: 'LOAN-20261120-000025',
    assetId: 9009,
    assetNo: 'AST-2026-000239',
    assetName: '数据采集卡',
    borrowerUserId: 2,
    borrowerName: userName(2),
    projectId: 10,
    projectName: MOCK_PROJECT_NAMES[10],
    purpose: '采集接口联调',
    dueAt: '2026-12-02T18:00:00+08:00',
    status: 'RETURN_REQUESTED',
    handoverCondition: '采集卡与 USB 线完好',
    handoverMediaIds: [],
    handedOverBy: 4,
    handedOverAt: '2026-11-20T11:00:00+08:00',
    returnReportedCondition: 'NORMAL',
    returnNote: null,
    returnMediaIds: [],
    returnRequestedAt: '2026-11-29T16:00:00+08:00',
    acceptedCondition: null,
    acceptedNote: null,
    acceptedBy: null,
    acceptedAt: null,
    cancelReason: null,
    canceledBy: null,
    canceledAt: null,
    version: 3,
    createTime: '2026-11-20T09:00:00+08:00',
    updateTime: '2026-11-29T16:00:00+08:00'
  },
  {
    id: 3005,
    loanNo: 'LOAN-20261110-000018',
    assetId: 9001,
    assetNo: 'AST-2026-000231',
    assetName: 'RIGOL DS1054Z 示波器',
    borrowerUserId: 2,
    borrowerName: userName(2),
    projectId: null,
    projectName: null,
    purpose: '电源纹波测量',
    dueAt: '2026-11-15T18:00:00+08:00',
    status: 'RETURNED',
    handoverCondition: '主机、探头 4 支、电源线完好',
    handoverMediaIds: [],
    handedOverBy: 4,
    handedOverAt: '2026-11-10T10:00:00+08:00',
    returnReportedCondition: 'NORMAL',
    returnNote: null,
    returnMediaIds: [],
    returnRequestedAt: '2026-11-14T09:00:00+08:00',
    acceptedCondition: 'NORMAL',
    acceptedNote: null,
    acceptedBy: 4,
    acceptedAt: '2026-11-14T10:00:00+08:00',
    cancelReason: null,
    canceledBy: null,
    canceledAt: null,
    version: 4,
    createTime: '2026-11-10T09:00:00+08:00',
    updateTime: '2026-11-14T10:00:00+08:00'
  },
  {
    id: 3006,
    loanNo: 'LOAN-20261105-000012',
    assetId: 9001,
    assetNo: 'AST-2026-000231',
    assetName: 'RIGOL DS1054Z 示波器',
    borrowerUserId: 2,
    borrowerName: userName(2),
    projectId: null,
    projectName: null,
    purpose: '临时测量',
    dueAt: '2026-11-08T18:00:00+08:00',
    status: 'CANCELED',
    handoverCondition: null,
    handoverMediaIds: [],
    handedOverBy: null,
    handedOverAt: null,
    returnReportedCondition: null,
    returnNote: null,
    returnMediaIds: [],
    returnRequestedAt: null,
    acceptedCondition: null,
    acceptedNote: null,
    acceptedBy: null,
    acceptedAt: null,
    cancelReason: '行程冲突，取消申请',
    canceledBy: 2,
    canceledAt: '2026-11-05T12:00:00+08:00',
    version: 2,
    createTime: '2026-11-05T09:00:00+08:00',
    updateTime: '2026-11-05T12:00:00+08:00'
  }
]

const MOCK_MAINTENANCES = [
  {
    id: 4001,
    maintenanceNo: 'MNT-20261126-000041',
    assetId: 9004,
    assetNo: 'AST-2026-000234',
    assetName: '边缘计算终端',
    type: 'REPAIR',
    status: 'IN_PROGRESS',
    reportedBy: 2,
    reportedAt: '2026-11-26T09:00:00+08:00',
    assignedToUserId: 4,
    assignedToName: userName(4),
    problemDescription: '风扇异响，开机后温度偏高',
    startedBy: 4,
    startedAt: '2026-11-26T14:00:00+08:00',
    completedBy: null,
    completedAt: null,
    cost: null,
    result: null,
    completionDisposition: null,
    resultNote: null,
    mediaIds: [],
    cancelReason: null,
    sourceLoanId: null,
    version: 2,
    createTime: '2026-11-26T09:00:00+08:00',
    updateTime: '2026-11-26T14:00:00+08:00'
  },
  {
    id: 4002,
    maintenanceNo: 'MNT-20261114-000034',
    assetId: 9001,
    assetNo: 'AST-2026-000231',
    assetName: 'RIGOL DS1054Z 示波器',
    type: 'MAINTENANCE',
    status: 'COMPLETED',
    reportedBy: 4,
    reportedAt: '2026-11-14T10:30:00+08:00',
    assignedToUserId: 4,
    assignedToName: userName(4),
    problemDescription: '归还后例行保养与校准',
    startedBy: 4,
    startedAt: '2026-11-14T11:00:00+08:00',
    completedBy: 4,
    completedAt: '2026-11-14T15:00:00+08:00',
    cost: 0,
    result: 'MAINTAINED',
    completionDisposition: 'IN_STOCK',
    resultNote: '清洁并完成探头校准',
    mediaIds: [],
    cancelReason: null,
    sourceLoanId: 3005,
    version: 3,
    createTime: '2026-11-14T10:30:00+08:00',
    updateTime: '2026-11-14T15:00:00+08:00'
  },
  {
    id: 4003,
    maintenanceNo: 'MNT-20261127-000043',
    assetId: 9010,
    assetNo: 'AST-2026-000240',
    assetName: '热风返修台',
    type: 'REPAIR',
    status: 'CREATED',
    reportedBy: 2,
    reportedAt: '2026-11-27T09:00:00+08:00',
    assignedToUserId: null,
    assignedToName: null,
    problemDescription: '加热芯升温异常，需要检修',
    startedBy: null,
    startedAt: null,
    completedBy: null,
    completedAt: null,
    cost: null,
    result: null,
    completionDisposition: null,
    resultNote: null,
    mediaIds: [],
    cancelReason: null,
    sourceLoanId: null,
    version: 1,
    createTime: '2026-11-27T09:00:00+08:00',
    updateTime: '2026-11-27T09:00:00+08:00'
  }
]

// ========== Mock 辅助 ==========

function mockFail(code, msg, reason, data = null) {
  return Promise.reject({ code, msg, reason, data: { ...(data || {}), traceId: mockTraceId('w47') } })
}

function scenarioConflict() {
  if (currentMockScenario() === 'conflict') {
    return mockFail(409, '资产已被他人更新，请刷新后重试', 'VERSION_CONFLICT', { currentVersion: 999 })
  }
  return null
}

function writeGuard() {
  if (!canAccessAssets()) {
    return mockFail(403, '当前账号没有资产管理权限', 'ASSET_OPERATION_DENIED', null)
  }
  return null
}

function pageOf(list, params = {}) {
  const page = Number(params.page || 1)
  const pageSize = Number(params.pageSize || 20)
  const start = (page - 1) * pageSize
  return {
    items: list.slice(start, start + pageSize),
    page,
    pageSize,
    total: list.length
  }
}

function nextMockId(collection) {
  return collection.reduce((max, item) => Math.max(max, item.id), 0) + 1
}

function assertVersion(entity, expected) {
  if (expected != null && Number(expected) !== Number(entity.version)) {
    return mockFail(409, '数据已被他人更新，请刷新后重试', 'VERSION_CONFLICT', {
      currentVersion: entity.version
    })
  }
  return null
}

function sortedCopy(list, sortStr, allowed, fallbackField) {
  const [rawField, direction] = String(sortStr || `${fallbackField},desc`).split(',')
  const field = allowed.includes(rawField) ? rawField : fallbackField
  return [...list].sort((a, b) => {
    const left = a[field] ?? ''
    const right = b[field] ?? ''
    const result = left > right ? 1 : left < right ? -1 : 0
    return direction === 'asc' ? result : -result
  })
}

function isAssetVisible(asset) {
  if (!asset) return false
  if (hasRole(ROLE.SYSTEM_ADMIN) || hasRole(ROLE.TEACHER) || hasRole(ROLE.STOCK_KEEPER)) return true
  if (asset.projectId == null) return true
  const allowed = MOCK_USER_PROJECTS[currentUserId()] || []
  return allowed.includes(Number(asset.projectId))
}

function requireVisibleAsset(assetId) {
  return MOCK_ASSETS.find((asset) => Number(asset.id) === Number(assetId) && isAssetVisible(asset)) || null
}

function isLoanVisible(loan) {
  if (!loan) return false
  if (hasRole(ROLE.SYSTEM_ADMIN) || hasRole(ROLE.TEACHER) || hasRole(ROLE.STOCK_KEEPER)) return true
  return Number(loan.borrowerUserId) === Number(currentUserId())
}

function requireVisibleLoan(loanId) {
  return MOCK_LOANS.find((loan) => Number(loan.id) === Number(loanId) && isLoanVisible(loan)) || null
}

function isMaintenanceVisible(maintenance) {
  if (!maintenance) return false
  const asset = MOCK_ASSETS.find((item) => Number(item.id) === Number(maintenance.assetId))
  return isAssetVisible(asset)
}

function requireVisibleMaintenance(id) {
  return MOCK_MAINTENANCES.find((item) => Number(item.id) === Number(id) && isMaintenanceVisible(item)) || null
}

function activeLoanFor(assetId) {
  return MOCK_LOANS.find(
    (loan) => Number(loan.assetId) === Number(assetId)
      && [LOAN_STATUS.REQUESTED, LOAN_STATUS.BORROWED, LOAN_STATUS.RETURN_REQUESTED].includes(loan.status)
  )
}

function activeMaintenanceFor(assetId) {
  return MOCK_MAINTENANCES.find(
    (item) => Number(item.assetId) === Number(assetId)
      && [MAINTENANCE_STATUS.CREATED, MAINTENANCE_STATUS.IN_PROGRESS].includes(item.status)
  )
}

function refreshAvailability(asset) {
  asset.availability = deriveAvailability(asset, MOCK_LOANS)
  return asset
}

function assetSummary(asset) {
  refreshAvailability(asset)
  return publicAsset(asset)
}

function loanSummary(loan) {
  return publicLoan({ ...loan })
}

function maintenanceSummary(item) {
  return { ...item }
}

// ========== 幂等（契约 §8.2） ==========

const MOCK_IDEMPOTENCY = new Map()

function withIdempotency(operation, key, payload, handler) {
  if (!key) return handler()
  const storeKey = `${operation}:${key}`
  const digest = requestDigest(payload || {})
  const existing = MOCK_IDEMPOTENCY.get(storeKey)
  if (existing) {
    if (existing.digest !== digest) {
      return mockFail(409, '幂等键已用于不同请求', 'IDEMPOTENCY_KEY_REUSED', null)
    }
    return Promise.resolve(existing.result)
  }
  const result = handler()
  if (result && typeof result.then === 'function') {
    return result.then((resolved) => {
      MOCK_IDEMPOTENCY.set(storeKey, { digest, result: resolved })
      return resolved
    })
  }
  MOCK_IDEMPOTENCY.set(storeKey, { digest, result })
  return Promise.resolve(result)
}

function guardWrite(idempotencyKey) {
  const guard = writeGuard()
  if (guard) return guard
  const conflict = scenarioConflict()
  if (conflict) return conflict
  return null
}

// ========== 资产业务校验 ==========

function validateAssetPayload(payload, { requireAll = true } = {}) {
  if (requireAll) {
    if (!payload?.name || String(payload.name).trim().length < 2) {
      return mockFail(400, '资产名称需 2-120 字符', 'INVALID_PARAMETER', null)
    }
    if (!payload?.categoryId) {
      return mockFail(400, '必须选择有效的资产分类', 'ASSET_CATEGORY_INVALID', null)
    }
    if (!payload?.location || String(payload.location).trim().length < 1) {
      return mockFail(400, '必须填写存放位置', 'INVALID_PARAMETER', null)
    }
    if (!payload?.responsibleUserId) {
      return mockFail(400, '必须指定责任人', 'INVALID_PARAMETER', null)
    }
    if (!payload?.purchaseSource) {
      return mockFail(400, '必须选择资产来源', 'INVALID_PARAMETER', null)
    }
  }
  if (payload?.purchaseSource && payload.purchaseSource !== PURCHASE_SOURCE.PURCHASE) {
    if (!payload?.purchaseSourceNote || String(payload.purchaseSourceNote).trim().length < 1) {
      return mockFail(400, '非采购来源必须填写来源说明', 'INVALID_PARAMETER', null)
    }
  }
  if (payload?.purchaseDate && Date.parse(payload.purchaseDate) > Date.now()) {
    return mockFail(400, '采购日期不得晚于当前日期', 'INVALID_PARAMETER', null)
  }
  if (payload?.serialNo) {
    const normalized = String(payload.serialNo).trim().toUpperCase()
    const duplicate = MOCK_ASSETS.find(
      (asset) => asset.serialNo && String(asset.serialNo).toUpperCase() === normalized
        && Number(asset.id) !== Number(payload.id)
    )
    if (duplicate) return mockFail(409, '序列号已存在', 'ASSET_SERIAL_NO_DUPLICATE', null)
  }
  return null
}

function applyAssetPayload(asset, payload) {
  const editable = [
    'name', 'categoryId', 'model', 'serialNo', 'location', 'responsibleUserId',
    'purchaseSource', 'purchaseSourceNote', 'purchaseDate', 'purchasePrice',
    'projectId', 'notes'
  ]
  for (const field of editable) {
    if (Object.prototype.hasOwnProperty.call(payload, field)) {
      asset[field] = payload[field] === '' ? null : payload[field]
    }
  }
  if (Object.prototype.hasOwnProperty.call(payload, 'categoryId')) {
    asset.categoryName = categoryName(asset.categoryId)
    asset.placeholderKey = placeholderKeyFor(asset.assetNo, asset.categoryId)
  }
  if (Object.prototype.hasOwnProperty.call(payload, 'responsibleUserId')) {
    asset.responsibleUserName = userName(asset.responsibleUserId)
  }
  if (Object.prototype.hasOwnProperty.call(payload, 'projectId')) {
    asset.projectName = asset.projectId == null ? null : (MOCK_PROJECT_NAMES[asset.projectId] || `项目 ${asset.projectId}`)
  }
}

function nextAssetNo() {
  const max = MOCK_ASSETS.reduce((acc, asset) => {
    const num = Number(String(asset.assetNo).split('-').pop())
    return Number.isFinite(num) ? Math.max(acc, num) : acc
  }, 231)
  return `AST-2026-${String(max + 1).padStart(6, '0')}`
}

// ========== 资产查询与命令 ==========

export function listAssets(params = {}) {
  if (!getMockEnabled()) return request.get('/api/assets', { params })
  if (!canAccessAssets()) {
    return mockFail(403, '当前账号没有资产访问权限', 'ASSET_OPERATION_DENIED', null)
  }
  const scenario = currentMockScenario()
  if (scenario === 'permission') return mockFail(403, '当前验收场景无资产访问权限', 'ASSET_OPERATION_DENIED', null)
  if (scenario === 'error') return mockFail(500, '资产列表加载失败', 'INTERNAL_ERROR', null)
  if (scenario === 'loading') {
    return mockDelay(1400).then(() => pageOf([], { ...params, page: 1 }))
  }
  if (scenario === 'empty') {
    return Promise.resolve(pageOf([], params))
  }
  let list = MOCK_ASSETS.filter(isAssetVisible)
  if (scenario === 'maintenance') list = list.filter((asset) => asset.status === ASSET_STATUS.MAINTENANCE)
  if (scenario === 'unavailable') list = list.filter((asset) => [ASSET_STATUS.RETIRED, ASSET_STATUS.LOST].includes(asset.status))
  if (params.status) list = list.filter((asset) => asset.status === params.status)
  if (params.availability) list = list.filter((asset) => refreshAvailability(asset).availability === params.availability)
  if (params.categoryId) list = list.filter((asset) => Number(asset.categoryId) === Number(params.categoryId))
  if (params.projectId) list = list.filter((asset) => Number(asset.projectId) === Number(params.projectId))
  if (params.responsibleUserId) list = list.filter((asset) => Number(asset.responsibleUserId) === Number(params.responsibleUserId))
  const keyword = String(params.keyword || '').trim().toLowerCase()
  if (keyword) {
    list = list.filter((asset) => [asset.assetNo, asset.name, asset.model, asset.serialNo]
      .filter(Boolean)
      .some((value) => String(value).toLowerCase().includes(keyword)))
  }
  const sorted = sortedCopy(
    list,
    params.sortBy ? `${params.sortBy},${params.sortOrder || 'desc'}` : '',
    ['assetNo', 'name', 'status', 'updateTime', 'purchaseDate', 'location'],
    'updateTime'
  )
  return Promise.resolve(pageOf(sorted.map(assetSummary), params))
}

export function getAsset(assetId) {
  if (!getMockEnabled()) return request.get(`/api/assets/${assetId}`)
  if (!canAccessAssets()) return mockFail(403, '当前账号没有资产访问权限', 'ASSET_OPERATION_DENIED', null)
  const scenario = currentMockScenario()
  if (!requireVisibleAsset(assetId)) return mockFail(404, '资产不存在', 'ASSET_NOT_FOUND', null)
  if (scenario === 'permission') return mockFail(404, '资产不存在', 'ASSET_NOT_FOUND', null)
  if (scenario === 'error') return mockFail(500, '资产详情加载失败', 'INTERNAL_ERROR', null)
  const asset = requireVisibleAsset(assetId)
  if (scenario === 'loading') return mockDelay(1400).then(() => assetSummary(asset))
  return Promise.resolve(assetSummary(asset))
}

export function createAsset(payload, idempotencyKey) {
  if (!getMockEnabled()) {
    return request.post('/api/assets', payload, { headers: idempotencyHeaders(idempotencyKey) })
  }
  const guard = guardWrite(idempotencyKey)
  if (guard) return guard
  if (!canManageAssets()) return mockFail(403, '仅系统管理员或库存管理员可创建资产', 'ASSET_OPERATION_DENIED', null)
  return withIdempotency('POST /api/assets', idempotencyKey, payload, () => {
    const invalid = validateAssetPayload(payload)
    if (invalid) return invalid
    const id = nextMockId(MOCK_ASSETS)
    const assetNo = nextAssetNo()
    const asset = baseAsset({
      id,
      assetNo,
      name: payload.name,
      categoryId: payload.categoryId,
      location: payload.location,
      responsibleUserId: payload.responsibleUserId,
      responsibleUserName: userName(payload.responsibleUserId),
      status: ASSET_STATUS.IN_STOCK,
      availability: ASSET_AVAILABILITY.AVAILABLE,
      purchaseSource: payload.purchaseSource,
      createTime: nowIso(),
      updateTime: nowIso(),
      createdBy: currentUserId() ?? 1,
      updatedBy: currentUserId() ?? 1
    })
    applyAssetPayload(asset, payload)
    asset.version = 1
    MOCK_ASSETS.push(asset)
    return Promise.resolve(assetSummary(asset))
  })
}

export function updateAsset(assetId, payload, idempotencyKey) {
  if (!getMockEnabled()) {
    return request.put(`/api/assets/${assetId}`, payload, { headers: idempotencyHeaders(idempotencyKey) })
  }
  const guard = guardWrite(idempotencyKey)
  if (guard) return guard
  if (!canManageAssets()) return mockFail(403, '仅系统管理员或库存管理员可编辑资产', 'ASSET_OPERATION_DENIED', null)
  return withIdempotency(`PUT /api/assets/${assetId}`, idempotencyKey, payload, () => {
    const asset = requireVisibleAsset(assetId)
    if (!asset) return mockFail(404, '资产不存在', 'ASSET_NOT_FOUND', null)
    const stale = assertVersion(asset, payload?.assetVersion)
    if (stale) return stale
    const invalid = validateAssetPayload({ ...payload, id: asset.id }, { requireAll: false })
    if (invalid) return invalid
    applyAssetPayload(asset, payload)
    asset.version += 1
    asset.updateTime = nowIso()
    asset.updatedBy = currentUserId() ?? asset.updatedBy
    return Promise.resolve(assetSummary(asset))
  })
}

function assetStatusCommand(path, assetId, payload, idempotencyKey, mutate) {
  if (!getMockEnabled()) {
    return request.post(`/api/assets/${assetId}/${path}`, payload, { headers: idempotencyHeaders(idempotencyKey) })
  }
  const guard = guardWrite(idempotencyKey)
  if (guard) return guard
  return withIdempotency(`POST /api/assets/${assetId}/${path}`, idempotencyKey, payload, () => {
    const asset = requireVisibleAsset(assetId)
    if (!asset) return mockFail(404, '资产不存在', 'ASSET_NOT_FOUND', null)
    const stale = assertVersion(asset, payload?.assetVersion)
    if (stale) return stale
    const denied = mutate(asset, payload)
    if (denied) return denied
    asset.version += 1
    asset.updateTime = nowIso()
    asset.updatedBy = currentUserId() ?? asset.updatedBy
    return Promise.resolve(assetSummary(asset))
  })
}

export function retireAsset(assetId, payload, idempotencyKey) {
  return assetStatusCommand('retire', assetId, payload, idempotencyKey, (asset) => {
    if (!canRetireAsset()) return mockFail(403, '仅系统管理员可退役资产', 'ASSET_RETIRE_DENIED', null)
    if (asset.status !== ASSET_STATUS.IN_STOCK) {
      return mockFail(409, '仅 IN_STOCK 资产可退役', 'ASSET_STATE_CONFLICT', null)
    }
    if (!payload?.reason) return mockFail(400, '必须填写退役原因', 'INVALID_PARAMETER', null)
    asset.status = ASSET_STATUS.RETIRED
    asset.availability = ASSET_AVAILABILITY.RETIRED
    return null
  })
}

export function markAssetLost(assetId, payload, idempotencyKey) {
  return assetStatusCommand('mark-lost', assetId, payload, idempotencyKey, (asset) => {
    if (!canMarkLost()) return mockFail(403, '仅系统管理员可标记遗失', 'ASSET_OPERATION_DENIED', null)
    if (![ASSET_STATUS.IN_STOCK, ASSET_STATUS.BORROWED].includes(asset.status)) {
      return mockFail(409, '仅 IN_STOCK 或 BORROWED 资产可标记遗失', 'ASSET_STATE_CONFLICT', null)
    }
    if (!payload?.reason) return mockFail(400, '必须填写遗失原因', 'INVALID_PARAMETER', null)
    asset.status = ASSET_STATUS.LOST
    asset.availability = ASSET_AVAILABILITY.LOST
    const loan = activeLoanFor(asset.id)
    if (loan) {
      loan.status = LOAN_STATUS.LOST
      loan.version += 1
      loan.updateTime = nowIso()
    }
    return null
  })
}

export function recoverAsset(assetId, payload, idempotencyKey) {
  return assetStatusCommand('recover', assetId, payload, idempotencyKey, (asset) => {
    if (!canRecoverAsset()) return mockFail(403, '仅系统管理员可恢复资产', 'ASSET_OPERATION_DENIED', null)
    if (asset.status !== ASSET_STATUS.LOST) {
      return mockFail(409, '仅 LOST 资产可恢复', 'ASSET_STATE_CONFLICT', null)
    }
    if (![ASSET_STATUS.IN_STOCK, ASSET_STATUS.MAINTENANCE].includes(payload?.disposition)) {
      return mockFail(400, '恢复去向必须为 IN_STOCK 或 MAINTENANCE', 'INVALID_PARAMETER', null)
    }
    if (!payload?.reason || !payload?.location || !payload?.inspectionNote) {
      return mockFail(400, '恢复必须填写原因、位置与检查结果', 'INVALID_PARAMETER', null)
    }
    asset.location = payload.location
    asset.status = payload.disposition
    asset.availability = asset.status === ASSET_STATUS.MAINTENANCE
      ? ASSET_AVAILABILITY.MAINTENANCE
      : ASSET_AVAILABILITY.AVAILABLE
    return null
  })
}

export function createAssetFromInventory(payload, idempotencyKey) {
  if (!getMockEnabled()) {
    return request.post('/api/assets/from-inventory', payload, { headers: idempotencyHeaders(idempotencyKey) })
  }
  const guard = guardWrite(idempotencyKey)
  if (guard) return guard
  if (!canConvertInventory()) {
    return mockFail(403, '仅系统管理员或库存管理员可执行库存转资产', 'ASSET_OPERATION_DENIED', null)
  }
  return withIdempotency('POST /api/assets/from-inventory', idempotencyKey, payload, () => {
    if (!payload?.batchId) return mockFail(400, '必须指定来源批次', 'INVALID_PARAMETER', null)
    const invalid = validateAssetPayload(payload)
    if (invalid) return invalid
    const id = nextMockId(MOCK_ASSETS)
    const asset = baseAsset({
      id,
      assetNo: nextAssetNo(),
      name: payload.name,
      categoryId: payload.categoryId,
      location: payload.location,
      responsibleUserId: payload.responsibleUserId,
      responsibleUserName: userName(payload.responsibleUserId),
      status: ASSET_STATUS.IN_STOCK,
      availability: ASSET_AVAILABILITY.AVAILABLE,
      purchaseSource: payload.purchaseSource || PURCHASE_SOURCE.PURCHASE,
      sourceInventoryBatchId: payload.batchId,
      sourceMovementId: 9900 + id,
      createTime: nowIso(),
      updateTime: nowIso(),
      createdBy: currentUserId() ?? 1,
      updatedBy: currentUserId() ?? 1
    })
    applyAssetPayload(asset, payload)
    MOCK_ASSETS.push(asset)
    return Promise.resolve(assetSummary(asset))
  })
}

// ========== 资产分类 ==========

export function listAssetCategories(params = {}) {
  if (!getMockEnabled()) {
    return request.get('/api/asset-categories', { params }).then((data) => {
      const items = Array.isArray(data) ? data : (data?.items || [])
      return { items, total: items.length }
    })
  }
  if (!canAccessAssets()) return mockFail(403, '当前账号没有资产访问权限', 'ASSET_OPERATION_DENIED', null)
  if (currentMockScenario() === 'error') return mockFail(500, '资产分类加载失败', 'INTERNAL_ERROR', null)
  if (currentMockScenario() === 'empty') return Promise.resolve({ items: [], total: 0 })
  let list = [...MOCK_CATEGORIES]
  if (params.status) list = list.filter((item) => item.status === params.status)
  list = sortedCopy(list, 'sortOrder,asc', ['sortOrder', 'name'], 'sortOrder')
  return Promise.resolve({ items: list, total: list.length })
}

export function createAssetCategory(payload, idempotencyKey) {
  if (!getMockEnabled()) {
    return request.post('/api/asset-categories', payload, { headers: idempotencyHeaders(idempotencyKey) })
  }
  const guard = guardWrite(idempotencyKey)
  if (guard) return guard
  if (!canManageAssets()) return mockFail(403, '仅系统管理员或库存管理员可维护分类', 'ASSET_OPERATION_DENIED', null)
  return withIdempotency('POST /api/asset-categories', idempotencyKey, payload, () => {
    if (!payload?.code || !/^[A-Z][A-Z0-9_]{1,31}$/.test(payload.code)) {
      return mockFail(400, '分类编码需符合 [A-Z][A-Z0-9_]{1,31}', 'INVALID_PARAMETER', null)
    }
    if (MOCK_CATEGORIES.some((item) => item.code === payload.code)) {
      return mockFail(409, '分类编码已存在', 'ASSET_CATEGORY_INVALID', null)
    }
    if (!payload?.name || String(payload.name).trim().length < 2) {
      return mockFail(400, '分类名称需 2-60 字符', 'INVALID_PARAMETER', null)
    }
    const category = {
      id: nextMockId(MOCK_CATEGORIES),
      code: payload.code,
      name: payload.name,
      parentId: payload.parentId ?? null,
      status: ASSET_CATEGORY_STATUS.ACTIVE,
      sortOrder: payload.sortOrder ?? 100,
      version: 1,
      createdBy: currentUserId() ?? 1,
      updatedBy: currentUserId() ?? 1,
      createTime: nowIso(),
      updateTime: nowIso()
    }
    MOCK_CATEGORIES.push(category)
    return Promise.resolve({ ...category })
  })
}

export function updateAssetCategory(categoryId, payload, idempotencyKey) {
  if (!getMockEnabled()) {
    return request.put(`/api/asset-categories/${categoryId}`, payload, { headers: idempotencyHeaders(idempotencyKey) })
  }
  const guard = guardWrite(idempotencyKey)
  if (guard) return guard
  if (!canManageAssets()) return mockFail(403, '仅系统管理员或库存管理员可维护分类', 'ASSET_OPERATION_DENIED', null)
  return withIdempotency(`PUT /api/asset-categories/${categoryId}`, idempotencyKey, payload, () => {
    const category = MOCK_CATEGORIES.find((item) => Number(item.id) === Number(categoryId))
    if (!category) return mockFail(404, '资产分类不存在', 'ASSET_CATEGORY_NOT_FOUND', null)
    const stale = assertVersion(category, payload?.version)
    if (stale) return stale
    if (payload?.name != null) category.name = payload.name
    if (payload?.sortOrder != null) category.sortOrder = payload.sortOrder
    category.version += 1
    category.updateTime = nowIso()
    category.updatedBy = currentUserId() ?? category.updatedBy
    return Promise.resolve({ ...category })
  })
}

function categoryStatusCommand(action, categoryId, payload, idempotencyKey) {
  if (!getMockEnabled()) {
    return request.post(`/api/asset-categories/${categoryId}/${action}`, payload, { headers: idempotencyHeaders(idempotencyKey) })
  }
  const guard = guardWrite(idempotencyKey)
  if (guard) return guard
  if (!canManageAssets()) return mockFail(403, '仅系统管理员或库存管理员可维护分类', 'ASSET_OPERATION_DENIED', null)
  return withIdempotency(`POST /api/asset-categories/${categoryId}/${action}`, idempotencyKey, payload, () => {
    const category = MOCK_CATEGORIES.find((item) => Number(item.id) === Number(categoryId))
    if (!category) return mockFail(404, '资产分类不存在', 'ASSET_CATEGORY_NOT_FOUND', null)
    const stale = assertVersion(category, payload?.version)
    if (stale) return stale
    if (action === 'deactivate') {
      const inUse = MOCK_ASSETS.some(
        (asset) => Number(asset.categoryId) === Number(categoryId)
          && [ASSET_STATUS.IN_STOCK, ASSET_STATUS.BORROWED, ASSET_STATUS.MAINTENANCE].includes(asset.status)
      )
      if (inUse) return mockFail(409, '存在在库/借出/维护资产，不能停用分类', 'ASSET_CATEGORY_INVALID', null)
      category.status = ASSET_CATEGORY_STATUS.INACTIVE
    } else {
      category.status = ASSET_CATEGORY_STATUS.ACTIVE
    }
    category.version += 1
    category.updateTime = nowIso()
    return Promise.resolve({ ...category })
  })
}

export function deactivateAssetCategory(categoryId, payload, idempotencyKey) {
  return categoryStatusCommand('deactivate', categoryId, payload, idempotencyKey)
}

export function restoreAssetCategory(categoryId, payload, idempotencyKey) {
  return categoryStatusCommand('restore', categoryId, payload, idempotencyKey)
}

// ========== 借用与归还 ==========

export function listAssetLoans(params = {}) {
  if (!getMockEnabled()) return request.get('/api/asset-loans', { params })
  if (!canAccessAssets()) return mockFail(403, '当前账号没有资产访问权限', 'ASSET_OPERATION_DENIED', null)
  const scenario = currentMockScenario()
  if (scenario === 'permission') return mockFail(403, '当前验收场景无借用访问权限', 'ASSET_OPERATION_DENIED', null)
  if (scenario === 'error') return mockFail(500, '借用列表加载失败', 'INTERNAL_ERROR', null)
  if (scenario === 'loading') {
    return mockDelay(1400).then(() => pageOf([], params))
  }
  if (scenario === 'empty') return Promise.resolve(pageOf([], params))
  let list = MOCK_LOANS.filter(isLoanVisible)
  if (params.borrowerUserId) {
    list = list.filter((loan) => Number(loan.borrowerUserId) === Number(params.borrowerUserId))
  }
  if (params.status) list = list.filter((loan) => loan.status === params.status)
  if (params.assetId) list = list.filter((loan) => Number(loan.assetId) === Number(params.assetId))
  if (params.projectId) list = list.filter((loan) => Number(loan.projectId) === Number(params.projectId))
  if (params.overdue === true || params.overdue === 'true') {
    list = list.filter((loan) => isLoanOverdue(loan))
  }
  if (scenario === 'overdue') list = list.filter((loan) => isLoanOverdue(loan))
  const keyword = String(params.keyword || '').trim().toLowerCase()
  if (keyword) {
    list = list.filter((loan) => [loan.loanNo, loan.assetNo, loan.assetName, loan.borrowerName, loan.purpose]
      .filter(Boolean)
      .some((value) => String(value).toLowerCase().includes(keyword)))
  }
  const sorted = sortedCopy(list, params.sort, ['createTime', 'updateTime', 'dueAt', 'loanNo', 'status'], 'updateTime')
  return Promise.resolve(pageOf(sorted.map(loanSummary), params))
}

export function getAssetLoan(loanId) {
  if (!getMockEnabled()) return request.get(`/api/asset-loans/${loanId}`)
  if (!canAccessAssets()) return mockFail(403, '当前账号没有资产访问权限', 'ASSET_OPERATION_DENIED', null)
  const scenario = currentMockScenario()
  if (!requireVisibleLoan(loanId)) return mockFail(404, '借用记录不存在', 'ASSET_LOAN_NOT_FOUND', null)
  if (scenario === 'permission') return mockFail(404, '借用记录不存在', 'ASSET_LOAN_NOT_FOUND', null)
  if (scenario === 'error') return mockFail(500, '借用详情加载失败', 'INTERNAL_ERROR', null)
  return Promise.resolve(loanSummary(requireVisibleLoan(loanId)))
}

export function createAssetLoan(payload, idempotencyKey) {
  if (!getMockEnabled()) {
    return request.post('/api/asset-loans', payload, { headers: idempotencyHeaders(idempotencyKey) })
  }
  const guard = guardWrite(idempotencyKey)
  if (guard) return guard
  if (!canCreateLoan()) return mockFail(403, '当前账号不可发起借用', 'ASSET_OPERATION_DENIED', null)
  return withIdempotency('POST /api/asset-loans', idempotencyKey, payload, () => {
    const asset = requireVisibleAsset(payload?.assetId)
    if (!asset) return mockFail(404, '资产不存在', 'ASSET_NOT_FOUND', null)
    if (!payload?.purpose || String(payload.purpose).trim().length < 2) {
      return mockFail(400, '借用用途需 2-500 字符', 'INVALID_PARAMETER', null)
    }
    if (!payload?.dueAt || Date.parse(payload.dueAt) <= Date.now()) {
      return mockFail(400, '归还时间必须晚于当前时间', 'ASSET_DUE_AT_INVALID', null)
    }
    const existing = activeLoanFor(asset.id)
    if (existing) return mockFail(409, '该资产已有进行中借用', 'ASSET_LOAN_ACTIVE_EXISTS', { loanId: existing.id })
    if (activeMaintenanceFor(asset.id) || asset.status === ASSET_STATUS.MAINTENANCE) {
      return mockFail(409, '资产维护中，暂不可借用', 'ASSET_STATE_CONFLICT', null)
    }    if (asset.status !== ASSET_STATUS.IN_STOCK) {
      return mockFail(409, '资产当前不可借用', 'ASSET_STATE_CONFLICT', null)
    }
    const id = nextMockId(MOCK_LOANS)
    const loan = {
      id,
      loanNo: `LOAN-${new Date().toISOString().slice(0, 10).replace(/-/g, '')}-${String(id).padStart(6, '0')}`,
      assetId: asset.id,
      assetNo: asset.assetNo,
      assetName: asset.name,
      borrowerUserId: currentUserId() ?? 2,
      borrowerName: userName(currentUserId() ?? 2),
      projectId: payload.projectId ?? null,
      projectName: payload.projectId ? (MOCK_PROJECT_NAMES[payload.projectId] || `项目 ${payload.projectId}`) : null,
      purpose: payload.purpose,
      dueAt: payload.dueAt,
      status: LOAN_STATUS.REQUESTED,
      handoverCondition: null,
      handoverMediaIds: [],
      handedOverBy: null,
      handedOverAt: null,
      returnReportedCondition: null,
      returnNote: null,
      returnMediaIds: [],
      returnRequestedAt: null,
      acceptedCondition: null,
      acceptedNote: null,
      acceptedBy: null,
      acceptedAt: null,
      cancelReason: null,
      canceledBy: null,
      canceledAt: null,
      version: 1,
      createTime: nowIso(),
      updateTime: nowIso()
    }
    MOCK_LOANS.push(loan)
    refreshAvailability(asset)
    return Promise.resolve(loanSummary(loan))
  })
}

export function cancelAssetLoan(loanId, payload, idempotencyKey) {
  if (!getMockEnabled()) {
    return request.post(`/api/asset-loans/${loanId}/cancel`, payload, { headers: idempotencyHeaders(idempotencyKey) })
  }
  const guard = guardWrite(idempotencyKey)
  if (guard) return guard
  return withIdempotency(`POST /api/asset-loans/${loanId}/cancel`, idempotencyKey, payload, () => {
    const loan = requireVisibleLoan(loanId)
    if (!loan) return mockFail(404, '借用记录不存在', 'ASSET_LOAN_NOT_FOUND', null)
    const allowedActor = isLoanBorrower(loan) || hasRole(ROLE.SYSTEM_ADMIN)
    if (!allowedActor) return mockFail(403, '仅借用人或系统管理员可取消待交接申请', 'ASSET_OPERATION_DENIED', null)
    const stale = assertVersion(loan, payload?.loanVersion)
    if (stale) return stale
    if (loan.status !== LOAN_STATUS.REQUESTED) {
      return mockFail(409, '仅 REQUESTED 借用可取消', 'ASSET_LOAN_INVALID_TRANSITION', null)
    }
    loan.status = LOAN_STATUS.CANCELED
    loan.cancelReason = payload?.reason || null
    loan.canceledBy = currentUserId()
    loan.canceledAt = nowIso()
    loan.version += 1
    loan.updateTime = nowIso()
    const asset = MOCK_ASSETS.find((item) => Number(item.id) === Number(loan.assetId))
    if (asset) refreshAvailability(asset)
    return Promise.resolve(loanSummary(loan))
  })
}

export function confirmHandover(loanId, payload, idempotencyKey) {
  if (!getMockEnabled()) {
    return request.post(`/api/asset-loans/${loanId}/confirm-handover`, payload, { headers: idempotencyHeaders(idempotencyKey) })
  }
  const guard = guardWrite(idempotencyKey)
  if (guard) return guard
  return withIdempotency(`POST /api/asset-loans/${loanId}/confirm-handover`, idempotencyKey, payload, () => {
    const loan = requireVisibleLoan(loanId)
    if (!loan) return mockFail(404, '借用记录不存在', 'ASSET_LOAN_NOT_FOUND', null)
    if (!canHandover()) return mockFail(403, '仅库存管理员或系统管理员可确认交接', 'ASSET_HANDOVER_DENIED', null)
    if (loan.status !== LOAN_STATUS.REQUESTED) {
      return mockFail(409, '仅待交接申请可确认交接', 'ASSET_LOAN_INVALID_TRANSITION', null)
    }
    const asset = MOCK_ASSETS.find((item) => Number(item.id) === Number(loan.assetId))
    if (!asset) return mockFail(404, '资产不存在', 'ASSET_NOT_FOUND', null)
    const staleLoan = assertVersion(loan, payload?.loanVersion)
    if (staleLoan) return staleLoan
    const staleAsset = assertVersion(asset, payload?.assetVersion)
    if (staleAsset) return staleAsset
    if (asset.status !== ASSET_STATUS.IN_STOCK) {
      return mockFail(409, '资产状态已变化，不可交接', 'ASSET_STATE_CONFLICT', { assetId: asset.id, currentVersion: asset.version })
    }
    if (!payload?.condition || String(payload.condition).trim().length < 1) {
      return mockFail(400, '确认交接必须填写交接状况', 'INVALID_PARAMETER', null)
    }
    loan.status = LOAN_STATUS.BORROWED
    loan.handoverCondition = payload.condition
    loan.handoverMediaIds = Array.isArray(payload.mediaIds) ? payload.mediaIds.slice(0, 5) : []
    loan.handedOverBy = currentUserId()
    loan.handedOverAt = nowIso()
    loan.version += 1
    loan.updateTime = nowIso()
    asset.status = ASSET_STATUS.BORROWED
    asset.availability = ASSET_AVAILABILITY.BORROWED
    asset.version += 1
    asset.updateTime = nowIso()
    return Promise.resolve({
      loanId: loan.id,
      loanNo: loan.loanNo,
      loanStatus: loan.status,
      loanVersion: loan.version,
      assetId: asset.id,
      assetStatus: asset.status,
      assetVersion: asset.version,
      overdue: isLoanOverdue(loan)
    })
  })
}

export function requestAssetReturn(loanId, payload, idempotencyKey) {
  if (!getMockEnabled()) {
    return request.post(`/api/asset-loans/${loanId}/request-return`, payload, { headers: idempotencyHeaders(idempotencyKey) })
  }
  const guard = guardWrite(idempotencyKey)
  if (guard) return guard
  return withIdempotency(`POST /api/asset-loans/${loanId}/request-return`, idempotencyKey, payload, () => {
    const loan = requireVisibleLoan(loanId)
    if (!loan) return mockFail(404, '借用记录不存在', 'ASSET_LOAN_NOT_FOUND', null)
    if (!canRequestReturnLoan(loan)) return mockFail(403, '仅借用人或库管可发起归还', 'ASSET_OPERATION_DENIED', null)
    const stale = assertVersion(loan, payload?.loanVersion)
    if (stale) return stale
    if (loan.status !== LOAN_STATUS.BORROWED) {
      return mockFail(409, '仅借出中的借用可发起归还', 'ASSET_LOAN_INVALID_TRANSITION', null)
    }
    if (![LOAN_CONDITION.NORMAL, LOAN_CONDITION.DAMAGED, LOAN_CONDITION.MISSING_PARTS].includes(payload?.condition)) {
      return mockFail(400, '必须申报归还状况', 'ASSET_RETURN_CONDITION_REQUIRED', null)
    }
    if (payload.condition !== LOAN_CONDITION.NORMAL && (!payload?.note || String(payload.note).trim().length < 2)) {
      return mockFail(400, '损坏或缺件必须填写说明', 'ASSET_RETURN_CONDITION_REQUIRED', null)
    }
    loan.status = LOAN_STATUS.RETURN_REQUESTED
    loan.returnReportedCondition = payload.condition
    loan.returnNote = payload.note || null
    loan.returnMediaIds = Array.isArray(payload.mediaIds) ? payload.mediaIds.slice(0, 5) : []
    loan.returnRequestedAt = nowIso()
    loan.version += 1
    loan.updateTime = nowIso()
    return Promise.resolve(loanSummary(loan))
  })
}

export function confirmAssetReturn(loanId, payload, idempotencyKey) {
  if (!getMockEnabled()) {
    return request.post(`/api/asset-loans/${loanId}/confirm-return`, payload, { headers: idempotencyHeaders(idempotencyKey) })
  }
  const guard = guardWrite(idempotencyKey)
  if (guard) return guard
  return withIdempotency(`POST /api/asset-loans/${loanId}/confirm-return`, idempotencyKey, payload, () => {
    const loan = requireVisibleLoan(loanId)
    if (!loan) return mockFail(404, '借用记录不存在', 'ASSET_LOAN_NOT_FOUND', null)
    if (!canHandover()) return mockFail(403, '仅库存管理员或系统管理员可确认归还', 'ASSET_HANDOVER_DENIED', null)
    if (loan.status !== LOAN_STATUS.RETURN_REQUESTED) {
      return mockFail(409, '仅待归还验收的借用可确认归还', 'ASSET_LOAN_INVALID_TRANSITION', null)
    }
    const asset = MOCK_ASSETS.find((item) => Number(item.id) === Number(loan.assetId))
    if (!asset) return mockFail(404, '资产不存在', 'ASSET_NOT_FOUND', null)
    const staleLoan = assertVersion(loan, payload?.loanVersion)
    if (staleLoan) return staleLoan
    const staleAsset = assertVersion(asset, payload?.assetVersion)
    if (staleAsset) return staleAsset
    if (![LOAN_CONDITION.NORMAL, LOAN_CONDITION.DAMAGED, LOAN_CONDITION.MISSING_PARTS].includes(payload?.acceptedCondition)) {
      return mockFail(400, '必须填写验收状况', 'ASSET_RETURN_CONDITION_REQUIRED', null)
    }
    const isNormal = payload.acceptedCondition === LOAN_CONDITION.NORMAL
    if (!isNormal && (!payload?.acceptedNote || String(payload.acceptedNote).trim().length < 2)) {
      return mockFail(400, '非完好验收必须填写说明', 'ASSET_RETURN_CONDITION_REQUIRED', null)
    }
    loan.status = LOAN_STATUS.RETURNED
    loan.acceptedCondition = payload.acceptedCondition
    loan.acceptedNote = payload.acceptedNote || null
    loan.acceptedBy = currentUserId()
    loan.acceptedAt = nowIso()
    loan.version += 1
    loan.updateTime = nowIso()
    let maintenanceId = null
    if (isNormal) {
      asset.status = ASSET_STATUS.IN_STOCK
    } else {
      asset.status = ASSET_STATUS.MAINTENANCE
      const id = nextMockId(MOCK_MAINTENANCES)
      maintenanceId = id
      MOCK_MAINTENANCES.push({
        id,
        maintenanceNo: `MNT-${new Date().toISOString().slice(0, 10).replace(/-/g, '')}-${String(id).padStart(6, '0')}`,
        assetId: asset.id,
        assetNo: asset.assetNo,
        assetName: asset.name,
        type: MAINTENANCE_TYPE.REPAIR,
        status: MAINTENANCE_STATUS.CREATED,
        reportedBy: currentUserId() ?? 4,
        reportedAt: nowIso(),
        assignedToUserId: null,
        assignedToName: null,
        problemDescription: payload.acceptedNote || '归还验收发现异常',
        startedBy: null,
        startedAt: null,
        completedBy: null,
        completedAt: null,
        cost: null,
        result: null,
        completionDisposition: null,
        resultNote: null,
        mediaIds: Array.isArray(payload.mediaIds) ? payload.mediaIds.slice(0, 10) : [],
        cancelReason: null,
        sourceLoanId: loan.id,
        version: 1,
        createTime: nowIso(),
        updateTime: nowIso()
      })
    }
    refreshAvailability(asset)
    asset.version += 1
    asset.updateTime = nowIso()
    return Promise.resolve({
      loanStatus: loan.status,
      loanVersion: loan.version,
      assetStatus: asset.status,
      assetVersion: asset.version,
      maintenanceId,
      maintenanceStatus: maintenanceId ? MAINTENANCE_STATUS.CREATED : null
    })
  })
}

// ========== 维护 ==========

export function listAssetMaintenances(params = {}) {
  if (!getMockEnabled()) return request.get('/api/asset-maintenances', { params })
  if (!canAccessAssets()) return mockFail(403, '当前账号没有资产访问权限', 'ASSET_OPERATION_DENIED', null)
  const scenario = currentMockScenario()
  if (scenario === 'permission') return mockFail(403, '当前验收场景无维护访问权限', 'ASSET_OPERATION_DENIED', null)
  if (scenario === 'error') return mockFail(500, '维护记录加载失败', 'INTERNAL_ERROR', null)
  if (scenario === 'loading') return mockDelay(1400).then(() => pageOf([], params))
  if (scenario === 'empty') return Promise.resolve(pageOf([], params))
  let list = MOCK_MAINTENANCES.filter(isMaintenanceVisible)
  if (params.status) list = list.filter((item) => item.status === params.status)
  if (params.assetId) list = list.filter((item) => Number(item.assetId) === Number(params.assetId))
  if (params.type) list = list.filter((item) => item.type === params.type)
  if (scenario === 'maintenance') list = list.filter((item) => [MAINTENANCE_STATUS.CREATED, MAINTENANCE_STATUS.IN_PROGRESS].includes(item.status))
  const keyword = String(params.keyword || '').trim().toLowerCase()
  if (keyword) {
    list = list.filter((item) => [item.maintenanceNo, item.assetNo, item.assetName, item.problemDescription]
      .filter(Boolean)
      .some((value) => String(value).toLowerCase().includes(keyword)))
  }
  const sorted = sortedCopy(list, params.sort, ['createTime', 'updateTime', 'maintenanceNo', 'status'], 'updateTime')
  return Promise.resolve(pageOf(sorted.map(maintenanceSummary), params))
}

export function getAssetMaintenance(id) {
  if (!getMockEnabled()) return request.get(`/api/asset-maintenances/${id}`)
  if (!canAccessAssets()) return mockFail(403, '当前账号没有资产访问权限', 'ASSET_OPERATION_DENIED', null)
  const scenario = currentMockScenario()
  if (!requireVisibleMaintenance(id)) return mockFail(404, '维护记录不存在', 'ASSET_MAINTENANCE_NOT_FOUND', null)
  if (scenario === 'permission') return mockFail(404, '维护记录不存在', 'ASSET_MAINTENANCE_NOT_FOUND', null)
  if (scenario === 'error') return mockFail(500, '维护详情加载失败', 'INTERNAL_ERROR', null)
  return Promise.resolve(maintenanceSummary(requireVisibleMaintenance(id)))
}

export function createAssetMaintenance(payload, idempotencyKey) {
  if (!getMockEnabled()) {
    return request.post('/api/asset-maintenances', payload, { headers: idempotencyHeaders(idempotencyKey) })
  }
  const guard = guardWrite(idempotencyKey)
  if (guard) return guard
  if (!canReportMaintenance()) return mockFail(403, '当前账号不可登记维护', 'ASSET_MAINTENANCE_DENIED', null)
  return withIdempotency('POST /api/asset-maintenances', idempotencyKey, payload, () => {
    const asset = requireVisibleAsset(payload?.assetId)
    if (!asset) return mockFail(404, '资产不存在', 'ASSET_NOT_FOUND', null)
    const stale = assertVersion(asset, payload?.assetVersion)
    if (stale) return stale
    if (asset.status !== ASSET_STATUS.IN_STOCK) {
      return mockFail(409, '仅 IN_STOCK 资产可登记维护', 'ASSET_STATE_CONFLICT', null)
    }
    if (activeLoanFor(asset.id)) {
      return mockFail(409, '资产存在进行中借用，必须先完成归还', 'ASSET_STATE_CONFLICT', null)
    }
    if (![MAINTENANCE_TYPE.REPAIR, MAINTENANCE_TYPE.MAINTENANCE, MAINTENANCE_TYPE.INSPECTION].includes(payload?.type)) {
      return mockFail(400, '维护类型非法', 'INVALID_PARAMETER', null)
    }
    if (!payload?.problemDescription || String(payload.problemDescription).trim().length < 2) {
      return mockFail(400, '问题描述需 2-2000 字符', 'INVALID_PARAMETER', null)
    }
    const id = nextMockId(MOCK_MAINTENANCES)
    const maintenance = {
      id,
      maintenanceNo: `MNT-${new Date().toISOString().slice(0, 10).replace(/-/g, '')}-${String(id).padStart(6, '0')}`,
      assetId: asset.id,
      assetNo: asset.assetNo,
      assetName: asset.name,
      type: payload.type,
      status: MAINTENANCE_STATUS.CREATED,
      reportedBy: currentUserId() ?? 2,
      reportedAt: nowIso(),
      assignedToUserId: null,
      assignedToName: null,
      problemDescription: payload.problemDescription,
      startedBy: null,
      startedAt: null,
      completedBy: null,
      completedAt: null,
      cost: null,
      result: null,
      completionDisposition: null,
      resultNote: null,
      mediaIds: Array.isArray(payload.mediaIds) ? payload.mediaIds.slice(0, 10) : [],
      cancelReason: null,
      sourceLoanId: null,
      version: 1,
      createTime: nowIso(),
      updateTime: nowIso()
    }
    MOCK_MAINTENANCES.push(maintenance)
    asset.status = ASSET_STATUS.MAINTENANCE
    refreshAvailability(asset)
    asset.version += 1
    asset.updateTime = nowIso()
    return Promise.resolve(maintenanceSummary(maintenance))
  })
}

function maintenanceCommand(action, id, payload, idempotencyKey, mutate) {
  if (!getMockEnabled()) {
    return request.post(`/api/asset-maintenances/${id}/${action}`, payload, { headers: idempotencyHeaders(idempotencyKey) })
  }
  const guard = guardWrite(idempotencyKey)
  if (guard) return guard
  return withIdempotency(`POST /api/asset-maintenances/${id}/${action}`, idempotencyKey, payload, () => {
    const maintenance = requireVisibleMaintenance(id)
    if (!maintenance) return mockFail(404, '维护记录不存在', 'ASSET_MAINTENANCE_NOT_FOUND', null)
    if (!canManageMaintenance()) return mockFail(403, '仅库存管理员或系统管理员可处理维护', 'ASSET_MAINTENANCE_DENIED', null)
    const stale = assertVersion(maintenance, payload?.version)
    if (stale) return stale
    const asset = MOCK_ASSETS.find((item) => Number(item.id) === Number(maintenance.assetId))
    if (!asset) return mockFail(404, '资产不存在', 'ASSET_NOT_FOUND', null)
    const denied = mutate(maintenance, asset, payload)
    if (denied) return denied
    maintenance.version += 1
    maintenance.updateTime = nowIso()
    refreshAvailability(asset)
    asset.version += 1
    asset.updateTime = nowIso()
    return Promise.resolve(maintenanceSummary(maintenance))
  })
}

export function startAssetMaintenance(id, payload, idempotencyKey) {
  return maintenanceCommand('start', id, payload, idempotencyKey, (maintenance, asset, body) => {
    if (maintenance.status !== MAINTENANCE_STATUS.CREATED) {
      return mockFail(409, '仅待处理维护可开始', 'ASSET_MAINTENANCE_INVALID_TRANSITION', null)
    }
    if (!body?.assignedToUserId) {
      return mockFail(400, '开始维护必须指定处理人', 'INVALID_PARAMETER', null)
    }
    maintenance.status = MAINTENANCE_STATUS.IN_PROGRESS
    maintenance.assignedToUserId = body.assignedToUserId
    maintenance.assignedToName = userName(body.assignedToUserId)
    maintenance.startedBy = currentUserId()
    maintenance.startedAt = nowIso()
    return null
  })
}

export function completeAssetMaintenance(id, payload, idempotencyKey) {
  return maintenanceCommand('complete', id, payload, idempotencyKey, (maintenance, asset, body) => {
    if (maintenance.status !== MAINTENANCE_STATUS.IN_PROGRESS) {
      return mockFail(409, '仅处理中的维护可完成', 'ASSET_MAINTENANCE_INVALID_TRANSITION', null)
    }
    if (![MAINTENANCE_DISPOSITION.IN_STOCK, MAINTENANCE_DISPOSITION.RETIRED].includes(body?.disposition)) {
      return mockFail(400, '维护完成去向非法', 'ASSET_MAINTENANCE_DISPOSITION_INVALID', null)
    }
    if (body.disposition === MAINTENANCE_DISPOSITION.RETIRED && !canCompleteToRetired()) {
      return mockFail(403, '仅系统管理员可确认退役', 'ASSET_RETIRE_DENIED', null)
    }
    if (!body?.result) {
      return mockFail(400, '维护完成必须填写结果', 'ASSET_MAINTENANCE_RESULT_REQUIRED', null)
    }
    if (!body?.resultNote || String(body.resultNote).trim().length < 2) {
      return mockFail(400, '维护完成必须填写结果说明', 'ASSET_MAINTENANCE_RESULT_REQUIRED', null)
    }
    maintenance.status = MAINTENANCE_STATUS.COMPLETED
    maintenance.completedBy = currentUserId()
    maintenance.completedAt = nowIso()
    maintenance.cost = body.cost ?? null
    maintenance.result = body.result
    maintenance.completionDisposition = body.disposition
    maintenance.resultNote = body.resultNote
    asset.status = body.disposition === MAINTENANCE_DISPOSITION.RETIRED
      ? ASSET_STATUS.RETIRED
      : ASSET_STATUS.IN_STOCK
    return null
  })
}

export function cancelAssetMaintenance(id, payload, idempotencyKey) {
  return maintenanceCommand('cancel', id, payload, idempotencyKey, (maintenance, asset, body) => {
    if (maintenance.status !== MAINTENANCE_STATUS.CREATED) {
      return mockFail(409, '仅待处理维护可取消；已开始必须完成并记录结果', 'ASSET_MAINTENANCE_INVALID_TRANSITION', null)
    }
    if (!body?.reason || String(body.reason).trim().length < 2) {
      return mockFail(400, '取消维护必须填写原因', 'INVALID_PARAMETER', null)
    }
    maintenance.status = MAINTENANCE_STATUS.CANCELED
    maintenance.cancelReason = body.reason
    asset.status = ASSET_STATUS.IN_STOCK
    return null
  })
}

// ========== 图片（复用 W44 媒体 ACL） ==========

export function listAssetImages(assetId) {
  if (!getMockEnabled()) return request.get(`/api/assets/${assetId}/images`)
  const asset = requireVisibleAsset(assetId)
  if (!asset) return mockFail(404, '资产不存在', 'ASSET_NOT_FOUND', null)
  const items = (asset.mediaIds || []).map((mediaId, index) => ({
    mediaId,
    primary: Number(asset.primaryMediaId) === Number(mediaId),
    sortOrder: index * 10,
    state: 'READY'
  }))
  return Promise.resolve({ items })
}

export function uploadAssetImage(assetId, file, assetVersion) {
  if (!getMockEnabled()) {
    const form = new FormData()
    form.append('file', file)
    form.append('assetVersion', String(assetVersion ?? ''))
    return request.post(`/api/assets/${assetId}/images`, form)
  }
  const asset = requireVisibleAsset(assetId)
  if (!asset) return mockFail(404, '资产不存在', 'ASSET_NOT_FOUND', null)
  if (!canManageAssets()) return mockFail(403, '仅系统管理员或库存管理员可管理图库', 'MEDIA_OPERATION_DENIED', null)
  if ((asset.mediaIds || []).length >= 5) {
    return mockFail(409, '每个资产最多 5 张 READY 图片', 'MEDIA_LIMIT_EXCEEDED', null)
  }
  const mediaId = 7000 + asset.mediaIds.length + asset.id
  asset.mediaIds = [...(asset.mediaIds || []), mediaId]
  if (!asset.primaryMediaId) asset.primaryMediaId = mediaId
  asset.imageState = 'READY'
  asset.version += 1
  asset.updateTime = nowIso()
  return Promise.resolve({ mediaId, state: 'READY' })
}

export function deleteAssetImage(assetId, mediaId, assetVersion) {
  if (!getMockEnabled()) {
    return request.delete(`/api/assets/${assetId}/images/${mediaId}`, { params: { assetVersion } })
  }
  const asset = requireVisibleAsset(assetId)
  if (!asset) return mockFail(404, '资产不存在', 'ASSET_NOT_FOUND', null)
  if (!canManageAssets()) return mockFail(403, '仅系统管理员或库存管理员可管理图库', 'MEDIA_OPERATION_DENIED', null)
  const stale = assertVersion(asset, assetVersion)
  if (stale) return stale
  asset.mediaIds = (asset.mediaIds || []).filter((id) => Number(id) !== Number(mediaId))
  if (Number(asset.primaryMediaId) === Number(mediaId)) {
    asset.primaryMediaId = asset.mediaIds[0] ?? null
  }
  asset.imageState = asset.primaryMediaId ? 'READY' : 'PLACEHOLDER'
  asset.version += 1
  asset.updateTime = nowIso()
  return Promise.resolve({ mediaId, deleted: true, assetVersion: asset.version })
}

// ========== 兼容辅助 ==========

export function normalizePage(response) {
  if (!response) return { list: [], total: 0 }
  const list = response.items || response.list || []
  return { list, total: response.total ?? list.length }
}
