import request from '@/utils/request'
import { getMockEnabled } from '@/utils/mock'
import { userStore, currentRoles } from '@/store/user'
import { ROLE } from '@/utils/permission'
import { idempotencyHeaders, requestDigest } from '@/utils/idempotency'
import { currentMockScenario, mockDelay, mockTraceId } from '@/utils/mockScenario'

/**
 * 自研硬件产品与版本 API（第 13 周 / M04-W01）
 *
 * 路线语义（docs/governance/ROADMAP_26_WEEKS.md 第 13 周）：
 *   产品交付「硬件产品/版本字段」；前端交付「产品和版本页面」；
 *   验收「项目关联硬件版本」。第 14-15 周的 BOM、打板、装配、板卡实例不在本周范围。
 *
 * 重要边界：本周产品契约尚未 FROZEN（CURRENT_STATE 注明「产品开工前需完成资源盘点契约评审」）。
 * 因此本模块是「隔离的视觉骨架 + 逐字段对齐路线语义的 mock」，真实端点按草案占位：
 *   - 契约冻结前，所有字段以路线语义与本实验室既有命名为准，不引入业务专有概念；
 *   - 真实端点路径先按 /api/hardware-products、/api/hardware-versions 占位，产品冻结后对齐契约；
 *   - mock 默认关闭（VITE_USE_MOCK），真实接口（VITE_USE_MOCK=false）完全忽略 ?mockState。
 *
 * 草案端点（待契约 FROZEN 后校正）：
 *   GET/POST            /api/hardware-products
 *   GET/PUT             /api/hardware-products/{productId}
 *   GET/POST            /api/hardware-versions
 *   GET/PUT             /api/hardware-versions/{versionId}
 *   POST                /api/hardware-versions/{versionId}/publish|deprecate
 */

// ========== 枚举（路线语义；待产品 FROZEN 校正） ==========

export const PRODUCT_STATUS = Object.freeze({
  DRAFT: 'DRAFT',
  ACTIVE: 'ACTIVE',
  RETIRED: 'RETIRED'
})

export const PRODUCT_STATUS_META = Object.freeze({
  [PRODUCT_STATUS.DRAFT]: { label: '草稿', tagType: 'info', desc: '字段尚未冻结，可编辑' },
  [PRODUCT_STATUS.ACTIVE]: { label: '在售', tagType: 'success', desc: '可被项目关联的硬件产品' },
  [PRODUCT_STATUS.RETIRED]: { label: '已退役', tagType: 'danger', desc: '终态，不再关联新项目' }
})

export const PRODUCT_CATEGORY = Object.freeze({
  POWER_MONITOR: 'POWER_MONITOR',
  SENSOR_NODE: 'SENSOR_NODE',
  GATEWAY: 'GATEWAY',
  EDGE_TERMINAL: 'EDGE_TERMINAL',
  OTHER: 'OTHER'
})

export const PRODUCT_CATEGORY_META = Object.freeze({
  [PRODUCT_CATEGORY.POWER_MONITOR]: { label: '功耗监测板' },
  [PRODUCT_CATEGORY.SENSOR_NODE]: { label: '传感节点' },
  [PRODUCT_CATEGORY.GATEWAY]: { label: '网关' },
  [PRODUCT_CATEGORY.EDGE_TERMINAL]: { label: '边缘终端' },
  [PRODUCT_CATEGORY.OTHER]: { label: '其他' }
})

/** 版本生命周期：与实验模板版本语义一致（DRAFT/PUBLISHED/DEPRECATED），便于复用既有心智 */
export const VERSION_STATUS = Object.freeze({
  DRAFT: 'DRAFT',
  PUBLISHED: 'PUBLISHED',
  DEPRECATED: 'DEPRECATED'
})

export const VERSION_STATUS_META = Object.freeze({
  [VERSION_STATUS.DRAFT]: { label: '草稿', tagType: 'info', desc: '可编辑，未发布前不关联项目' },
  [VERSION_STATUS.PUBLISHED]: { label: '已发布', tagType: 'success', desc: '可被项目关联；内容不可改' },
  [VERSION_STATUS.DEPRECATED]: { label: '已废弃', tagType: 'warning', desc: '不破坏既有项目引用' }
})

// ========== 元数据查询 ==========

