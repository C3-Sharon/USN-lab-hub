import request from '@/utils/request'
import { getMockEnabled } from '@/utils/mock'
import { currentRoles } from '@/store/user'
import { ROLE } from '@/utils/permission'
import { idempotencyHeaders, createIdempotencyKey } from '@/utils/idempotency'
import { currentMockScenario, isMockScenario, mockDelay, mockReject, mockTraceId } from '@/utils/mockScenario'

/**
 * BOM 快照、打板单、序列化规则与裸板批次 API（W51 / M04-W04）
 *
 * 契约来源：docs/contracts/BOM_FABRICATION_API.md（FROZEN，D1–D5，#81 合入 dev 生效）
 * 周任务：docs/weekly/2026-W51.md
 *
 * 全部端点为版本作用域：
 *   V = /api/projects/{projectId}/hardware-products/{productId}/versions/{hardwareVersionId}
 *   GET  V/boms                            BOM 列表（按 id 升序）
 *   GET  V/boms/{id}                       BOM 详情
 *   POST V/boms                            建 BOM 草稿（201）
 *   POST V/boms/{id}/publish               发布 BOM（If-Match）
 *   GET  V/fabrication-orders              打板单列表
 *   GET  V/fabrication-orders/{id}         打板单详情
 *   POST V/fabrication-orders              建打板草稿（201）
 *   POST V/fabrication-orders/{id}/confirm 确认打板（If-Match）
 *   POST V/fabrication-orders/{id}/cancel  取消打板（If-Match）
 *   GET  V/fabrication-orders/{id}/batches 裸板批次列表
 *   POST V/fabrication-orders/{id}/batches 分批登记（If-Match + body ruleVersion）
 *   GET  V/serial-rule                     序列化规则（data=null 表示未配置）
 *   PUT  V/serial-rule                     保存规则（首次 If-None-Match:*，其后 If-Match 规则版本）
 *
 * 关键约束：
 *   - 所有写必带 Idempotency-Key（UUID）；已有目标必带 If-Match:"version"（十进制双引号）。
 *   - 前端预览序列号不得作为最终发号结果；最终串与入账以服务端返回为准。
 *   - 前端不决定 BOM 差值/库存/成本；裸板 batchNo 不是库存 batchId 或资产编号。
 *   - mock 仅并行开发，字段/枚举/reason/权限/状态机与真实接口一致，默认关闭。
 */

// ========== 枚举（契约 §2） ==========

export const BOM_STATUS = Object.freeze({
  DRAFT: 'DRAFT',
  PUBLISHED: 'PUBLISHED'
})

export const BOM_STATUS_META = Object.freeze({
  [BOM_STATUS.DRAFT]: { label: '草稿', tagType: 'info', desc: '可编辑整份快照；发布后只读，修正另建版本' },
  [BOM_STATUS.PUBLISHED]: { label: '已发布', tagType: 'success', desc: '只读；仅同版本已发布 BOM 可被打板单引用' }
})

export const FAB_ORDER_STATUS = Object.freeze({
  DRAFT: 'DRAFT',
  ORDERED: 'ORDERED',
  COMPLETED: 'COMPLETED',
  CANCELLED: 'CANCELLED'
})

export const FAB_ORDER_STATUS_META = Object.freeze({
  [FAB_ORDER_STATUS.DRAFT]: { label: '草稿', tagType: 'info', desc: '可确认或取消；不可登记批次' },
  [FAB_ORDER_STATUS.ORDERED]: { label: '已确认', tagType: 'warning', desc: '可分批登记裸板，累计满额自动完结' },
  [FAB_ORDER_STATUS.COMPLETED]: { label: '已完成', tagType: 'success', desc: '终态；累计已达数量，只读' },
  [FAB_ORDER_STATUS.CANCELLED]: { label: '已取消', tagType: 'danger', desc: '终态；需新编号重建' }
})

export const SERIAL_RULE_MODE = Object.freeze({
  RANGE: 'RANGE',
  LIST: 'LIST'
})

export const SERIAL_RULE_MODE_META = Object.freeze({
  [SERIAL_RULE_MODE.RANGE]: { label: '连续区间', desc: '只传起始号 start，连续取 quantity 个整数' },
  [SERIAL_RULE_MODE.LIST]: { label: '指定列表', desc: '传 numbers 数组，长度等于 quantity，按输入顺序且不重复' }
})

export const BATCH_STATUS = Object.freeze({
  RECORDED: 'RECORDED'
})

export const BATCH_STATUS_META = Object.freeze({
  [BATCH_STATUS.RECORDED]: { label: '已登记', tagType: 'success', desc: '终态只读；序列号全库唯一，永不回收' }
})

