import request from '@/utils/request'
import { getMockEnabled } from '@/utils/mock'
import { userStore, currentRoles } from '@/store/user'
import { ROLE } from '@/utils/permission'
import { createIdempotencyKey, idempotencyHeaders } from '@/utils/idempotency'
import { isMockScenario, mockDelay, mockReject, mockTraceId } from '@/utils/mockScenario'

/**
 * 资源盘点录入与独立双签复核 API（第 14 周 M04-W03 / W50）
 *
 * 契约来源：docs/contracts/INVENTORY_ISSUANCE_API.md D11（W50 第 14 周 FROZEN）
 * 周任务：docs/weekly/2026-W50.md（唯一实现依据）
 *
 * 真实端点（D11 §HTTP，统一基址 /api/inventory-stocktakes）：
 *   GET  /api/inventory-stocktakes?page&pageSize&status   列表（items 不含 lines）
 *   GET  /api/inventory-stocktakes/{id}                   详情（完整单据含 lines）
 *   POST /api/inventory-stocktakes                        建 DRAFT {"lines":[{"batchId"}]}
 *   POST /api/inventory-stocktakes/{id}/submit            本人录入提交 PENDING_REVIEW
 *   POST /api/inventory-stocktakes/{id}/approve           独立复核通过 POSTED
 *   POST /api/inventory-stocktakes/{id}/reject            独立复核驳回 REJECTED
 *
 * 关键约束（D11）：
 *   - 状态机仅 DRAFT -> PENDING_REVIEW -> POSTED | REJECTED；两终态只读，驳回重建。
 *   - 所有 POST 必带 Idempotency-Key；submit/approve/reject 另带 If-Match: "version"
 *     （submit 用 DRAFT version，复核用 PENDING_REVIEW version，不另传 body version）。
 *   - deltaQuantity 由服务端计算 actual-book，前端绝不发送或决定最终差值；
 *     身份取当前认证主体，拒绝代签；仅 POSTED 入账，前端不决定入账结果。
 *   - STOCK_KEEPER 建单且仅本人录入提交；另一名 STOCK_KEEPER 或 SYSTEM_ADMIN 复核；
 *     管理员身份不解除自审限制。普通成员禁入，响应不含成本/采购来源。
 *   - mock 仅用于并行开发与状态注入（VITE_USE_MOCK），默认关闭。
 */

// ========== 枚举（D11 §字段、状态与权限） ==========

export const STOCKTAKE_STATUS = Object.freeze({
  DRAFT: 'DRAFT',
  PENDING_REVIEW: 'PENDING_REVIEW',
  POSTED: 'POSTED',
  REJECTED: 'REJECTED'
})

export const STOCKTAKE_STATUS_META = Object.freeze({
  [STOCKTAKE_STATUS.DRAFT]: { label: '草稿', tagType: 'info', desc: '已锁定批次账面快照；等待本人录入实盘并提交' },
  [STOCKTAKE_STATUS.PENDING_REVIEW]: { label: '待复核', tagType: 'warning', desc: '已提交实盘；等待另一名库存管理员或管理员独立复核' },
  [STOCKTAKE_STATUS.POSTED]: { label: '已入账', tagType: 'success', desc: '终态；双签完成，非零差已写 STOCKTAKE_ADJUSTMENT 流水' },
  [STOCKTAKE_STATUS.REJECTED]: { label: '已驳回', tagType: 'danger', desc: '终态；未做任何调整，需按最新账面重建盘点' }
})

export const STOCKTAKE_TERMINAL_STATUSES = Object.freeze([
  STOCKTAKE_STATUS.POSTED,
  STOCKTAKE_STATUS.REJECTED
])

