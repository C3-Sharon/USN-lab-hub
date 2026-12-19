/**
 * W50 契约测试：资源盘点录入与独立双签复核 API 对齐
 *
 * 契约来源：docs/contracts/INVENTORY_ISSUANCE_API.md D11（W50 第 14 周 FROZEN）
 * 周任务：docs/weekly/2026-W50.md（唯一实现依据）
 *
 * 覆盖：
 *   - 状态机 DRAFT -> PENDING_REVIEW -> POSTED | REJECTED
 *   - 端点：列表 GET、详情 GET、建单 POST、提交 POST、通过 POST、驳回 POST
 *   - 所有 POST 带 Idempotency-Key；submit/approve/reject 另带 If-Match: "version"
 *   - 权限矩阵：普通成员禁入、STOCK_KEEPER 建/提交、另一名 STOCK_KEEPER/SYSTEM_ADMIN 复核
 *   - 自审禁用、终态只读、驳回重建、非零差必填、驳回意见必填
 *   - 错误 reason 全集（D11 §HTTP 表）
 *
 * 运行：npm run test:w50
 */

import assert from 'node:assert/strict'
import { readFileSync, writeFileSync, rmSync } from 'node:fs'
import { fileURLToPath, pathToFileURL } from 'node:url'
import path from 'node:path'

const here = path.dirname(fileURLToPath(import.meta.url))
const tmpFiles = []

let pass = 0
let fail = 0
const failures = []

async function test(name, fn) {
  try {
    await fn()
    pass++
    process.stdout.write(`  ✓ ${name}\n`)
  } catch (err) {
    fail++
    const detail = err instanceof Error ? err.message : JSON.stringify(err)
    failures.push({ name, message: detail })
    process.stdout.write(`  ✗ ${name}\n    ${detail}\n`)
  }
}

function makeStub(name, code) {
  const file = path.join(here, `.tmp-w50-stub-${name}-${Date.now()}-${Math.random().toString(36).slice(2)}.mjs`)
  writeFileSync(file, code)
  tmpFiles.push(file)
  return pathToFileURL(file).href
}

const requestStubUrl = makeStub('request', `export default {
  get(url, config) { globalThis.__W50_CALLS.push({ method: 'GET', url, config }); return Promise.resolve({ data: {} }) },
  post(url, data, config) { globalThis.__W50_CALLS.push({ method: 'POST', url, data, config }); return Promise.resolve({ data: {} }) }
}`)

const userStubUrl = makeStub('user', `export const currentRoles = () => globalThis.__W50_ROLES || ['MEMBER']; export const userStore = { userInfo: { id: 7 } }`)
const roleStubUrl = makeStub('permission', `export const ROLE = {
  SYSTEM_ADMIN: 'SYSTEM_ADMIN',
  TEACHER: 'TEACHER',
  STOCK_KEEPER: 'STOCK_KEEPER',
  MEMBER: 'MEMBER'
}`)
const mockStubUrl = makeStub('mock', `export const getMockEnabled = () => false`)
const mockScenarioStubUrl = makeStub('mockScenario', `export const isMockScenario = () => false; export const mockDelay = () => Promise.resolve(); export const mockReject = (code, msg, reason, data) => Promise.reject({ code, msg, reason, data }); export const mockTraceId = () => 'mock'`)

const aliasTargets = {
  'utils/request': requestStubUrl,
  'store/user': userStubUrl,
  'utils/permission': roleStubUrl,
  'utils/mock': mockStubUrl,
  'utils/mockScenario': mockScenarioStubUrl,
  'utils/idempotency': pathToFileURL(path.join(here, '../../utils/idempotency.js')).href
}

async function loadApi() {
  const srcPath = fileURLToPath(new URL('../inventoryStocktake.js', import.meta.url))
  let code = readFileSync(srcPath, 'utf8')
  code = code.replace(/from '@\/([^']+)'/g, (whole, sub) => {
    const target = aliasTargets[sub]
    assert.ok(target, `缺少别名映射 @/${sub}`)
    return `from '${target}'`
  })
  const tmpPath = path.join(here, `.tmp-w50-${Date.now()}-${Math.random().toString(36).slice(2)}.mjs`)
  writeFileSync(tmpPath, code)
  tmpFiles.push(tmpPath)
  return import(pathToFileURL(tmpPath).href)
}

function cleanup() {
  for (const file of tmpFiles) {
    try { rmSync(file, { force: true }) } catch { /* 忽略清理失败 */ }
  }
}

function lastCall() {
  return globalThis.__W50_CALLS[globalThis.__W50_CALLS.length - 1]
}