/** 契约 §5 错误 reason 全集（前端精确匹配，不发明） */
export const FAB_REASON = Object.freeze({
  INVALID_PARAMETER: 'INVALID_PARAMETER',
  UNAUTHORIZED: 'UNAUTHORIZED',
  FORBIDDEN: 'FORBIDDEN',
  NOT_FOUND: 'NOT_FOUND',
  STALE_VERSION: 'STALE_VERSION',
  KEY_REUSED: 'KEY_REUSED',
  DUPLICATE: 'DUPLICATE',
  SERIAL_CONFLICT: 'SERIAL_CONFLICT',
  IMMUTABLE: 'IMMUTABLE',
  VERSION_UNAVAILABLE: 'VERSION_UNAVAILABLE',
  QUANTITY_EXCEEDED: 'QUANTITY_EXCEEDED',
  UPLOAD_TOO_LARGE: 'UPLOAD_TOO_LARGE',
  UNSUPPORTED_MEDIA_TYPE: 'UNSUPPORTED_MEDIA_TYPE',
  STORAGE_UNAVAILABLE: 'STORAGE_UNAVAILABLE'
})

// ========== 元数据工具 ==========

export function bomStatusMeta(status) {
  return BOM_STATUS_META[status] || { label: status || '--', tagType: 'info', desc: '' }
}

export function fabOrderStatusMeta(status) {
  return FAB_ORDER_STATUS_META[status] || { label: status || '--', tagType: 'info', desc: '' }
}

export function serialRuleModeMeta(mode) {
  return SERIAL_RULE_MODE_META[mode] || { label: mode || '--', desc: '' }
}

export function batchStatusMeta(status) {
  return BATCH_STATUS_META[status] || { label: status || '--', tagType: 'info', desc: '' }
}

export function isBomImmutable(status) {
  return status === BOM_STATUS.PUBLISHED
}

export function isOrderTerminal(status) {
  return status === FAB_ORDER_STATUS.COMPLETED || status === FAB_ORDER_STATUS.CANCELLED
}

/** 剩余可登记数量（片） */
export function remainingQuantity(order) {
  if (!order) return 0
  const total = Number(order.quantity) || 0
  const produced = Number(order.producedQuantity) || 0
  return Math.max(0, total - produced)
}

// ========== 权限（前端仅收敛 UI，鉴权以后端为准） ==========

function globalRoles() {
  return currentRoles() || []
}

/** 读含下载：SYSTEM_ADMIN、全局 TEACHER、项目 OWNER/MAINTAINER/MEMBER/OBSERVER */
export function canReadFabrication(projectRole, roles = globalRoles()) {
  if (roles.includes(ROLE.SYSTEM_ADMIN) || roles.includes(ROLE.TEACHER)) return true
  return ['OWNER', 'MAINTAINER', 'MEMBER', 'OBSERVER'].includes(projectRole)
}

/** 建 BOM、建打板草稿：SYSTEM_ADMIN、项目 OWNER/MAINTAINER */
export function canDraftFabrication(projectRole, roles = globalRoles()) {
  if (roles.includes(ROLE.SYSTEM_ADMIN)) return true
  return ['OWNER', 'MAINTAINER'].includes(projectRole)
}

/** 发布、设规则、确认、取消、登记批次：SYSTEM_ADMIN、项目 OWNER */
export function canDecideFabrication(projectRole, roles = globalRoles()) {
  if (roles.includes(ROLE.SYSTEM_ADMIN)) return true
  return projectRole === 'OWNER'
}

/**
 * 项目只读状态（沿用 W49：HardwareService.READ_ONLY_PROJECT_STATUSES）。
 * 与后端 HardwareService 保持一致，不新增状态。
 */
export const PROJECT_READ_ONLY_STATUSES = Object.freeze(['PAUSED', 'COMPLETED', 'ARCHIVED'])

/**
 * 统一派生追溯页写权限（契约 §1：新写须 ACTIVE 产品、PUBLISHED 且已显式关联本项目的版本；
 * 归档/废弃/项目只读后只读）。
 *
 * @param {object} p
 * @param {string} p.projectRole  项目角色：OWNER/MAINTAINER/MEMBER/OBSERVER，空表示未参与
 * @param {string[]} [p.roles]    全局角色，默认当前登录角色
 * @param {string} p.productStatus 产品状态 ACTIVE/ARCHIVED
 * @param {string} p.versionStatus 版本状态 DRAFT/PUBLISHED/DEPRECATED
 * @param {string} p.projectStatus 项目状态 PREPARING/ACTIVE/PAUSED/COMPLETED/ARCHIVED
 * @param {boolean} p.versionLinked 该版本是否已显式关联本项目
 * @returns {{canRead:boolean, versionWritable:boolean, canDraft:boolean, canDecide:boolean}}
 */