/** D11 §错误 reason 全集（前端用于精确匹配，不自行发明） */
export const STOCKTAKE_REASON = Object.freeze({
  INVALID_PARAMETER: 'INVALID_PARAMETER',
  STOCKTAKE_OPERATION_DENIED: 'STOCKTAKE_OPERATION_DENIED',
  STOCKTAKE_SELF_REVIEW: 'STOCKTAKE_SELF_REVIEW',
  STOCKTAKE_NOT_FOUND: 'STOCKTAKE_NOT_FOUND',
  INVENTORY_BATCH_NOT_FOUND: 'INVENTORY_BATCH_NOT_FOUND',
  IDEMPOTENCY_KEY_REUSED: 'IDEMPOTENCY_KEY_REUSED',
  VERSION_CONFLICT: 'VERSION_CONFLICT',
  STOCKTAKE_STATE_CONFLICT: 'STOCKTAKE_STATE_CONFLICT',
  INVENTORY_INSUFFICIENT_STOCK: 'INVENTORY_INSUFFICIENT_STOCK',
  STOCKTAKE_BOOK_CHANGED: 'STOCKTAKE_BOOK_CHANGED',
  INVENTORY_CONCURRENT_CONFLICT: 'INVENTORY_CONCURRENT_CONFLICT',
  STOCKTAKE_TRANSACTION_FAILED: 'STOCKTAKE_TRANSACTION_FAILED'
})

/** 实盘数量精度：decimal(19,3)，四位小数即非法（D11） */
export const QUANTITY_SCALE = 3

// ========== 展示工具 ==========

export function stocktakeStatusMeta(status) {
  return STOCKTAKE_STATUS_META[status] || { label: status || '未知', tagType: 'info', desc: '' }
}

export function isTerminalStocktake(status) {
  return STOCKTAKE_TERMINAL_STATUSES.includes(status)
}

export function formatQuantity(value) {
  if (value === null || value === undefined || value === '') return '—'
  const num = Number(value)
  if (Number.isNaN(num)) return String(value)
  return num.toFixed(QUANTITY_SCALE)
}

// ========== 权限（D11 §权限，前端只读门，不代替服务端鉴权） ==========

function roles() {
  return currentRoles() || []
}

function has(role) {
  return roles().includes(role)
}

export function currentUserId() {
  return userStore.userInfo?.id ?? null
}

/** 普通成员禁入盘点；仅 STOCK_KEEPER / SYSTEM_ADMIN 可访问列表与详情 */
export function canAccessStocktake() {
  return has(ROLE.STOCK_KEEPER) || has(ROLE.SYSTEM_ADMIN)
}

/** 建单：STOCK_KEEPER（建单人即盘点人） */
export function canCreateStocktake() {
  return has(ROLE.STOCK_KEEPER)
}

/** 是否为该单盘点人（counterId 为正 long） */
export function isStocktakeCounter(order) {
  return Boolean(order) && Number(order.counterId) === Number(currentUserId())
}

/** 本人录入并提交：仅 DRAFT 且本人 */
export function canSubmitStocktake(order) {
  if (!order || order.status !== STOCKTAKE_STATUS.DRAFT) return false
  return isStocktakeCounter(order)
}

/**
 * 独立复核（通过/驳回）：仅 PENDING_REVIEW，且复核人不能是盘点人本人。
 * 另一名 STOCK_KEEPER 或 SYSTEM_ADMIN；管理员身份不解除自审限制。
 */
export function canReviewStocktake(order) {
  if (!order || order.status !== STOCKTAKE_STATUS.PENDING_REVIEW) return false
  if (isStocktakeCounter(order)) return false // 自审禁用
  return has(ROLE.STOCK_KEEPER) || has(ROLE.SYSTEM_ADMIN)
}

export function canApproveStocktake(order) {
  return canReviewStocktake(order)
}

export function canRejectStocktake(order) {
  return canReviewStocktake(order)
}

/** 驳回后重建：REJECTED 终态下，盘点人可按最新账面新建同范围盘点 */
export function canRebuildStocktake(order) {
  if (!order || order.status !== STOCKTAKE_STATUS.REJECTED) return false
  return isStocktakeCounter(order) && canCreateStocktake()
}

export function stocktakeActions(order) {
  return {
    submit: canSubmitStocktake(order),
    approve: canApproveStocktake(order),
    reject: canRejectStocktake(order),
    rebuild: canRebuildStocktake(order)
  }
}

// ========== Mock 基础数据（仅并行开发，真实模式忽略） ==========

const MOCK_USERS = {
  7: '陈仓管（甲）',
  8: '刘库管（乙）',
  9: '系统管理员（丙）',
  10: '普通成员（丁）'
}