export function productStatusMeta(status) {
  return PRODUCT_STATUS_META[status] || { label: status || '—', tagType: 'info', desc: '' }
}

export function productCategoryMeta(category) {
  return PRODUCT_CATEGORY_META[category] || { label: category || '—' }
}

export function versionStatusMeta(status) {
  return VERSION_STATUS_META[status] || { label: status || '—', tagType: 'info', desc: '' }
}

export function isImmutableVersion(status) {
  return [VERSION_STATUS.PUBLISHED, VERSION_STATUS.DEPRECATED].includes(status)
}

// ========== 展示格式 ==========

export function formatVersionNo(no) {
  return no || '—'
}

// ========== 权限（前端只控制 UI，真正鉴权以后端为准） ==========

export function currentUserId() {
  return userStore.userInfo?.id ?? null
}

export function hasRole(role) {
  return currentRoles().includes(role)
}

/** 第 13 周验收为「项目关联硬件版本」，成员在项目内可读硬件产品与已发布版本 */
export function canAccessHardware() {
  return currentRoles().some((role) => Object.values(ROLE).includes(role))
}

/** 产品/版本字段的录入与维护：老师 + 库管 + 管理员 */
export function canManageHardware() {
  return hasRole(ROLE.SYSTEM_ADMIN) || hasRole(ROLE.TEACHER) || hasRole(ROLE.STOCK_KEEPER)
}

/** 版本发布/废弃：老师 + 管理员（对应产品字段冻结的责任人） */
export function canPublishVersion() {
  return hasRole(ROLE.SYSTEM_ADMIN) || hasRole(ROLE.TEACHER)
}

// ========== 权限门（mock 用） ==========

function writeGuard() {
  if (!canManageHardware()) {
    return mockFail(403, '当前账号没有硬件产品/版本维护权限', 'HARDWARE_OPERATION_DENIED', null)
  }
  return null
}

// ========== Mock 基础数据（字段对齐路线语义，不发明业务专有概念） ==========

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

const MOCK_PRODUCTS = [
  {
    id: 90001,
    productCode: 'HW-PM',
    name: '功耗监测板 PM-001',
    category: 'POWER_MONITOR',
    description: '电流/电压/功率三合一采集与阈值告警的自研监测板，配合 PM-001 模拟器使用。',
    projectId: 10,
    projectName: MOCK_PROJECT_NAMES[10],
    ownerUserId: 3,
    ownerName: userName(3),
    status: 'ACTIVE',
    mediaIds: [],
    primaryMediaId: null,
    version: 2,
    createTime: '2026-12-01T09:00:00+08:00',
    updateTime: '2026-12-10T10:00:00+08:00'
  },
  {
    id: 90002,
    productCode: 'HW-SN',
    name: '多通道传感节点',
    category: 'SENSOR_NODE',
    description: '温湿度与光照采集节点，预留扩展接口。',
    projectId: 10,
    projectName: MOCK_PROJECT_NAMES[10],
    ownerUserId: 3,
    ownerName: userName(3),
    status: 'ACTIVE',
    mediaIds: [],
    primaryMediaId: null,
    version: 1,
    createTime: '2026-12-05T09:00:00+08:00',
    updateTime: '2026-12-05T09:00:00+08:00'
  },
  {
    id: 90003,
    productCode: 'HW-GW',
    name: '边缘网关（草稿）',
    category: 'GATEWAY',
    description: '草案：本地汇聚与上云转发，字段待产品冻结。',
    projectId: null,
    projectName: null,
    ownerUserId: 4,
    ownerName: userName(4),
    status: 'DRAFT',
    mediaIds: [],
    primaryMediaId: null,
    version: 1,
    createTime: '2026-12-12T09:00:00+08:00',
    updateTime: '2026-12-12T09:00:00+08:00'
  },
  {
    id: 90004,
    productCode: 'HW-LEGACY',
    name: '旧款采集板（已退役）',
    category: 'OTHER',
    description: '历史自研板，已停止维护与关联。',
    projectId: null,
    projectName: null,
    ownerUserId: 12,
    ownerName: userName(12),
    status: 'RETIRED',
    mediaIds: [],
    primaryMediaId: null,
    version: 3,
    createTime: '2026-06-01T09:00:00+08:00',
    updateTime: '2026-09-01T09:00:00+08:00'
  }
]