export function deriveTraceAccess({
  projectRole = '',
  roles = globalRoles(),
  productStatus = '',
  versionStatus = '',
  projectStatus = '',
  versionLinked = false
} = {}) {
  const canRead = canReadFabrication(projectRole, roles)
  const projectWritable = !PROJECT_READ_ONLY_STATUSES.includes(projectStatus)
  const versionWritable =
    productStatus === 'ACTIVE' &&
    versionStatus === 'PUBLISHED' &&
    versionLinked === true &&
    projectWritable
  return {
    canRead,
    versionWritable,
    canDraft: canDraftFabrication(projectRole, roles) && versionWritable,
    canDecide: canDecideFabrication(projectRole, roles) && versionWritable
  }
}

/** BOM 行级操作可见性（统一入口，供模板与测试复用） */
export function bomActions(bom, access) {
  return {
    publish: Boolean(access?.canDecide) && bom?.status === BOM_STATUS.DRAFT
  }
}

/** 打板单行级操作可见性 */
export function fabricationOrderActions(order, access) {
  return {
    confirm: Boolean(access?.canDecide) && order?.status === FAB_ORDER_STATUS.DRAFT,
    cancel: Boolean(access?.canDecide) && order?.status === FAB_ORDER_STATUS.DRAFT,
    register: Boolean(access?.canDecide) && order?.status === FAB_ORDER_STATUS.ORDERED
  }
}

/** 空批次列表的登记入口可见性 */
export function canRegisterFromEmpty(order, access) {
  return Boolean(access?.canDecide) && order?.status === FAB_ORDER_STATUS.ORDERED
}

/** 规则编辑可见性：需可决策、版本可写且规则未锁定（规则不存在属未配置态） */
export function canEditSerialRule(rule, access) {
  return Boolean(access?.canDecide) && !rule?.locked
}

// ========== 时间与单位工具 ==========

/**
 * 后端返回 UTC 时间，前端按本地时区展示。
 * 入参可为 RFC3339（带偏移/UTC）字符串；非法返回 '--'。
 */
export function formatLocalTime(utcInput) {
  if (!utcInput) return '--'
  const d = new Date(utcInput)
  if (Number.isNaN(d.getTime())) return '--'
  const pad = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`
}

/** 显示时间的时区偏移文本，如 UTC+08:00，避免把 UTC 当本地。 */
export function localTimezoneOffsetLabel(date = new Date()) {
  const offsetMin = -date.getTimezoneOffset()
  const sign = offsetMin >= 0 ? '+' : '-'
  const abs = Math.abs(offsetMin)
  const hh = String(Math.floor(abs / 60)).padStart(2, '0')
  const mm = String(abs % 60).padStart(2, '0')
  return `UTC${sign}${hh}:${mm}`
}

/** 本地 datetime-local 值转 RFC3339（带本地偏移），用于 fabricatedAt 提交。 */
export function localInputToRfc3339(localValue) {
  if (!localValue) return null
  const d = new Date(localValue)
  if (Number.isNaN(d.getTime())) return null
  const offsetMin = -d.getTimezoneOffset()
  const sign = offsetMin >= 0 ? '+' : '-'
  const abs = Math.abs(offsetMin)
  const hh = String(Math.floor(abs / 60)).padStart(2, '0')
  const mm = String(abs % 60).padStart(2, '0')
  const pad = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}${sign}${hh}:${mm}`
}

// ========== 序列号预览（仅预览，非最终发号） ==========

const PREFIX_RE = /^[A-Z0-9-]{1,16}$/

export function validatePrefix(prefix) {
  const p = String(prefix ?? '').trim()
  if (!p) return '前缀不能为空'
  if (!PREFIX_RE.test(p)) return '前缀仅允许 1–16 位大写字母/数字/短横线'
  return ''
}

export function validateDigits(digits) {
  const n = Number(digits)
  if (!Number.isInteger(n) || n < 1 || n > 9) return '位数须为 1–9 的整数'
  return ''
}

/** 最大序号 = 10^digits − 1 */
export function maxSerialIndex(digits) {
  const d = Number(digits)
  if (!Number.isInteger(d) || d < 1) return 0
  return Math.pow(10, d) - 1
}

function padSerial(n, digits) {
  return String(n).padStart(Number(digits), '0')
}

/**
 * RANGE 预览：从 start 连续取 quantity 个序号。
 * @returns {{serials:string[], error:string}}
 */
