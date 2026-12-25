/**
 * W51 契约测试：BOM 快照、打板单、序列化规则与裸板批次 API 对齐
 *
 * 契约来源：docs/contracts/BOM_FABRICATION_API.md（FROZEN）
 * 周任务：docs/weekly/2026-W51.md
 *
 * 覆盖：
 *   - 枚举与状态机（BOM DRAFT→PUBLISHED；打板 DRAFT→ORDERED→COMPLETED / DRAFT→CANCELLED；规则 locked）
 *   - 端点 URL、Idempotency-Key、If-Match、首次规则 If-None-Match:*、批次 ruleVersion
 *   - 权限矩阵（SYSTEM_ADMIN/OWNER/MAINTAINER/MEMBER/OBSERVER）
 *   - 序列号预览 RANGE/LIST 补零与越界（预览非最终发号）
 *   - 错误 reason 全集
 *
 * 运行：npm run test:w51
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
  const file = path.join(here, `.tmp-w51-stub-${name}-${Date.now()}-${Math.random().toString(36).slice(2)}.mjs`)
  writeFileSync(file, code)
  tmpFiles.push(file)
  return pathToFileURL(file).href
}

const requestStubUrl = makeStub('request', `export default {
  get(url, config) { globalThis.__W51_CALLS.push({ method: 'GET', url, config }); return Promise.resolve({ data: {} }) },
  post(url, data, config) { globalThis.__W51_CALLS.push({ method: 'POST', url, data, config }); return Promise.resolve({ data: {} }) },
  put(url, data, config) { globalThis.__W51_CALLS.push({ method: 'PUT', url, data, config }); return Promise.resolve({ data: {} }) }
}`)
const userStubUrl = makeStub('user', `export const currentRoles = () => globalThis.__W51_ROLES || ['MEMBER']`)
const roleStubUrl = makeStub('permission', `export const ROLE = {
  SYSTEM_ADMIN: 'SYSTEM_ADMIN', TEACHER: 'TEACHER', STOCK_KEEPER: 'STOCK_KEEPER', MEMBER: 'MEMBER'
}`)
const mockStubUrl = makeStub('mock', `export const getMockEnabled = () => false`)
const mockScenarioStubUrl = makeStub('mockScenario', `export const currentMockScenario = () => ''; export const isMockScenario = () => false; export const mockDelay = () => Promise.resolve(); export const mockReject = (code, msg, reason, data) => Promise.reject({ code, msg, reason, data }); export const mockTraceId = () => 'mock'`)

const aliasTargets = {
  'utils/request': requestStubUrl,
  'store/user': userStubUrl,
  'utils/permission': roleStubUrl,
  'utils/mock': mockStubUrl,
  'utils/mockScenario': mockScenarioStubUrl,
  'utils/idempotency': pathToFileURL(path.join(here, '../../utils/idempotency.js')).href
}

async function loadApi() {
  const srcPath = fileURLToPath(new URL('../bomFabrication.js', import.meta.url))
  let code = readFileSync(srcPath, 'utf8')
  code = code.replace(/from '@\/([^']+)'/g, (whole, sub) => {
    const target = aliasTargets[sub]
    assert.ok(target, `缺少别名映射 @/${sub}`)
    return `from '${target}'`
  })
  const tmpPath = path.join(here, `.tmp-w51-${Date.now()}-${Math.random().toString(36).slice(2)}.mjs`)
  writeFileSync(tmpPath, code)
  tmpFiles.push(tmpPath)
  return import(pathToFileURL(tmpPath).href)
}

function cleanup() {
  for (const f of tmpFiles) {
    try { rmSync(f, { force: true }) } catch { /* ignore */ }
  }
}
function lastCall() {
  return globalThis.__W51_CALLS[globalThis.__W51_CALLS.length - 1]
}
const V = '/api/projects/7/hardware-products/21/versions/31'