const run = async () => {
  globalThis.__W50_CALLS = []
  globalThis.__W50_ROLES = ['STOCK_KEEPER']
  const api = await loadApi()

  await test('状态机与枚举符合 D11', () => {
    assert.deepEqual([...Object.keys(api.STOCKTAKE_STATUS)].sort(), ['DRAFT', 'PENDING_REVIEW', 'POSTED', 'REJECTED'])
    assert.deepEqual([...api.STOCKTAKE_TERMINAL_STATUSES].sort(), ['POSTED', 'REJECTED'])
    assert.equal(api.stocktakeStatusMeta('PENDING_REVIEW').label, '待复核')
    assert.equal(api.isTerminalStocktake('POSTED'), true)
    assert.equal(api.isTerminalStocktake('REJECTED'), true)
    assert.equal(api.isTerminalStocktake('DRAFT'), false)
  })

  await test('D11 错误 reason 全集', () => {
    const reasons = api.STOCKTAKE_REASON
    assert.equal(reasons.INVALID_PARAMETER, 'INVALID_PARAMETER')
    assert.equal(reasons.STOCKTAKE_OPERATION_DENIED, 'STOCKTAKE_OPERATION_DENIED')
    assert.equal(reasons.STOCKTAKE_SELF_REVIEW, 'STOCKTAKE_SELF_REVIEW')
    assert.equal(reasons.STOCKTAKE_NOT_FOUND, 'STOCKTAKE_NOT_FOUND')
    assert.equal(reasons.INVENTORY_BATCH_NOT_FOUND, 'INVENTORY_BATCH_NOT_FOUND')
    assert.equal(reasons.IDEMPOTENCY_KEY_REUSED, 'IDEMPOTENCY_KEY_REUSED')
    assert.equal(reasons.VERSION_CONFLICT, 'VERSION_CONFLICT')
    assert.equal(reasons.STOCKTAKE_STATE_CONFLICT, 'STOCKTAKE_STATE_CONFLICT')
    assert.equal(reasons.INVENTORY_INSUFFICIENT_STOCK, 'INVENTORY_INSUFFICIENT_STOCK')
    assert.equal(reasons.STOCKTAKE_BOOK_CHANGED, 'STOCKTAKE_BOOK_CHANGED')
    assert.equal(reasons.INVENTORY_CONCURRENT_CONFLICT, 'INVENTORY_CONCURRENT_CONFLICT')
    assert.equal(reasons.STOCKTAKE_TRANSACTION_FAILED, 'STOCKTAKE_TRANSACTION_FAILED')
  })

  await test('权限矩阵：普通成员禁入，STOCK_KEEPER/SYSTEM_ADMIN 可访问', () => {
    globalThis.__W50_ROLES = ['MEMBER']
    assert.equal(api.canAccessStocktake(), false)
    assert.equal(api.canCreateStocktake(), false)
    globalThis.__W50_ROLES = ['STOCK_KEEPER']
    assert.equal(api.canAccessStocktake(), true)
    assert.equal(api.canCreateStocktake(), true)
    globalThis.__W50_ROLES = ['SYSTEM_ADMIN']
    assert.equal(api.canAccessStocktake(), true)
    assert.equal(api.canCreateStocktake(), false) // 管理员不替代建单
    globalThis.__W50_ROLES = ['STOCK_KEEPER'] // 恢复
  })

  await test('自审禁用：盘点人不能复核自己的单', () => {
    // 模拟 counterId=7，当前用户 id=7
    const ownOrder = { id: 41, status: 'PENDING_REVIEW', counterId: 7 }
    assert.equal(api.isStocktakeCounter(ownOrder), true)
    assert.equal(api.canReviewStocktake(ownOrder), false) // 自审禁用
    // 另一名 STOCK_KEEPER（id=8）可以复核
    const otherOrder = { id: 41, status: 'PENDING_REVIEW', counterId: 8 }
    assert.equal(api.canReviewStocktake(otherOrder), true)
    // 管理员也可以复核
    globalThis.__W50_ROLES = ['SYSTEM_ADMIN']
    assert.equal(api.canReviewStocktake(otherOrder), true)
    globalThis.__W50_ROLES = ['STOCK_KEEPER']
  })

  await test('提交：仅 DRAFT 且本人', () => {
    const draft = { id: 41, status: 'DRAFT', counterId: 7 }
    assert.equal(api.canSubmitStocktake(draft), true)
    const pending = { id: 41, status: 'PENDING_REVIEW', counterId: 7 }
    assert.equal(api.canSubmitStocktake(pending), false)
    const otherDraft = { id: 41, status: 'DRAFT', counterId: 8 }
    assert.equal(api.canSubmitStocktake(otherDraft), false)
  })

  await test('终态只读 + 驳回重建', () => {
    const posted = { id: 40, status: 'POSTED', counterId: 7 }
    assert.equal(api.canSubmitStocktake(posted), false)
    assert.equal(api.canReviewStocktake(posted), false)
    const rejected = { id: 39, status: 'REJECTED', counterId: 7 }
    assert.equal(api.canRebuildStocktake(rejected), true)
  })

  await test('列表端点：GET /api/inventory-stocktakes', async () => {
    await api.listStocktakes({ page: 1, pageSize: 20, status: 'PENDING_REVIEW' })
    const call = lastCall()
    assert.equal(call.method, 'GET')
    assert.equal(call.url, '/api/inventory-stocktakes')
    assert.equal(call.config.params.page, 1)
    assert.equal(call.config.params.pageSize, 20)
    assert.equal(call.config.params.status, 'PENDING_REVIEW')
  })

  await test('详情端点：GET /api/inventory-stocktakes/41', async () => {
    await api.getStocktake(41)
    const call = lastCall()
    assert.equal(call.method, 'GET')
    assert.equal(call.url, '/api/inventory-stocktakes/41')
  })

  await test('建单：POST 基址，带 Idempotency-Key，无 If-Match', async () => {
    await api.createStocktake({ batchIds: [11, 12] }, 'k-create')
    const call = lastCall()
    assert.equal(call.method, 'POST')
    assert.equal(call.url, '/api/inventory-stocktakes')
    assert.equal(call.config.headers['Idempotency-Key'], 'k-create')
    assert.equal(call.config.headers['If-Match'], undefined)
    assert.deepEqual(call.data, { lines: [{ batchId: 11 }, { batchId: 12 }] })
  })

  await test('提交：POST /41/submit，带 Idempotency-Key 和 If-Match "0"', async () => {
    await api.submitStocktake(41, [{ batchId: 11, actualQuantity: 8.0, reason: '短少两件' }], 0, 'k-submit')
    const call = lastCall()
    assert.equal(call.method, 'POST')
    assert.equal(call.url, '/api/inventory-stocktakes/41/submit')
    assert.equal(call.config.headers['Idempotency-Key'], 'k-submit')
    assert.equal(call.config.headers['If-Match'], '"0"')
    // 前端不传 deltaQuantity
    assert.equal(call.data.lines[0].deltaQuantity, undefined)
    assert.equal(call.data.lines[0].actualQuantity, 8.0)
  })

  await test('通过：POST /41/approve，带 If-Match "1"', async () => {
    await api.approveStocktake(41, '复点一致', 1, 'k-approve')
    const call = lastCall()
    assert.equal(call.method, 'POST')
    assert.equal(call.url, '/api/inventory-stocktakes/41/approve')
    assert.equal(call.config.headers['Idempotency-Key'], 'k-approve')
    assert.equal(call.config.headers['If-Match'], '"1"')
    assert.equal(call.data.reviewNote, '复点一致')
  })

  await test('驳回：POST /41/reject，带 If-Match "1"', async () => {
    await api.rejectStocktake(41, '批次混放，重新盘点', 1, 'k-reject')
    const call = lastCall()
    assert.equal(call.method, 'POST')
    assert.equal(call.url, '/api/inventory-stocktakes/41/reject')
    assert.equal(call.config.headers['Idempotency-Key'], 'k-reject')
    assert.equal(call.config.headers['If-Match'], '"1"')
    assert.equal(call.data.reviewNote, '批次混放，重新盘点')
  })

  await test('驳回意见为空：前端先于请求拦截', async () => {
    await assert.rejects(
      () => api.rejectStocktake(41, '   ', 1, 'k-reject-empty'),
      (err) => err.reason === 'INVALID_PARAMETER' && err.code === 400
    )
  })

  await test('实盘数量格式化：decimal(19,3)', () => {
    assert.equal(api.formatQuantity(10), '10.000')
    assert.equal(api.formatQuantity(-2), '-2.000')
    assert.equal(api.formatQuantity(0), '0.000')
    assert.equal(api.formatQuantity(null), '—')
    assert.equal(api.formatQuantity(undefined), '—')
  })
}

run()
  .then(() => {
    cleanup()
    process.stdout.write(`\n结果：${pass} 通过 / ${fail} 失败\n`)
    if (fail) {
      process.exit(1)
    }
  })
  .catch((err) => {
    cleanup()
    process.stderr.write(`\n测试运行异常：${err.message}\n`)
    process.exit(1)
  })