export function previewRangeSerials({ prefix, digits, start, quantity }) {
  const pErr = validatePrefix(prefix)
  if (pErr) return { serials: [], error: pErr }
  const dErr = validateDigits(digits)
  if (dErr) return { serials: [], error: dErr }
  const st = Number(start)
  const qty = Number(quantity)
  if (!Number.isInteger(st) || st < 1) return { serials: [], error: '起始号须为正整数' }
  if (!Number.isInteger(qty) || qty < 1 || qty > 10000) return { serials: [], error: '数量须为 1–10000 的整数' }
  const max = maxSerialIndex(digits)
  if (st + qty - 1 > max) {
    return { serials: [], error: `越界：序号上限 ${max}，当前末号 ${st + qty - 1}` }
  }
  const serials = []
  for (let i = 0; i < qty; i++) serials.push(`${prefix}${padSerial(st + i, digits)}`)
  return { serials, error: '' }
}

/**
 * LIST 预览：按输入顺序取 numbers。
 * @returns {{serials:string[], error:string}}
 */
export function previewListSerials({ prefix, digits, numbers }) {
  const pErr = validatePrefix(prefix)
  if (pErr) return { serials: [], error: pErr }
  const dErr = validateDigits(digits)
  if (dErr) return { serials: [], error: dErr }
  if (!Array.isArray(numbers) || !numbers.length) return { serials: [], error: '号码列表不能为空' }
  const max = maxSerialIndex(digits)
  const seen = new Set()
  const serials = []
  for (const raw of numbers) {
    const n = Number(raw)
    if (!Number.isInteger(n) || n < 1) return { serials: [], error: `非法号码：${raw}` }
    if (n > max) return { serials: [], error: `越界：${n} 超过上限 ${max}` }
    if (seen.has(n)) return { serials: [], error: `号码重复：${n}` }
    seen.add(n)
    serials.push(`${prefix}${padSerial(n, digits)}`)
  }
  return { serials, error: '' }
}

// ========== 请求头与端点 ==========

function vBase(projectId, productId, hardwareVersionId) {
  return `/api/projects/${projectId}/hardware-products/${productId}/versions/${hardwareVersionId}`
}

function writeHeaders(idemKey, ifMatch) {
  const headers = idempotencyHeaders(idemKey || createIdempotencyKey('w51'))
  if (ifMatch != null && ifMatch !== '') headers['If-Match'] = `"${ifMatch}"`
  return headers
}

function ruleHeaders(idemKey, { ifMatch, ifNoneMatch } = {}) {
  const headers = idempotencyHeaders(idemKey || createIdempotencyKey('w51'))
  if (ifNoneMatch) headers['If-None-Match'] = ifNoneMatch
  else if (ifMatch != null && ifMatch !== '') headers['If-Match'] = `"${ifMatch}"`
  return headers
}

// ========== Mock 数据（严格对齐契约字段，仅并行开发） ==========

const MOCK = {
  components: [
    { componentId: 11, name: '电阻 10kΩ 0805', baseUnit: '个' },
    { componentId: 12, name: '电容 100nF 0603', baseUnit: '个' },
    { componentId: 13, name: 'STM32F103C8T6', baseUnit: '片' }
  ],
  boms: [
    {
      id: 41, projectId: 7, hardwareVersionId: 31, version: 1, bomVersion: 'B1', status: 'PUBLISHED',
      lines: [
        { componentId: 11, quantity: 2, unit: '个', designators: 'R1,R2', note: null },
        { componentId: 12, quantity: 1, unit: '个', designators: 'C1', note: '去耦' }
      ]
    },
    {
      id: 40, projectId: 7, hardwareVersionId: 31, version: 0, bomVersion: 'B0', status: 'DRAFT',
      lines: [{ componentId: 13, quantity: 1, unit: '片', designators: 'U1', note: null }]
    }
  ],
  orders: [
    {
      id: 71, projectId: 7, hardwareVersionId: 31, version: 2, orderNo: 'F1', bomId: 41,
      fabricatedAt: '2026-12-21T01:00:00Z', supplier: '甲厂', quantity: 2, producedQuantity: 2,
      attachmentIds: [61], status: 'COMPLETED'
    },
    {
      id: 70, projectId: 7, hardwareVersionId: 31, version: 1, orderNo: 'F0', bomId: 41,
      fabricatedAt: '2026-12-20T01:00:00Z', supplier: '乙厂', quantity: 4, producedQuantity: 1,
      attachmentIds: [], status: 'ORDERED'
    }
  ],
  batches: {
    71: [
      {
        id: 81, projectId: 7, hardwareVersionId: 31, version: 0, batchNo: 'P1', quantity: 2,
        start: 8, numbers: null, orderId: 71, ruleId: 51,
        serials: ['USN-0008', 'USN-0009'], status: 'RECORDED'
      }
    ],
    70: [
      {
        id: 80, projectId: 7, hardwareVersionId: 31, version: 0, batchNo: 'P0', quantity: 1,
        start: 1, numbers: null, orderId: 70, ruleId: 51, serials: ['USN-0001'], status: 'RECORDED'
      }
    ]
  },
  rule: { id: 51, projectId: 7, hardwareVersionId: 31, version: 1, prefix: 'USN-', digits: 4, mode: 'RANGE', locked: true },
  // 已占用完整串（模拟全库唯一）
  usedSerials: new Set(['USN-0008', 'USN-0009', 'USN-0001'])
}