const run = async () => {
  globalThis.__W51_CALLS = []
  globalThis.__W51_ROLES = ['MEMBER']
  const api = await loadApi()

  await test('枚举与状态机符合契约 §2', () => {
    assert.deepEqual([...Object.keys(api.BOM_STATUS)].sort(), ['DRAFT', 'PUBLISHED'])
    assert.deepEqual([...Object.keys(api.FAB_ORDER_STATUS)].sort(), ['CANCELLED', 'COMPLETED', 'DRAFT', 'ORDERED'])
    assert.deepEqual([...Object.keys(api.SERIAL_RULE_MODE)].sort(), ['LIST', 'RANGE'])
    assert.deepEqual([...Object.keys(api.BATCH_STATUS)], ['RECORDED'])
    assert.equal(api.isBomImmutable('PUBLISHED'), true)
    assert.equal(api.isBomImmutable('DRAFT'), false)
    assert.equal(api.isOrderTerminal('COMPLETED'), true)
    assert.equal(api.isOrderTerminal('CANCELLED'), true)
    assert.equal(api.isOrderTerminal('ORDERED'), false)
    assert.equal(api.bomStatusMeta('PUBLISHED').label, '已发布')
    assert.equal(api.fabOrderStatusMeta('ORDERED').label, '已确认')
    assert.equal(api.batchStatusMeta('RECORDED').label, '已登记')
  })

  await test('剩余可登记数量', () => {
    assert.equal(api.remainingQuantity({ quantity: 4, producedQuantity: 1 }), 3)
    assert.equal(api.remainingQuantity({ quantity: 2, producedQuantity: 2 }), 0)
    assert.equal(api.remainingQuantity(null), 0)
  })

  await test('错误 reason 全集（契约 §5）', () => {
    const r = api.FAB_REASON
    for (const key of ['INVALID_PARAMETER', 'UNAUTHORIZED', 'FORBIDDEN', 'NOT_FOUND', 'STALE_VERSION', 'KEY_REUSED',
      'DUPLICATE', 'SERIAL_CONFLICT', 'IMMUTABLE', 'VERSION_UNAVAILABLE', 'QUANTITY_EXCEEDED']) {
      assert.equal(r[key], key)
    }
  })

  await test('权限矩阵：MEMBER/OBSERVER 只读，MAINTAINER 可建草稿不可决策', () => {
    globalThis.__W51_ROLES = ['MEMBER']
    assert.equal(api.canReadFabrication('MEMBER'), true)
    assert.equal(api.canDraftFabrication('MEMBER'), false)
    assert.equal(api.canDecideFabrication('MEMBER'), false)
    assert.equal(api.canReadFabrication('OBSERVER'), true)
    assert.equal(api.canDraftFabrication('OBSERVER'), false)

    assert.equal(api.canDraftFabrication('MAINTAINER'), true)
    assert.equal(api.canDecideFabrication('MAINTAINER'), false)

    assert.equal(api.canDraftFabrication('OWNER'), true)
    assert.equal(api.canDecideFabrication('OWNER'), true)

    assert.equal(api.canReadFabrication(''), false)

    globalThis.__W51_ROLES = ['SYSTEM_ADMIN']
    assert.equal(api.canDecideFabrication(''), true)
    globalThis.__W51_ROLES = ['MEMBER']
  })

  await test('BOM：列表/详情/建单/发布 URL 与请求头', async () => {
    await api.listBoms(7, 21, 31)
    assert.equal(lastCall().method, 'GET')
    assert.equal(lastCall().url, `${V}/boms`)

    await api.getBom(7, 21, 31, 41)
    assert.equal(lastCall().url, `${V}/boms/41`)

    await api.createBom(7, 21, 31, { bomVersion: 'B1', lines: [{ componentId: 11, quantity: 2, unit: '个' }] }, 'k-bom')
    let c = lastCall()
    assert.equal(c.method, 'POST')
    assert.equal(c.url, `${V}/boms`)
    assert.equal(c.config.headers['Idempotency-Key'], 'k-bom')
    assert.equal(c.config.headers['If-Match'], undefined)

    await api.publishBom(7, 21, 31, 41, 'k-pub', 0)
    c = lastCall()
    assert.equal(c.url, `${V}/boms/41/publish`)
    assert.equal(c.config.headers['If-Match'], '"0"')
  })

  await test('打板单：URL、If-Match 与 body', async () => {
    await api.createFabricationOrder(7, 21, 31, {
      orderNo: 'F1', bomId: 41, fabricatedAt: '2026-12-21T09:00:00+08:00', supplier: '甲厂', quantity: 2, attachmentIds: [61]
    }, 'k-order')
    let c = lastCall()
    assert.equal(c.method, 'POST')
    assert.equal(c.url, `${V}/fabrication-orders`)
    assert.equal(c.config.headers['Idempotency-Key'], 'k-order')

    await api.confirmFabricationOrder(7, 21, 31, 71, 'k-confirm', 0)
    c = lastCall()
    assert.equal(c.url, `${V}/fabrication-orders/71/confirm`)
    assert.equal(c.config.headers['If-Match'], '"0"')

    await api.cancelFabricationOrder(7, 21, 31, 71, 'k-cancel', 0)
    c = lastCall()
    assert.equal(c.url, `${V}/fabrication-orders/71/cancel`)
    assert.equal(c.config.headers['If-Match'], '"0"')
  })

  await test('批次：登记携带 ruleVersion 与订单 If-Match', async () => {
    await api.registerBatch(7, 21, 31, 71, { batchNo: 'P1', quantity: 2, start: 8, ruleVersion: 0 }, 'k-batch', 1)
    const c = lastCall()
    assert.equal(c.method, 'POST')
    assert.equal(c.url, `${V}/fabrication-orders/71/batches`)
    assert.equal(c.config.headers['Idempotency-Key'], 'k-batch')
    assert.equal(c.config.headers['If-Match'], '"1"')
    assert.equal(c.data.ruleVersion, 0)
    assert.equal(c.data.start, 8)
  })

  await test('序列化规则：首次 If-None-Match:*，其后 If-Match', async () => {
    await api.getSerialRule(7, 21, 31)
    assert.equal(lastCall().url, `${V}/serial-rule`)

    await api.saveSerialRule(7, 21, 31, { prefix: 'USN-', digits: 4, mode: 'RANGE' }, 'k-rule', { ifNoneMatch: '*' })
    let c = lastCall()
    assert.equal(c.method, 'PUT')
    assert.equal(c.url, `${V}/serial-rule`)
    assert.equal(c.config.headers['If-None-Match'], '*')
    assert.equal(c.config.headers['If-Match'], undefined)

    await api.saveSerialRule(7, 21, 31, { prefix: 'USN-', digits: 4, mode: 'LIST' }, 'k-rule2', { ifMatch: 1 })
    c = lastCall()
    assert.equal(c.config.headers['If-Match'], '"1"')
    assert.equal(c.config.headers['If-None-Match'], undefined)
  })

  await test('RANGE 预览：补零与连续取值', () => {
    const r = api.previewRangeSerials({ prefix: 'USN-', digits: 4, start: 8, quantity: 2 })
    assert.equal(r.error, '')
    assert.deepEqual(r.serials, ['USN-0008', 'USN-0009'])
  })

  await test('RANGE 预览：越界与非法前缀/起始号', () => {
    assert.match(api.previewRangeSerials({ prefix: 'USN-', digits: 4, start: 9999, quantity: 2 }).error, /越界/)
    assert.match(api.previewRangeSerials({ prefix: 'usn-', digits: 4, start: 1, quantity: 1 }).error, /前缀/)
    assert.match(api.previewRangeSerials({ prefix: 'USN-', digits: 4, start: 0, quantity: 1 }).error, /起始号/)
    assert.match(api.previewRangeSerials({ prefix: 'USN-', digits: 10, start: 1, quantity: 1 }).error, /位数/)
  })

  await test('LIST 预览：按输入顺序、去重与越界', () => {
    const ok = api.previewListSerials({ prefix: 'USN-', digits: 4, numbers: [12, 8] })
    assert.equal(ok.error, '')
    assert.deepEqual(ok.serials, ['USN-0012', 'USN-0008'])

    assert.match(api.previewListSerials({ prefix: 'USN-', digits: 4, numbers: [8, 8] }).error, /重复/)
    assert.match(api.previewListSerials({ prefix: 'USN-', digits: 4, numbers: [10000] }).error, /越界/)
  })

  await test('位数上限 maxSerialIndex', () => {
    assert.equal(api.maxSerialIndex(1), 9)
    assert.equal(api.maxSerialIndex(4), 9999)
    assert.equal(api.maxSerialIndex(9), 999999999)
  })

  await test('本地时间转 RFC3339 带偏移；UTC 展示为本地', () => {
    const rfc = api.localInputToRfc3339('2026-12-21T09:00:00')
    assert.match(rfc, /^2026-12-21T09:00:00[+-]\d{2}:\d{2}$/)
    assert.equal(api.formatLocalTime('not-a-date'), '--')
    assert.match(api.localTimezoneOffsetLabel(new Date()), /^UTC[+-]\d{2}:\d{2}$/)
  })
}

run()
  .then(() => {
    cleanup()
    process.stdout.write(`\n结果：${pass} 通过 / ${fail} 失败\n`)
    if (fail) process.exit(1)
  })
  .catch((err) => {
    cleanup()
    process.stderr.write(`\n测试运行异常：${err.message}\n`)
    process.exit(1)
  })