// 三批 A/B/C 各 10（W50 验收脚本夹具），不含成本/采购来源
const MOCK_BATCHES = [
  { batchId: 11, componentName: '电阻 10kΩ 0805', unit: '个', bookQuantity: 10.000, reservedQuantity: 3.000 },
  { batchId: 12, componentName: '电容 100nF 0603', unit: '个', bookQuantity: 10.000, reservedQuantity: 0.000 },
  { batchId: 13, componentName: 'STM32F103C8T6', unit: '片', bookQuantity: 10.000, reservedQuantity: 0.000 }
]

function mockUserName(id) {
  return MOCK_USERS[id] || `用户${id}`
}

function lineFromBatch(batchId) {
  const b = MOCK_BATCHES.find((x) => x.batchId === Number(batchId))
  if (!b) return null
  return {
    batchId: Number(batchId),
    componentName: b.componentName,
    unit: b.unit,
    bookQuantity: b.bookQuantity,
    actualQuantity: null,
    deltaQuantity: null,
    reason: null
  }
}

// 服务端视角的单据台账（mock）
const MOCK_ORDERS = [
  {
    id: 41,
    status: STOCKTAKE_STATUS.PENDING_REVIEW,
    version: 1,
    counterId: 7,
    reviewerId: null,
    reviewNote: null,
    lines: [
      { batchId: 11, componentName: '电阻 10kΩ 0805', unit: '个', bookQuantity: 10.000, actualQuantity: 8.000, deltaQuantity: -2.000, reason: '清点短少两件' },
      { batchId: 12, componentName: '电容 100nF 0603', unit: '个', bookQuantity: 10.000, actualQuantity: 13.000, deltaQuantity: 3.000, reason: '盘盈三件，混放找回' },
      { batchId: 13, componentName: 'STM32F103C8T6', unit: '片', bookQuantity: 10.000, actualQuantity: 10.000, deltaQuantity: 0.000, reason: null }
    ]
  },
  {
    id: 40,
    status: STOCKTAKE_STATUS.POSTED,
    version: 2,
    counterId: 7,
    reviewerId: 9,
    reviewNote: '复点一致',
    lines: [
      { batchId: 13, componentName: 'STM32F103C8T6', unit: '片', bookQuantity: 10.000, actualQuantity: 10.000, deltaQuantity: 0.000, reason: null }
    ]
  },
  {
    id: 39,
    status: STOCKTAKE_STATUS.REJECTED,
    version: 2,
    counterId: 7,
    reviewerId: 8,
    reviewNote: '批次混放，重新盘点',
    lines: [
      { batchId: 11, componentName: '电阻 10kΩ 0805', unit: '个', bookQuantity: 10.000, actualQuantity: 9.000, deltaQuantity: -1.000, reason: '短少一件' }
    ]
  }
]

function headerOf(order) {
  // 列表元素为不含 lines 的单头
  const { lines, ...header } = order
  return header
}

// ========== 错误构造（mock 用） ==========

function errorWithTrace(code, msg, reason, data = null) {
  return mockReject(code, msg, reason, data ?? { traceId: mockTraceId('w50') })
}

// ========== 真实请求封装 ==========

/** 带 Idempotency-Key（所有 POST 必带，D11） */
function withIdem(extraHeaders = {}) {
  const key = createIdempotencyKey('stocktake')
  return { ...idempotencyHeaders(key), ...extraHeaders }
}

/** If-Match 头：双引号内为单据 version（D11："0"、"1"…） */
function ifMatch(version) {
  return { 'If-Match': `"${Number(version)}"` }
}

// ========== API ==========

/**
 * 列表：GET /api/inventory-stocktakes
 * @param {{page?:number,pageSize?:number,status?:string}} params
 * @returns {Promise<{total:number, items:Array}>} items 为不含 lines 的单头，按 id 降序
 */