function clone(v) {
  return v == null ? v : JSON.parse(JSON.stringify(v))
}

function traceErr(code, msg, reason) {
  return mockReject(code, msg, reason, { traceId: mockTraceId('w51') })
}

// 记录最近一次写入的幂等键与请求摘要（mock 防重放）
const MOCK_IDEM = new Map()

function idemGuard(path, idemKey, payload) {
  const key = `${path}::${idemKey}`
  const digest = JSON.stringify(payload ?? {})
  if (MOCK_IDEM.has(key)) {
    const prev = MOCK_IDEM.get(key)
    if (prev.digest !== digest) return { reused: true }
    return { replay: prev.response }
  }
  return {}
}

function idemStore(path, idemKey, payload, response) {
  MOCK_IDEM.set(`${path}::${idemKey}`, { digest: JSON.stringify(payload ?? {}), response })
}

// ========== BOM ==========

export function listBoms(projectId, productId, hardwareVersionId) {
  if (!getMockEnabled()) return request.get(`${vBase(projectId, productId, hardwareVersionId)}/boms`)
  return (async () => {
    await mockDelay()
    if (isMockScenario('error')) return traceErr(503, 'BOM 列表加载失败', 'STORAGE_UNAVAILABLE')
    if (isMockScenario('empty')) return []
    return clone(MOCK.boms).sort((a, b) => a.id - b.id)
  })()
}

export function getBom(projectId, productId, hardwareVersionId, bomId) {
  if (!getMockEnabled()) return request.get(`${vBase(projectId, productId, hardwareVersionId)}/boms/${bomId}`)
  return (async () => {
    await mockDelay()
    const bom = MOCK.boms.find((b) => b.id === Number(bomId))
    if (!bom) return traceErr(404, 'BOM 不存在', 'NOT_FOUND')
    return clone(bom)
  })()
}

export function createBom(projectId, productId, hardwareVersionId, payload, idemKey) {
  const key = idemKey || createIdempotencyKey('w51')
  if (!getMockEnabled()) {
    return request.post(`${vBase(projectId, productId, hardwareVersionId)}/boms`, payload, { headers: writeHeaders(key) })
  }
  return (async () => {
    await mockDelay()
    const path = `boms`
    const guard = idemGuard(path, key, payload)
    if (guard.reused) return traceErr(409, '幂等键已用于不同请求', 'KEY_REUSED')
    if (guard.replay) return clone(guard.replay)
    const lines = payload?.lines
    if (!Array.isArray(lines) || lines.length < 1 || lines.length > 500) {
      return traceErr(400, 'BOM 行数须为 1–500', 'INVALID_PARAMETER')
    }
    const seenComp = new Set()
    const seenDesig = new Set()
    for (const line of lines) {
      if (seenComp.has(Number(line.componentId))) return traceErr(400, '同一元器件只能一行', 'INVALID_PARAMETER')
      seenComp.add(Number(line.componentId))
      if (!(Number(line.quantity) > 0)) return traceErr(400, '每板用量须大于 0', 'INVALID_PARAMETER')
      if (!line.unit) return traceErr(400, '单位必填，且与目录 baseUnit 一致', 'INVALID_PARAMETER')
      if (line.designators) {
        for (const raw of String(line.designators).split(',')) {
          const d = raw.trim().toLowerCase()
          if (!d) continue
          if (seenDesig.has(d)) return traceErr(400, `位号重复：${raw.trim()}`, 'INVALID_PARAMETER')
          seenDesig.add(d)
        }
      }
    }
    if (MOCK.boms.some((b) => b.bomVersion.toLowerCase() === String(payload.bomVersion).toLowerCase())) {
      return traceErr(409, 'BOM 版本号重复', 'DUPLICATE')
    }
    const id = Math.max(40, ...MOCK.boms.map((b) => b.id)) + 1
    const bom = {
      id, projectId: Number(projectId), hardwareVersionId: Number(hardwareVersionId), version: 0,
      bomVersion: String(payload.bomVersion), status: 'DRAFT',
      lines: lines.map((l) => ({
        componentId: Number(l.componentId), quantity: Number(l.quantity), unit: String(l.unit),
        designators: l.designators || null, note: l.note || null
      }))
    }
    MOCK.boms.push(bom)
    const resp = clone(bom)
    idemStore(path, key, payload, resp)
    return resp
  })()
}