const MOCK_VERSIONS = [
  {
    id: 80001,
    productId: 90001,
    productName: '功耗监测板 PM-001',
    versionNo: 'v1.0',
    status: 'PUBLISHED',
    releaseNote: '初版发布；支持 voltage/current/power 与阈值建议确认。',
    publishedBy: 3,
    publishedByName: userName(3),
    publishedAt: '2026-12-08T10:00:00+08:00',
    deprecatedBy: null,
    deprecatedAt: null,
    version: 2,
    createTime: '2026-12-06T09:00:00+08:00',
    updateTime: '2026-12-08T10:00:00+08:00'
  },
  {
    id: 80002,
    productId: 90001,
    productName: '功耗监测板 PM-001',
    versionNo: 'v1.1',
    status: 'DRAFT',
    releaseNote: '草案：增加功率因数与谐波采样（字段待冻结）。',
    publishedBy: null,
    publishedByName: null,
    publishedAt: null,
    deprecatedBy: null,
    deprecatedAt: null,
    version: 1,
    createTime: '2026-12-10T09:00:00+08:00',
    updateTime: '2026-12-10T09:00:00+08:00'
  },
  {
    id: 80003,
    productId: 90002,
    productName: '多通道传感节点',
    versionNo: 'v1.0',
    status: 'PUBLISHED',
    releaseNote: '初版：温湿度 + 光照三通道。',
    publishedBy: 3,
    publishedByName: userName(3),
    publishedAt: '2026-12-06T10:00:00+08:00',
    deprecatedBy: null,
    deprecatedAt: null,
    version: 1,
    createTime: '2026-12-05T09:00:00+08:00',
    updateTime: '2026-12-06T10:00:00+08:00'
  },
  {
    id: 80004,
    productId: 90004,
    productName: '旧款采集板（已退役）',
    versionNo: 'v0.9',
    status: 'DEPRECATED',
    releaseNote: '历史版本，保留供旧项目引用。',
    publishedBy: 12,
    publishedByName: userName(12),
    publishedAt: '2026-06-20T10:00:00+08:00',
    deprecatedBy: 1,
    deprecatedAt: '2026-09-01T09:00:00+08:00',
    version: 2,
    createTime: '2026-06-18T09:00:00+08:00',
    updateTime: '2026-09-01T09:00:00+08:00'
  }
]

// ========== Mock 辅助 ==========

function mockFail(code, msg, reason, data = null) {
  return Promise.reject({ code, msg, reason, data: { ...(data || {}), traceId: mockTraceId('w49') } })
}