export async function listStocktakes(params = {}) {
  const query = { page: params.page || 1, pageSize: params.pageSize || 20 }
  if (params.status) query.status = params.status

  if (!getMockEnabled()) {
    return request.get('/api/inventory-stocktakes', { params: query })
  }

  await mockDelay()
  if (!canAccessStocktake()) {
    return errorWithTrace(403, '普通成员无权访问盘点', STOCKTAKE_REASON.STOCKTAKE_OPERATION_DENIED)
  }
  if (isMockScenario('loading')) await mockDelay(4000)
  if (isMockScenario('error')) {
    return errorWithTrace(500, '盘点列表加载失败', 'INTERNAL_ERROR')
  }
  if (isMockScenario('empty')) {
    return { total: 0, items: [] }
  }
  let items = [...MOCK_ORDERS].sort((a, b) => b.id - a.id).map(headerOf)
  if (query.status) items = items.filter((o) => o.status === query.status)
  const start = (query.page - 1) * query.pageSize
  return { total: items.length, items: items.slice(start, start + query.pageSize) }
}

/**
 * 详情：GET /api/inventory-stocktakes/{id}
 * @returns {Promise<object>} 完整单据含 lines
 */
export async function getStocktake(id) {
  if (!getMockEnabled()) {
    return request.get(`/api/inventory-stocktakes/${id}`)
  }

  await mockDelay()
  if (!canAccessStocktake()) {
    return errorWithTrace(403, '普通成员无权访问盘点', STOCKTAKE_REASON.STOCKTAKE_OPERATION_DENIED)
  }
  if (isMockScenario('error')) {
    return errorWithTrace(500, '盘点详情加载失败', 'INTERNAL_ERROR')
  }
  const order = MOCK_ORDERS.find((o) => o.id === Number(id))
  if (!order) {
    return errorWithTrace(404, '盘点单不存在或不可见', STOCKTAKE_REASON.STOCKTAKE_NOT_FOUND)
  }
  return JSON.parse(JSON.stringify(order))
}

/**
 * 建单：POST /api/inventory-stocktakes
 * @param {{batchIds:Array<number>}} payload 仅传 batchId 数组（D11：{"lines":[{"batchId"}]}）
 * @param {string} [idemKey] 可选外部幂等键；不传由本函数生成
 * @returns {Promise<object>} DRAFT 单据，version 0
 */
export async function createStocktake({ batchIds = [] } = {}, idemKey) {
  const body = { lines: batchIds.map((batchId) => ({ batchId: Number(batchId) })) }

  if (!getMockEnabled()) {
    const headers = idemKey ? { ...idempotencyHeaders(idemKey) } : withIdem()
    return request.post('/api/inventory-stocktakes', body, { headers })
  }

  await mockDelay()
  if (!canCreateStocktake()) {
    return errorWithTrace(403, '仅库存管理员可建单', STOCKTAKE_REASON.STOCKTAKE_OPERATION_DENIED)
  }
  if (!batchIds.length) {
    return errorWithTrace(400, '盘点至少一行', STOCKTAKE_REASON.INVALID_PARAMETER)
  }
  if (new Set(batchIds.map(Number)).size !== batchIds.length) {
    return errorWithTrace(400, '批次重复', STOCKTAKE_REASON.INVALID_PARAMETER)
  }
  const missing = batchIds.map(Number).find((bid) => !MOCK_BATCHES.some((b) => b.batchId === bid))
  if (missing) {
    return errorWithTrace(404, `批次 ${missing} 不存在或不可见`, STOCKTAKE_REASON.INVENTORY_BATCH_NOT_FOUND)
  }
  const id = Math.max(0, ...MOCK_ORDERS.map((o) => o.id)) + 1
  const order = {
    id,
    status: STOCKTAKE_STATUS.DRAFT,
    version: 0,
    counterId: Number(currentUserId()) || 7,
    reviewerId: null,
    reviewNote: null,
    lines: batchIds.map((bid) => lineFromBatch(bid))
  }
  MOCK_ORDERS.unshift(order)
  return JSON.parse(JSON.stringify(order))
}

/**
 * 提交实盘：POST /api/inventory-stocktakes/{id}/submit
 * @param {number} id 单据 id
 * @param {Array<{batchId:number, actualQuantity:number, reason?:string}>} lines 全量实盘；
 *   批次集合必须与建单相同；actualQuantity 非负；非零差必填 reason。
 *   前端不传 deltaQuantity（服务端计算）。
 * @param {number} version 当前单据 version（用于 If-Match）
 * @param {string} [idemKey] 超时重试必须复用同一键同一请求
 * @returns {Promise<object>} PENDING_REVIEW 单据，version+1
 */