export function publishBom(projectId, productId, hardwareVersionId, bomId, idemKey, ifMatch) {
  const key = idemKey || createIdempotencyKey('w51')
  if (!getMockEnabled()) {
    return request.post(`${vBase(projectId, productId, hardwareVersionId)}/boms/${bomId}/publish`, {}, { headers: writeHeaders(key, ifMatch) })
  }
  return (async () => {
    await mockDelay()
    const bom = MOCK.boms.find((b) => b.id === Number(bomId))
    if (!bom) return traceErr(404, 'BOM 不存在', 'NOT_FOUND')
    if (ifMatch != null && String(bom.version) !== String(ifMatch)) return traceErr(409, '版本过期', 'STALE_VERSION')
    if (bom.status !== 'DRAFT') return traceErr(409, '已发布 BOM 不可再发布', 'IMMUTABLE')
    bom.status = 'PUBLISHED'
    bom.version += 1
    return clone(bom)
  })()
}

// ========== 打板单 ==========

export function listFabricationOrders(projectId, productId, hardwareVersionId) {
  if (!getMockEnabled()) return request.get(`${vBase(projectId, productId, hardwareVersionId)}/fabrication-orders`)
  return (async () => {
    await mockDelay()
    if (isMockScenario('error')) return traceErr(503, '打板单加载失败', 'STORAGE_UNAVAILABLE')
    if (isMockScenario('empty')) return []
    return clone(MOCK.orders).sort((a, b) => a.id - b.id)
  })()
}

export function getFabricationOrder(projectId, productId, hardwareVersionId, orderId) {
  if (!getMockEnabled()) return request.get(`${vBase(projectId, productId, hardwareVersionId)}/fabrication-orders/${orderId}`)
  return (async () => {
    await mockDelay()
    const order = MOCK.orders.find((o) => o.id === Number(orderId))
    if (!order) return traceErr(404, '打板单不存在', 'NOT_FOUND')
    return clone(order)
  })()
}

export function createFabricationOrder(projectId, productId, hardwareVersionId, payload, idemKey) {
  const key = idemKey || createIdempotencyKey('w51')
  if (!getMockEnabled()) {
    return request.post(`${vBase(projectId, productId, hardwareVersionId)}/fabrication-orders`, payload, { headers: writeHeaders(key) })
  }
  return (async () => {
    await mockDelay()
    const path = 'orders'
    const guard = idemGuard(path, key, payload)
    if (guard.reused) return traceErr(409, '幂等键已用于不同请求', 'KEY_REUSED')
    if (guard.replay) return clone(guard.replay)
    const bom = MOCK.boms.find((b) => b.id === Number(payload.bomId))
    if (!bom) return traceErr(404, 'BOM 不存在', 'NOT_FOUND')
    if (bom.status !== 'PUBLISHED') return traceErr(409, '只能引用已发布 BOM', 'VERSION_UNAVAILABLE')
    const qty = Number(payload.quantity)
    if (!Number.isInteger(qty) || qty < 1 || qty > 10000) return traceErr(400, '数量须为 1–10000', 'INVALID_PARAMETER')
    if (payload.fabricatedAt && new Date(payload.fabricatedAt).getTime() > Date.now()) {
      return traceErr(400, '打板时间不得晚于当前时间', 'INVALID_PARAMETER')
    }
    if (MOCK.orders.some((o) => o.orderNo.toLowerCase() === String(payload.orderNo).toLowerCase())) {
      return traceErr(409, '打板单号重复', 'DUPLICATE')
    }
    const id = Math.max(70, ...MOCK.orders.map((o) => o.id)) + 1
    const order = {
      id, projectId: Number(projectId), hardwareVersionId: Number(hardwareVersionId), version: 0,
      orderNo: String(payload.orderNo), bomId: Number(payload.bomId),
      fabricatedAt: payload.fabricatedAt, supplier: String(payload.supplier || ''),
      quantity: qty, producedQuantity: 0,
      attachmentIds: Array.isArray(payload.attachmentIds) ? [...new Set(payload.attachmentIds.map(Number))] : [],
      status: 'DRAFT'
    }
    MOCK.orders.push(order)
    MOCK.batches[id] = []
    const resp = clone(order)
    idemStore(path, key, payload, resp)
    return resp
  })()
}