function scenarioConflict() {
  if (currentMockScenario() === 'conflict') {
    return mockFail(409, '硬件产品/版本已被他人更新，请刷新后重试', 'VERSION_CONFLICT', { currentVersion: 999 })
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

function isProductVisible(product) {
  if (!product) return false
  if (hasRole(ROLE.SYSTEM_ADMIN) || hasRole(ROLE.TEACHER) || hasRole(ROLE.STOCK_KEEPER)) return true
  if (product.projectId == null) return true
  const allowed = MOCK_USER_PROJECTS[currentUserId()] || []
  return allowed.includes(Number(product.projectId))
}

function requireVisibleProduct(productId) {
  return MOCK_PRODUCTS.find((p) => Number(p.id) === Number(productId) && isProductVisible(p)) || null
}

function isVersionVisible(version) {
  if (!version) return false
  const product = MOCK_PRODUCTS.find((p) => Number(p.id) === Number(version.productId))
  return isProductVisible(product)
}

function requireVisibleVersion(versionId) {
  return MOCK_VERSIONS.find((v) => Number(v.id) === Number(versionId) && isVersionVisible(v)) || null
}

function productSummary(product) {
  return { ...product }
}

function versionSummary(version) {
  return { ...version }
}

// ========== 幂等 ==========

const MOCK_IDEMPOTENCY = new Map()

function withIdempotency(operation, key, payload, handler) {
  if (!key) {
    return Promise.resolve().then(handler).catch((err) => {
      if (err?.code && err?.reason) {
        return mockFail(err.code, err.message || '请求失败', err.reason, err.data || null)
      }
      return Promise.reject(err)
    })
  }
  const storeKey = `${operation}:${key}`
  const digest = requestDigest(payload)
  const existing = MOCK_IDEMPOTENCY.get(storeKey)
  if (existing) {
    if (existing.digest === digest) return Promise.resolve(JSON.parse(JSON.stringify(existing.result)))
    return mockFail(409, '同一幂等键被用于不同请求', 'IDEMPOTENCY_KEY_REUSED', null)
  }
  return Promise.resolve()
    .then(handler)
    .then((result) => {
      MOCK_IDEMPOTENCY.set(storeKey, { digest, result })
      return result
    })
    .catch((err) => {
      if (err?.code && err?.reason) {
        return mockFail(err.code, err.message || '请求失败', err.reason, err.data || null)
      }
      return Promise.reject(err)
    })
}

// ========== 产品：列表 / 详情 / 创建 / 更新 ==========

export function listHardwareProducts(params = {}) {
  if (!getMockEnabled()) {
    return request.get('/api/hardware-products', { params })
  }
  if (currentMockScenario() === 'loading') return mockDelay(2200).then(() => pageOf([], params))
  if (currentMockScenario() === 'empty') return Promise.resolve(pageOf([], params))
  if (currentMockScenario() === 'error') return mockFail(500, '硬件产品列表加载失败', 'INTERNAL_ERROR', null)
  if (currentMockScenario() === 'permission') {
    return mockFail(403, '当前账号没有硬件产品访问权限', 'HARDWARE_OPERATION_DENIED', null)
  }
  if (!canAccessHardware()) {
    return mockFail(403, '当前账号没有硬件产品访问权限', 'HARDWARE_OPERATION_DENIED', null)
  }
  const keyword = String(params.keyword || '').trim().toLowerCase()
  const status = params.status || ''
  let list = MOCK_PRODUCTS.filter((product) => {
    if (!isProductVisible(product)) return false
    if (status && product.status !== status) return false
    if (keyword) {
      const hay = `${product.productCode} ${product.name} ${product.description}`.toLowerCase()
      if (!hay.includes(keyword)) return false
    }
    return true
  })
  list = sortedCopy(list, params.sort, ['updateTime', 'productCode', 'createTime'], 'updateTime')
  return Promise.resolve(pageOf(list, params))
}

export function getHardwareProduct(productId) {
  if (!getMockEnabled()) {
    return request.get(`/api/hardware-products/${productId}`)
  }
  if (currentMockScenario() === 'permission') {
    return mockFail(404, '硬件产品不存在', 'HARDWARE_PRODUCT_NOT_FOUND', null)
  }
  const product = requireVisibleProduct(productId)
  if (!product) return mockFail(404, '硬件产品不存在', 'HARDWARE_PRODUCT_NOT_FOUND', null)
  return Promise.resolve(productSummary(product))
}

export function createHardwareProduct(payload, idempotencyKey) {
  if (!getMockEnabled()) {
    return request.post('/api/hardware-products', payload, { headers: idempotencyHeaders(idempotencyKey) })
  }
  const guard = writeGuard()
  if (guard) return guard
  const conflict = scenarioConflict()
  if (conflict) return conflict
  if (!payload?.name || !payload?.productCode) {
    return mockFail(400, '产品编码与名称为必填', 'INVALID_PARAMETER', null)
  }
  return withIdempotency('create-product', idempotencyKey, payload, () => {
    if (MOCK_PRODUCTS.some((p) => p.productCode === payload.productCode)) {
      throw Object.assign(new Error('产品编码已存在'), { code: 409, reason: 'HARDWARE_PRODUCT_CODE_DUPLICATE' })
    }
    const product = {
      id: nextMockId(MOCK_PRODUCTS),
      productCode: payload.productCode,
      name: payload.name,
      category: payload.category || 'OTHER',
      description: payload.description || '',
      projectId: payload.projectId ?? null,
      projectName: payload.projectId ? MOCK_PROJECT_NAMES[payload.projectId] || null : null,
      ownerUserId: currentUserId() || 1,
      ownerName: userName(currentUserId() || 1),
      status: PRODUCT_STATUS.DRAFT,
      mediaIds: [],
      primaryMediaId: null,
      version: 1,
      createTime: nowIso(),
      updateTime: nowIso()
    }
    MOCK_PRODUCTS.push(product)
    return productSummary(product)
  })
}

export function updateHardwareProduct(productId, payload, idempotencyKey) {
  if (!getMockEnabled()) {
    return request.put(`/api/hardware-products/${productId}`, payload, { headers: idempotencyHeaders(idempotencyKey) })
  }
  const guard = writeGuard()
  if (guard) return guard
  const conflict = scenarioConflict()
  if (conflict) return conflict
  const product = requireVisibleProduct(productId)
  if (!product) return mockFail(404, '硬件产品不存在', 'HARDWARE_PRODUCT_NOT_FOUND', null)
  const stale = assertVersion(product, payload.productVersion)
  if (stale) return stale
  return withIdempotency('update-product', idempotencyKey, payload, () => {
    if (payload.name != null) product.name = payload.name
    if (payload.category != null) product.category = payload.category
    if (payload.description != null) product.description = payload.description
    if (payload.projectId !== undefined) {
      product.projectId = payload.projectId ?? null
      product.projectName = payload.projectId ? MOCK_PROJECT_NAMES[payload.projectId] || null : null
    }
    product.version += 1
    product.updateTime = nowIso()
    return productSummary(product)
  })
}

// ========== 版本：列表 / 详情 / 创建 / 更新 / 发布 / 废弃 ==========

export function listHardwareVersions(params = {}) {
  if (!getMockEnabled()) {
    return request.get('/api/hardware-versions', { params })
  }
  if (currentMockScenario() === 'loading') return mockDelay(2200).then(() => pageOf([], params))
  if (currentMockScenario() === 'empty') return Promise.resolve(pageOf([], params))
  if (currentMockScenario() === 'error') return mockFail(500, '版本列表加载失败', 'INTERNAL_ERROR', null)
  if (currentMockScenario() === 'permission') {
    return mockFail(403, '当前账号没有版本访问权限', 'HARDWARE_OPERATION_DENIED', null)
  }
  if (!canAccessHardware()) {
    return mockFail(403, '当前账号没有版本访问权限', 'HARDWARE_OPERATION_DENIED', null)
  }
  const productId = params.productId ? Number(params.productId) : null
  const status = params.status || ''
  let list = MOCK_VERSIONS.filter((version) => {
    if (!isVersionVisible(version)) return false
    if (productId && Number(version.productId) !== productId) return false
    if (status && version.status !== status) return false
    return true
  })
  list = sortedCopy(list, params.sort, ['updateTime', 'versionNo', 'createTime'], 'updateTime')
  return Promise.resolve(pageOf(list, params))
}

export function getHardwareVersion(versionId) {
  if (!getMockEnabled()) {
    return request.get(`/api/hardware-versions/${versionId}`)
  }
  if (currentMockScenario() === 'permission') {
    return mockFail(404, '硬件版本不存在', 'HARDWARE_VERSION_NOT_FOUND', null)
  }
  const version = requireVisibleVersion(versionId)
  if (!version) return mockFail(404, '硬件版本不存在', 'HARDWARE_VERSION_NOT_FOUND', null)
  return Promise.resolve(versionSummary(version))
}

export function createHardwareVersion(payload, idempotencyKey) {
  if (!getMockEnabled()) {
    return request.post('/api/hardware-versions', payload, { headers: idempotencyHeaders(idempotencyKey) })
  }
  const guard = writeGuard()
  if (guard) return guard
  const conflict = scenarioConflict()
  if (conflict) return conflict
  const product = requireVisibleProduct(payload?.productId)
  if (!product) return mockFail(404, '硬件产品不存在', 'HARDWARE_PRODUCT_NOT_FOUND', null)
  if (!payload?.versionNo) return mockFail(400, '版本号为必填', 'INVALID_PARAMETER', null)
  return withIdempotency('create-version', idempotencyKey, payload, () => {
    if (MOCK_VERSIONS.some((v) => Number(v.productId) === Number(payload.productId) && v.versionNo === payload.versionNo)) {
      throw Object.assign(new Error('同产品下版本号重复'), { code: 409, reason: 'HARDWARE_VERSION_NO_DUPLICATE' })
    }
    const version = {
      id: nextMockId(MOCK_VERSIONS),
      productId: product.id,
      productName: product.name,
      versionNo: payload.versionNo,
      status: VERSION_STATUS.DRAFT,
      releaseNote: payload.releaseNote || '',
      publishedBy: null,
      publishedByName: null,
      publishedAt: null,
      deprecatedBy: null,
      deprecatedAt: null,
      version: 1,
      createTime: nowIso(),
      updateTime: nowIso()
    }
    MOCK_VERSIONS.push(version)
    return versionSummary(version)
  })
}

export function updateHardwareVersion(versionId, payload, idempotencyKey) {
  if (!getMockEnabled()) {
    return request.put(`/api/hardware-versions/${versionId}`, payload, { headers: idempotencyHeaders(idempotencyKey) })
  }
  const guard = writeGuard()
  if (guard) return guard
  const conflict = scenarioConflict()
  if (conflict) return conflict
  const version = requireVisibleVersion(versionId)
  if (!version) return mockFail(404, '硬件版本不存在', 'HARDWARE_VERSION_NOT_FOUND', null)
  if (isImmutableVersion(version.status)) {
    return mockFail(409, '已发布/已废弃版本内容不可修改', 'HARDWARE_VERSION_IMMUTABLE', null)
  }
  const stale = assertVersion(version, payload.version)
  if (stale) return stale
  return withIdempotency('update-version', idempotencyKey, payload, () => {
    if (payload.releaseNote != null) version.releaseNote = payload.releaseNote
    version.version += 1
    version.updateTime = nowIso()
    return versionSummary(version)
  })
}

export function publishHardwareVersion(versionId, payload, idempotencyKey) {
  if (!getMockEnabled()) {
    return request.post(`/api/hardware-versions/${versionId}/publish`, payload, { headers: idempotencyHeaders(idempotencyKey) })
  }
  const conflict = scenarioConflict()
  if (conflict) return conflict
  if (!canPublishVersion()) {
    return mockFail(403, '仅老师或管理员可发布版本', 'HARDWARE_VERSION_PUBLISH_DENIED', null)
  }
  const version = requireVisibleVersion(versionId)
  if (!version) return mockFail(404, '硬件版本不存在', 'HARDWARE_VERSION_NOT_FOUND', null)
  if (version.status !== VERSION_STATUS.DRAFT) {
    return mockFail(409, '仅草稿版本可发布', 'HARDWARE_VERSION_INVALID_TRANSITION', null)
  }
  const stale = assertVersion(version, payload?.version)
  if (stale) return stale
  return withIdempotency('publish-version', idempotencyKey, payload, () => {
    version.status = VERSION_STATUS.PUBLISHED
    version.publishedBy = currentUserId() || 1
    version.publishedByName = userName(currentUserId() || 1)
    version.publishedAt = nowIso()
    version.version += 1
    version.updateTime = nowIso()
    return versionSummary(version)
  })
}

export function deprecateHardwareVersion(versionId, payload, idempotencyKey) {
  if (!getMockEnabled()) {
    return request.post(`/api/hardware-versions/${versionId}/deprecate`, payload, { headers: idempotencyHeaders(idempotencyKey) })
  }
  const conflict = scenarioConflict()
  if (conflict) return conflict
  if (!canPublishVersion()) {
    return mockFail(403, '仅老师或管理员可废弃版本', 'HARDWARE_VERSION_PUBLISH_DENIED', null)
  }
  const version = requireVisibleVersion(versionId)
  if (!version) return mockFail(404, '硬件版本不存在', 'HARDWARE_VERSION_NOT_FOUND', null)
  if (version.status !== VERSION_STATUS.PUBLISHED) {
    return mockFail(409, '仅已发布版本可废弃', 'HARDWARE_VERSION_INVALID_TRANSITION', null)
  }
  const stale = assertVersion(version, payload?.version)
  if (stale) return stale
  return withIdempotency('deprecate-version', idempotencyKey, payload, () => {
    version.status = VERSION_STATUS.DEPRECATED
    version.deprecatedBy = currentUserId() || 1
    version.deprecatedAt = nowIso()
    version.version += 1
    version.updateTime = nowIso()
    return versionSummary(version)
  })
}

// ========== 兼容辅助 ==========

export function normalizePage(response) {
  if (!response) return { list: [], total: 0 }
  const list = response.items || response.list || []
  return { list, total: response.total ?? list.length }
}