export async function submitStocktake(id, lines, version, idemKey) {
  const body = {
    lines: lines.map((l) => {
      const row = { batchId: Number(l.batchId), actualQuantity: l.actualQuantity }
      if (l.reason && String(l.reason).trim()) row.reason = String(l.reason).trim()
      return row
    })
  }

  if (!getMockEnabled()) {
    const headers = idemKey
      ? { ...idempotencyHeaders(idemKey), ...ifMatch(version) }
      : { ...idempotencyHeaders(createIdempotencyKey('stocktake')), ...ifMatch(version) }
    return request.post(`/api/inventory-stocktakes/${id}/submit`, body, { headers })
  }

  await mockDelay()
  const order = MOCK_ORDERS.find((o) => o.id === Number(id))
  if (!order) return errorWithTrace(404, '盘点单不存在或不可见', STOCKTAKE_REASON.STOCKTAKE_NOT_FOUND)
  if (!isStocktakeCounter(order)) {
    return errorWithTrace(403, '仅盘点人本人可提交', STOCKTAKE_REASON.STOCKTAKE_OPERATION_DENIED)
  }
  if (order.status !== STOCKTAKE_STATUS.DRAFT) {
    return errorWithTrace(409, '当前状态下不能提交', STOCKTAKE_REASON.STOCKTAKE_STATE_CONFLICT)
  }
  if (String(order.version) !== String(version)) {
    return errorWithTrace(409, '单据已变化，请刷新后重试', STOCKTAKE_REASON.VERSION_CONFLICT)
  }
  // 批次集合必须与建单相同
  const created = order.lines.map((l) => Number(l.batchId)).sort().join(',')
  const submitted = body.lines.map((l) => Number(l.batchId)).sort().join(',')
  if (created !== submitted) {
    return errorWithTrace(400, '批次集合必须与建单相同', STOCKTAKE_REASON.INVALID_PARAMETER)
  }
  for (const l of body.lines) {
    if (l.actualQuantity === null || l.actualQuantity === undefined || Number(l.actualQuantity) < 0) {
      return errorWithTrace(400, '实盘数量缺失或为负', STOCKTAKE_REASON.INVALID_PARAMETER)
    }
  }
  // 非零差必填 reason（前端预检，服务端为最终判定）
  for (const l of body.lines) {
    const snap = order.lines.find((x) => Number(x.batchId) === Number(l.batchId))
    const delta = Number(l.actualQuantity) - Number(snap.bookQuantity)
    if (delta !== 0 && !(l.reason && String(l.reason).trim())) {
      return errorWithTrace(400, '非零差异必须填写原因', STOCKTAKE_REASON.INVALID_PARAMETER)
    }
  }
  if (isMockScenario('insufficient-stock')) {
    return errorWithTrace(409, '实盘低于批次预占，库存不足', STOCKTAKE_REASON.INVENTORY_INSUFFICIENT_STOCK)
  }
  if (isMockScenario('conflict')) {
    return errorWithTrace(409, '账面已变化，请驳回重盘', STOCKTAKE_REASON.STOCKTAKE_BOOK_CHANGED)
  }
  // 应用提交：写回实盘与服务端计算的 delta
  order.lines = order.lines.map((snap) => {
    const input = body.lines.find((l) => Number(l.batchId) === Number(snap.batchId))
    const delta = Number(input.actualQuantity) - Number(snap.bookQuantity)
    return {
      ...snap,
      actualQuantity: Number(input.actualQuantity),
      deltaQuantity: Number(delta.toFixed(QUANTITY_SCALE)),
      reason: input.reason || null
    }
  })
  order.status = STOCKTAKE_STATUS.PENDING_REVIEW
  order.version = Number(order.version) + 1
  return JSON.parse(JSON.stringify(order))
}

/**
 * 独立复核通过：POST /api/inventory-stocktakes/{id}/approve
 * @param {number} id
 * @param {string} reviewNote 复核意见（可空，但整单文本）
 * @param {number} version 当前 PENDING_REVIEW version
 * @param {string} [idemKey]
 * @returns {Promise<object>} POSTED 单据，version+1；非零差由服务端写流水，前端不参与入账
 */