export function confirmFabricationOrder(projectId, productId, hardwareVersionId, orderId, idemKey, ifMatch) {
  const key = idemKey || createIdempotencyKey('w51')
  if (!getMockEnabled()) {
    return request.post(`${vBase(projectId, productId, hardwareVersionId)}/fabrication-orders/${orderId}/confirm`, {}, { headers: writeHeaders(key, ifMatch) })
  }
  return (async () => {
    await mockDelay()
    const order = MOCK.orders.find((o) => o.id === Number(orderId))
    if (!order) return traceErr(404, '打板单不存在', 'NOT_FOUND')
    if (ifMatch != null && String(order.version) !== String(ifMatch)) return traceErr(409, '版本过期', 'STALE_VERSION')
    if (order.status !== 'DRAFT') return traceErr(409, '仅草稿可确认', 'IMMUTABLE')
    order.status = 'ORDERED'
    order.version += 1
    return clone(order)
  })()
}

export function cancelFabricationOrder(projectId, productId, hardwareVersionId, orderId, idemKey, ifMatch) {
  const key = idemKey || createIdempotencyKey('w51')
  if (!getMockEnabled()) {
    return request.post(`${vBase(projectId, productId, hardwareVersionId)}/fabrication-orders/${orderId}/cancel`, {}, { headers: writeHeaders(key, ifMatch) })
  }
  return (async () => {
    await mockDelay()
    const order = MOCK.orders.find((o) => o.id === Number(orderId))
    if (!order) return traceErr(404, '打板单不存在', 'NOT_FOUND')
    if (ifMatch != null && String(order.version) !== String(ifMatch)) return traceErr(409, '版本过期', 'STALE_VERSION')
    if (order.status !== 'DRAFT') return traceErr(409, '仅草稿可取消', 'IMMUTABLE')
    order.status = 'CANCELLED'
    order.version += 1
    return clone(order)
  })()
}

// ========== 裸板批次 ==========

export function listBatches(projectId, productId, hardwareVersionId, orderId) {
  if (!getMockEnabled()) return request.get(`${vBase(projectId, productId, hardwareVersionId)}/fabrication-orders/${orderId}/batches`)
  return (async () => {
    await mockDelay()
    if (isMockScenario('error')) return traceErr(503, '批次加载失败', 'STORAGE_UNAVAILABLE')
    if (isMockScenario('empty')) return []
    return clone(MOCK.batches[Number(orderId)] || []).sort((a, b) => a.id - b.id)
  })()
}

/**
 * 分批登记。
 * @param {object} payload { batchNo, quantity, start? , numbers?, ruleVersion }
 * @param {number|string} ifMatch 订单当前 version（带引号由本函数处理）
 */
export function registerBatch(projectId, productId, hardwareVersionId, orderId, payload, idemKey, ifMatch) {
  const key = idemKey || createIdempotencyKey('w51')
  if (!getMockEnabled()) {
    return request.post(
      `${vBase(projectId, productId, hardwareVersionId)}/fabrication-orders/${orderId}/batches`,
      payload,
      { headers: writeHeaders(key, ifMatch) }
    )
  }
  return (async () => {
    await mockDelay()
    const order = MOCK.orders.find((o) => o.id === Number(orderId))
    if (!order) return traceErr(404, '打板单不存在', 'NOT_FOUND')
    if (ifMatch != null && String(order.version) !== String(ifMatch)) return traceErr(409, '订单版本过期，请刷新', 'STALE_VERSION')
    if (order.status !== 'ORDERED') return traceErr(409, '仅已确认订单可登记批次', 'IMMUTABLE')
    const rule = MOCK.rule
    if (!rule) return traceErr(409, '序列化规则缺失', 'VERSION_UNAVAILABLE')
    if (payload.ruleVersion != null && String(payload.ruleVersion) !== String(rule.version)) {
      return traceErr(409, '规则已变化，请刷新预览', 'STALE_VERSION')
    }
    const qty = Number(payload.quantity)
    if (!Number.isInteger(qty) || qty < 1 || qty > 10000) return traceErr(400, '数量须为 1–10000', 'INVALID_PARAMETER')
    if (qty > remainingQuantity(order)) return traceErr(409, '超过订单余量', 'QUANTITY_EXCEEDED')
    const list = MOCK.batches[Number(orderId)] || (MOCK.batches[Number(orderId)] = [])
    if (list.some((b) => b.batchNo.toLowerCase() === String(payload.batchNo).toLowerCase())) {
      return traceErr(409, '批次号重复', 'DUPLICATE')
    }
    let preview
    if (rule.mode === 'RANGE') {
      preview = previewRangeSerials({ prefix: rule.prefix, digits: rule.digits, start: payload.start, quantity: qty })
    } else {
      preview = previewListSerials({ prefix: rule.prefix, digits: rule.digits, numbers: payload.numbers })
      if (!preview.error && preview.serials.length !== qty) preview = { serials: [], error: '列表长度须等于数量' }
    }
    if (preview.error) return traceErr(400, preview.error, 'INVALID_PARAMETER')
    for (const s of preview.serials) {
      if (MOCK.usedSerials.has(s)) return traceErr(409, '序列号已占用', 'SERIAL_CONFLICT')
    }
    const id = Math.max(80, ...Object.values(MOCK.batches).flat().map((b) => b.id)) + 1
    const batch = {
      id, projectId: Number(projectId), hardwareVersionId: Number(hardwareVersionId), version: 0,
      batchNo: String(payload.batchNo), quantity: qty,
      start: rule.mode === 'RANGE' ? Number(payload.start) : null,
      numbers: rule.mode === 'LIST' ? payload.numbers.map(Number) : null,
      orderId: Number(orderId), ruleId: rule.id, serials: preview.serials, status: 'RECORDED'
    }
    preview.serials.forEach((s) => MOCK.usedSerials.add(s))
    list.push(batch)
    order.producedQuantity += qty
    order.version += 1
    if (order.producedQuantity >= order.quantity) order.status = 'COMPLETED'
    return clone(batch)
  })()
}

// ========== 序列化规则 ==========

export function getSerialRule(projectId, productId, hardwareVersionId) {
  if (!getMockEnabled()) return request.get(`${vBase(projectId, productId, hardwareVersionId)}/serial-rule`)
  return (async () => {
    await mockDelay()
    if (isMockScenario('empty')) return null
    if (isMockScenario('error')) return traceErr(503, '规则加载失败', 'STORAGE_UNAVAILABLE')
    return clone(MOCK.rule)
  })()
}

/**
 * 保存/更新序列化规则。
 * 首次创建须 ifNoneMatch='*'；其后传当前规则 version 作 ifMatch。
 */
export function saveSerialRule(projectId, productId, hardwareVersionId, payload, idemKey, { ifMatch, ifNoneMatch } = {}) {
  const key = idemKey || createIdempotencyKey('w51')
  if (!getMockEnabled()) {
    return request.put(`${vBase(projectId, productId, hardwareVersionId)}/serial-rule`, payload, {
      headers: ruleHeaders(key, { ifMatch, ifNoneMatch })
    })
  }
  return (async () => {
    await mockDelay()
    const pErr = validatePrefix(payload.prefix)
    if (pErr) return traceErr(400, pErr, 'INVALID_PARAMETER')
    const dErr = validateDigits(payload.digits)
    if (dErr) return traceErr(400, dErr, 'INVALID_PARAMETER')
    if (![SERIAL_RULE_MODE.RANGE, SERIAL_RULE_MODE.LIST].includes(payload.mode)) {
      return traceErr(400, '模式须为 RANGE 或 LIST', 'INVALID_PARAMETER')
    }
    if (MOCK.rule?.locked) return traceErr(409, '规则已锁定，不可修改', 'IMMUTABLE')
    if (!MOCK.rule) {
      if (ifNoneMatch !== '*') return traceErr(400, '首次创建须带 If-None-Match: *', 'INVALID_PARAMETER')
      MOCK.rule = { id: 51, projectId: Number(projectId), hardwareVersionId: Number(hardwareVersionId), version: 0, prefix: payload.prefix, digits: Number(payload.digits), mode: payload.mode, locked: false }
    } else {
      if (ifMatch != null && String(MOCK.rule.version) !== String(ifMatch)) return traceErr(409, '规则版本过期', 'STALE_VERSION')
      MOCK.rule = { ...MOCK.rule, version: MOCK.rule.version + 1, prefix: payload.prefix, digits: Number(payload.digits), mode: payload.mode }
    }
    return clone(MOCK.rule)
  })()
}

/** mock 专用：切换 mock 场景时重置内存态（仅测试/演示使用） */
export function __resetMock() {
  MOCK.rule = { id: 51, projectId: 7, hardwareVersionId: 31, version: 1, prefix: 'USN-', digits: 4, mode: 'RANGE', locked: true }
  MOCK_IDEM.clear()
}

export { currentMockScenario }