export async function approveStocktake(id, reviewNote, version, idemKey) {
  const body = {}
  if (reviewNote && String(reviewNote).trim()) body.reviewNote = String(reviewNote).trim()

  if (!getMockEnabled()) {
    const headers = idemKey
      ? { ...idempotencyHeaders(idemKey), ...ifMatch(version) }
      : { ...idempotencyHeaders(createIdempotencyKey('stocktake')), ...ifMatch(version) }
    return request.post(`/api/inventory-stocktakes/${id}/approve`, body, { headers })
  }

  await mockDelay()
  const order = MOCK_ORDERS.find((o) => o.id === Number(id))
  if (!order) return errorWithTrace(404, '盘点单不存在或不可见', STOCKTAKE_REASON.STOCKTAKE_NOT_FOUND)
  if (isStocktakeCounter(order)) {
    return errorWithTrace(403, '禁止自审代签', STOCKTAKE_REASON.STOCKTAKE_SELF_REVIEW)
  }
  if (!canReviewStocktake(order)) {
    return errorWithTrace(403, '无复核权限', STOCKTAKE_REASON.STOCKTAKE_OPERATION_DENIED)
  }
  if (String(order.version) !== String(version)) {
    return errorWithTrace(409, '已有他人复核或单据变化', STOCKTAKE_REASON.VERSION_CONFLICT)
  }
  if (isMockScenario('conflict')) {
    return errorWithTrace(409, '账面已变化，请驳回重盘', STOCKTAKE_REASON.STOCKTAKE_BOOK_CHANGED)
  }
  if (isMockScenario('transaction-failed')) {
    return errorWithTrace(500, '入账事务异常，已回滚', STOCKTAKE_REASON.STOCKTAKE_TRANSACTION_FAILED)
  }
  order.status = STOCKTAKE_STATUS.POSTED
  order.version = Number(order.version) + 1
  order.reviewerId = Number(currentUserId()) || 9
  order.reviewNote = body.reviewNote || null
  return JSON.parse(JSON.stringify(order))
}

/**
 * 独立复核驳回：POST /api/inventory-stocktakes/{id}/reject
 * @param {number} id
 * @param {string} reviewNote 驳回必填，去空白非空
 * @param {number} version 当前 PENDING_REVIEW version
 * @param {string} [idemKey]
 * @returns {Promise<object>} REJECTED 单据，version+1；不做任何账变
 */
export async function rejectStocktake(id, reviewNote, version, idemKey) {
  const note = String(reviewNote || '').trim()
  if (!note) {
    // 前端先于请求拦截，避免一次必然 400 的往返
    return errorWithTrace(400, '驳回意见必填', STOCKTAKE_REASON.INVALID_PARAMETER)
  }
  const body = { reviewNote: note }

  if (!getMockEnabled()) {
    const headers = idemKey
      ? { ...idempotencyHeaders(idemKey), ...ifMatch(version) }
      : { ...idempotencyHeaders(createIdempotencyKey('stocktake')), ...ifMatch(version) }
    return request.post(`/api/inventory-stocktakes/${id}/reject`, body, { headers })
  }

  await mockDelay()
  const order = MOCK_ORDERS.find((o) => o.id === Number(id))
  if (!order) return errorWithTrace(404, '盘点单不存在或不可见', STOCKTAKE_REASON.STOCKTAKE_NOT_FOUND)
  if (isStocktakeCounter(order)) {
    return errorWithTrace(403, '禁止自审代签', STOCKTAKE_REASON.STOCKTAKE_SELF_REVIEW)
  }
  if (!canReviewStocktake(order)) {
    return errorWithTrace(403, '无复核权限', STOCKTAKE_REASON.STOCKTAKE_OPERATION_DENIED)
  }
  if (String(order.version) !== String(version)) {
    return errorWithTrace(409, '已有他人复核或单据变化', STOCKTAKE_REASON.VERSION_CONFLICT)
  }
  order.status = STOCKTAKE_STATUS.REJECTED
  order.version = Number(order.version) + 1
  order.reviewerId = Number(currentUserId()) || 8
  order.reviewNote = note
  return JSON.parse(JSON.stringify(order))
}
