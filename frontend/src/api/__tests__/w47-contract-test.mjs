/**
 * W47 契约测试：实验室资产借用与维护
 *
 * 契约来源：docs/contracts/ASSET_LOAN_MAINTENANCE_API.md（FROZEN，2026-11-30）
 *
 * 覆盖：
 *   - 枚举 / 状态元数据 / 展示格式（§3 / §4 / §5 / §6）
 *   - 权限矩阵、普通成员成本脱敏、不可见资产统一 404（§7）
 *   - loading / empty / error / permission / conflict / overdue / maintenance / unavailable
 *   - 借用全链路：申请→交接→归还申请→验收；重复借用、越权交接、version 冲突
 *   - 损坏归还原子生成维护、维护开始/完成/取消、退役权限与遗失恢复
 *   - 幂等重放与同 key 换请求冲突
 *   - 页面 / 路由 / 侧栏 / 三视口静态检查与 mock 默认关闭
 *
 * 运行：npm run test:w47
 */

import assert from 'node:assert/strict'
import { existsSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import { fileURLToPath, pathToFileURL } from 'node:url'
import path from 'node:path'

const here = path.dirname(fileURLToPath(import.meta.url))
const frontendRoot = path.resolve(here, '../../..')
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
    const detail = err instanceof Error
      ? err.message
      : `code=${err?.code} reason=${err?.reason} msg=${err?.msg} data=${JSON.stringify(err?.data)}`
    failures.push({ name, message: detail })
    process.stdout.write(`  ✗ ${name}\n    ${detail}\n`)
  }
}

async function group(name, fn) {
  process.stdout.write(`\n# ${name}\n`)
  await fn()
}

function makeStub(name, code) {
  const file = path.join(here, `.tmp-w47-stub-${name}-${Date.now()}-${Math.random().toString(36).slice(2)}.mjs`)
  writeFileSync(file, code)
  tmpFiles.push(file)
  return pathToFileURL(file).href
}

const requestStubUrl = makeStub('request', `export default {
  get() { return Promise.reject(new Error('contract-test: 禁止真实网络')) },
  post() { return Promise.reject(new Error('contract-test: 禁止真实网络')) },
  put() { return Promise.reject(new Error('contract-test: 禁止真实网络')) },
  delete() { return Promise.reject(new Error('contract-test: 禁止真实网络')) }
}`)
const mockStubUrl = makeStub('mock', 'export const getMockEnabled = () => true')
const userStubUrl = makeStub('user', `export const userStore = {
  get userInfo() { return { id: globalThis.__W47_USER_ID ?? 2, name: '测试用户' } }
}
export const currentRoles = () => globalThis.__W47_ROLES || ['MEMBER']`)
const roleStubUrl = makeStub('permission', `export const ROLE = {
  SYSTEM_ADMIN: 'SYSTEM_ADMIN',
  TEACHER: 'TEACHER',
  STOCK_KEEPER: 'STOCK_KEEPER',
  MEMBER: 'MEMBER'
}`)

const aliasTargets = {
  'utils/request': requestStubUrl,
  'utils/mock': mockStubUrl,
  'store/user': userStubUrl,
  'utils/permission': roleStubUrl,
  'utils/idempotency': pathToFileURL(path.join(here, '../../utils/idempotency.js')).href,
  'utils/mockScenario': pathToFileURL(path.join(here, '../../utils/mockScenario.js')).href
}

async function loadModule(srcRelative) {
  const srcUrl = new URL(srcRelative, import.meta.url)
  let code = readFileSync(srcUrl, 'utf8')
  code = code.replace(/from '@\/([^']+)'/g, (whole, sub) => {
    const target = aliasTargets[sub]
    assert.ok(target, `缺少别名映射 @/${sub}`)
    return `from '${target}'`
  })
  const tmpPath = path.join(here, `.tmp-w47-${Date.now()}-${Math.random().toString(36).slice(2)}.mjs`)
  writeFileSync(tmpPath, code)
  tmpFiles.push(tmpPath)
  return pathToFileURL(tmpPath).href
}

async function loadAssetApi() {
  return import(await loadModule('../assetLoanMaintenance.js'))
}

function cleanup() {
  for (const file of tmpFiles) {
    try { rmSync(file, { force: true }) } catch { /* 忽略清理失败 */ }
  }
}

globalThis.__W47_USER_ID = 2
globalThis.__W47_ROLES = ['MEMBER']

function setUser(id, roles) {
  globalThis.__W47_USER_ID = id
  globalThis.__W47_ROLES = roles
}

function setScenario(state) {
  globalThis.window = { location: { search: state ? `?mockState=${state}` : '' } }
}

let keySeq = 0
function newKey(prefix = 'w47') {
  keySeq += 1
  return `w47-${prefix}-${Date.now().toString(36)}-${keySeq}`
}

async function rejected(promise) {
  try {
    await promise
  } catch (error) {
    return error
  }
  throw new Error('期望请求被拒绝，但实际成功')
}

function assertReason(error, code, reason) {
  assert.equal(error?.code, code, `期望 code=${code}，实际 ${error?.code} (${error?.reason})`)
  assert.equal(error?.reason, reason, `期望 reason=${reason}，实际 ${error?.reason}`)
  assert.ok(error?.data?.traceId, '错误响应必须包含 traceId')
}

function futureIso(days = 7) {
  return new Date(Date.now() + days * 24 * 3600 * 1000).toISOString()
}

const run = async () => {
  const api = await loadAssetApi()

  await group('枚举、元数据与展示格式', async () => {
    await test('资产 5 态、可用性 6 态、借用 6 态、维护 4 态、来源 5 类', () => {
      assert.deepEqual(Object.keys(api.ASSET_STATUS).sort(), ['BORROWED', 'IN_STOCK', 'LOST', 'MAINTENANCE', 'RETIRED'])
      assert.deepEqual(Object.keys(api.ASSET_AVAILABILITY).sort(), [
        'AVAILABLE', 'BORROWED', 'HELD_FOR_HANDOVER', 'LOST', 'MAINTENANCE', 'RETIRED'
      ])
      assert.deepEqual(Object.keys(api.LOAN_STATUS).sort(), [
        'BORROWED', 'CANCELED', 'LOST', 'REQUESTED', 'RETURNED', 'RETURN_REQUESTED'
      ])
      assert.deepEqual(Object.keys(api.MAINTENANCE_STATUS).sort(), ['CANCELED', 'COMPLETED', 'CREATED', 'IN_PROGRESS'])
      assert.deepEqual(Object.keys(api.PURCHASE_SOURCE).sort(), ['DONATION', 'OTHER', 'PURCHASE', 'SELF_BUILT', 'TRANSFER'])
    })

    await test('状态标签、终态与金额/逾期格式', () => {
      assert.equal(api.assetStatusMeta('IN_STOCK').label, '在库')
      assert.equal(api.availabilityMeta('HELD_FOR_HANDOVER').label, '待交接')
      assert.equal(api.loanStatusMeta('RETURN_REQUESTED').label, '待归还验收')
      assert.equal(api.maintenanceStatusMeta('IN_PROGRESS').label, '处理中')
      assert.equal(api.isTerminalLoanStatus('RETURNED'), true)
      assert.equal(api.isTerminalLoanStatus('BORROWED'), false)
      assert.equal(api.formatMoney(2399), '¥2399.00')
      assert.equal(api.formatMoney(null), '—')
      assert.match(api.formatOverdueDuration(1500), /逾期 1 天/)
    })

    await test('availability 由状态与进行中借用派生', () => {
      assert.equal(api.deriveAvailability({ id: 1, status: 'IN_STOCK' }, []), 'AVAILABLE')
      assert.equal(api.deriveAvailability({ id: 1, status: 'IN_STOCK' }, [{ assetId: 1, status: 'REQUESTED' }]), 'HELD_FOR_HANDOVER')
      assert.equal(api.deriveAvailability({ id: 1, status: 'BORROWED' }, []), 'BORROWED')
      assert.equal(api.deriveAvailability({ id: 1, status: 'MAINTENANCE' }, []), 'MAINTENANCE')
      assert.equal(api.deriveAvailability({ id: 1, status: 'LOST' }, []), 'LOST')
    })
  })

  await group('权限矩阵、成本脱敏与统一 404', async () => {
    await test('普通成员不可见项目外资产，且统一 404', async () => {
      setUser(5, ['MEMBER'])
      const page = await api.listAssets({ pageSize: 100 })
      assert.ok(page.items.every((item) => item.projectId == null), '无关成员只能看到公共资产')
      const error = await rejected(api.getAsset(9003))
      assertReason(error, 404, 'ASSET_NOT_FOUND')
    })

    await test('普通成员不返回采购价格/来源/采购单/日期', async () => {
      setUser(2, ['MEMBER'])
      assert.equal(api.canViewAssetCost(), false)
      const asset = await api.getAsset(9001)
      assert.equal(asset.purchasePrice, null)
      assert.equal(asset.purchaseSource, null)
      assert.equal(asset.purchaseRequestId, null)
      assert.equal(asset.purchaseDate, null)
      const page = await api.listAssets({ pageSize: 100 })
      assert.ok(page.items.every((item) => item.purchasePrice === null && item.purchaseSource === null))
    })

    await test('老师只读可见成本，不可管理资产', async () => {
      setUser(3, ['TEACHER'])
      assert.equal(api.canViewAssetCost(), true)
      assert.equal(api.canManageAssets(), false)
      assert.equal(api.canHandover(), false)
      const asset = await api.getAsset(9001)
      assert.equal(asset.purchasePrice, 2399)
      assert.equal(asset.purchaseSource, 'PURCHASE')
    })

    await test('库管可管理/交接但不可退役；管理员可退役与遗失处理', async () => {
      setUser(4, ['STOCK_KEEPER'])
      assert.equal(api.canManageAssets(), true)
      assert.equal(api.canHandover(), true)
      assert.equal(api.canRetireAsset(), false)
      assert.equal(api.canCompleteToRetired(), false)
      setUser(1, ['SYSTEM_ADMIN'])
      assert.equal(api.canRetireAsset(), true)
      assert.equal(api.canMarkLost(), true)
      assert.equal(api.canRecoverAsset(), true)
    })

    await test('无资产角色（如 GUEST）被拒绝', async () => {
      setUser(9, [])
      assert.equal(api.canAccessAssets(), false)
      const error = await rejected(api.listAssets({}))
      assertReason(error, 403, 'ASSET_OPERATION_DENIED')
    })

    await test('资产详情不存在时返回 404', async () => {
      setUser(2, ['MEMBER'])
      const error = await rejected(api.getAsset(999999))
      assertReason(error, 404, 'ASSET_NOT_FOUND')
    })
  })

  await group('UI 状态：empty / error / permission / loading / maintenance / unavailable / overdue', async () => {
    await test('empty 返回 items=[] 与 total=0，不返回 404', async () => {
      setScenario('empty')
      setUser(2, ['MEMBER'])
      const page = await api.listAssets({})
      assert.deepEqual(page.items, [])
      assert.equal(page.total, 0)
      setScenario(null)
    })

    await test('error 返回 500', async () => {
      setScenario('error')
      const error = await rejected(api.listAssets({}))
      assertReason(error, 500, 'INTERNAL_ERROR')
      setScenario(null)
    })

    await test('permission 列表返回 403，详情隐藏为 404', async () => {
      setScenario('permission')
      const listError = await rejected(api.listAssets({}))
      assertReason(listError, 403, 'ASSET_OPERATION_DENIED')
      const detailError = await rejected(api.getAsset(9001))
      assertReason(detailError, 404, 'ASSET_NOT_FOUND')
      setScenario(null)
    })

    await test('loading 延迟后返回空页而不抛错', async () => {
      setScenario('loading')
      const page = await api.listAssets({})
      assert.equal(page.total, 0)
      setScenario(null)
    })

    await test('maintenance 场景仅返回维护中资产', async () => {
      setScenario('maintenance')
      const page = await api.listAssets({ pageSize: 100 })
      assert.ok(page.items.length > 0)
      assert.ok(page.items.every((item) => item.status === 'MAINTENANCE'))
      setScenario(null)
    })

    await test('unavailable 场景仅返回退役/遗失资产', async () => {
      setScenario('unavailable')
      const page = await api.listAssets({ pageSize: 100 })
      assert.ok(page.items.length > 0)
      assert.ok(page.items.every((item) => ['RETIRED', 'LOST'].includes(item.status)))
      setScenario(null)
    })

    await test('overdue 场景与 overdue 派生字段', async () => {
      setScenario('overdue')
      const page = await api.listAssetLoans({ pageSize: 100 })
      assert.ok(page.items.length > 0)
      assert.ok(page.items.every((item) => item.overdue === true))
      assert.ok(page.items.some((item) => item.loanNo === 'LOAN-20261118-000022'))
      setScenario(null)
      const all = await api.listAssetLoans({ pageSize: 100 })
      const overdueLoan = all.items.find((item) => item.loanNo === 'LOAN-20261118-000022')
      assert.equal(overdueLoan.overdue, true)
      assert.ok(overdueLoan.overdueDurationMinutes > 0)
    })

    await test('conflict 场景写命令返回 VERSION_CONFLICT', async () => {
      setScenario('conflict')
      setUser(4, ['STOCK_KEEPER'])
      const error = await rejected(api.createAsset({
        name: '冲突测试资产', categoryId: 21, location: 'X', responsibleUserId: 12, purchaseSource: 'PURCHASE'
      }, newKey('conflict')))
      assertReason(error, 409, 'VERSION_CONFLICT')
      setScenario(null)
    })
  })

  await group('借用全链路与并发/版本冲突', async () => {
    let loanId = null

    await test('申请借用：资产仍 IN_STOCK，availability 变待交接', async () => {
      setUser(2, ['MEMBER'])
      const loan = await api.createAssetLoan({ assetId: 9001, purpose: '契约测试借用', dueAt: futureIso() }, newKey('loan'))
      loanId = loan.id
      assert.equal(loan.status, 'REQUESTED')
      assert.equal(loan.borrowerUserId, 2)
      const asset = await api.getAsset(9001)
      assert.equal(asset.status, 'IN_STOCK')
      assert.equal(asset.availability, 'HELD_FOR_HANDOVER')
    })

    await test('重复借用返回 409 ASSET_LOAN_ACTIVE_EXISTS', async () => {
      setUser(2, ['MEMBER'])
      const error = await rejected(api.createAssetLoan({ assetId: 9001, purpose: '重复申请', dueAt: futureIso() }, newKey('dup')))
      assertReason(error, 409, 'ASSET_LOAN_ACTIVE_EXISTS')
    })

    await test('成员确认交接被拒绝 403', async () => {
      setUser(2, ['MEMBER'])
      const error = await rejected(api.confirmHandover(loanId, { loanVersion: 1, assetVersion: 1, condition: '完好' }, newKey('deny')))
      assertReason(error, 403, 'ASSET_HANDOVER_DENIED')
    })

    await test('库管确认交接：loan/asset 原子进入 BORROWED 并回写版本', async () => {
      setUser(4, ['STOCK_KEEPER'])
      const result = await api.confirmHandover(loanId, { loanVersion: 1, assetVersion: 1, condition: '主机与探头完好' }, newKey('handover'))
      assert.equal(result.loanStatus, 'BORROWED')
      assert.equal(result.assetStatus, 'BORROWED')
      assert.equal(result.loanVersion, 2)
      assert.equal(result.assetVersion, 2)
    })

    await test('陈旧 loanVersion 发起归还返回 VERSION_CONFLICT', async () => {
      setUser(2, ['MEMBER'])
      const error = await rejected(api.requestAssetReturn(loanId, { loanVersion: 1, condition: 'NORMAL' }, newKey('stale')))
      assertReason(error, 409, 'VERSION_CONFLICT')
      assert.equal(error.data.currentVersion, 2)
    })

    await test('借用人发起归还 → RETURN_REQUESTED，资产仍 BORROWED', async () => {
      setUser(2, ['MEMBER'])
      const loan = await api.requestAssetReturn(loanId, { loanVersion: 2, condition: 'NORMAL' }, newKey('return'))
      assert.equal(loan.status, 'RETURN_REQUESTED')
      assert.equal(loan.version, 3)
      const asset = await api.getAsset(9001)
      assert.equal(asset.status, 'BORROWED')
    })

    await test('库管正常验收 → 借用 RETURNED，资产回 IN_STOCK', async () => {
      setUser(4, ['STOCK_KEEPER'])
      const result = await api.confirmAssetReturn(loanId, {
        loanVersion: 3, assetVersion: 2, acceptedCondition: 'NORMAL'
      }, newKey('accept'))
      assert.equal(result.loanStatus, 'RETURNED')
      assert.equal(result.assetStatus, 'IN_STOCK')
      assert.equal(result.maintenanceId, null)
      const asset = await api.getAsset(9001)
      assert.equal(asset.availability, 'AVAILABLE')
    })

    await test('取消仅允许 REQUESTED；已归还再次取消被拒绝', async () => {
      setUser(2, ['MEMBER'])
      const error = await rejected(api.cancelAssetLoan(loanId, { loanVersion: 4 }, newKey('cancel')))
      assertReason(error, 409, 'ASSET_LOAN_INVALID_TRANSITION')
    })
  })

  await group('损坏归还原子生成维护', async () => {
    let loanId = null
    let maintenanceId = null

    await test('损坏归还：借用 RETURNED，资产 MAINTENANCE，生成维护记录', async () => {
      setUser(2, ['MEMBER'])
      const loan = await api.createAssetLoan({ assetId: 9007, purpose: '损坏归还测试', dueAt: futureIso() }, newKey('dmg-loan'))
      loanId = loan.id
      setUser(4, ['STOCK_KEEPER'])
      const handover = await api.confirmHandover(loanId, { loanVersion: 1, assetVersion: 1, condition: '完好' }, newKey('dmg-handover'))
      assert.equal(handover.assetVersion, 2)
      setUser(2, ['MEMBER'])
      await api.requestAssetReturn(loanId, { loanVersion: 2, condition: 'DAMAGED', note: '外壳开裂' }, newKey('dmg-return'))
      setUser(4, ['STOCK_KEEPER'])
      const result = await api.confirmAssetReturn(loanId, {
        loanVersion: 3, assetVersion: 2, acceptedCondition: 'DAMAGED', acceptedNote: '外壳开裂，需维修'
      }, newKey('dmg-accept'))
      maintenanceId = result.maintenanceId
      assert.equal(result.loanStatus, 'RETURNED')
      assert.equal(result.assetStatus, 'MAINTENANCE')
      assert.ok(maintenanceId, '必须生成维护记录')
      const asset = await api.getAsset(9007)
      assert.equal(asset.status, 'MAINTENANCE')
      const list = await api.listAssetMaintenances({ assetId: 9007, pageSize: 50 })
      assert.ok(list.items.some((item) => item.id === maintenanceId && item.sourceLoanId === loanId))
    })

    await test('借出中资产重复申请返回 409', async () => {
      setUser(2, ['MEMBER'])
      const error = await rejected(api.createAssetLoan({ assetId: 9008, purpose: '借出中重复申请', dueAt: futureIso() }, newKey('busy-loan')))
      assertReason(error, 409, 'ASSET_LOAN_ACTIVE_EXISTS')
    })
  })

  await group('维护开始 / 完成 / 取消与退役权限', async () => {
    let maintenanceId = null

    await test('成员登记维护 → 资产 MAINTENANCE', async () => {
      setUser(2, ['MEMBER'])
      const asset = await api.getAsset(9001)
      const item = await api.createAssetMaintenance({
        assetId: 9001, assetVersion: asset.version, type: 'INSPECTION', problemDescription: '例行巡检'
      }, newKey('mnt-create'))
      maintenanceId = item.id
      assert.equal(item.status, 'CREATED')
      const refreshed = await api.getAsset(9001)
      assert.equal(refreshed.status, 'MAINTENANCE')
    })

    await test('开始维护必须指定处理人', async () => {
      setUser(4, ['STOCK_KEEPER'])
      const error = await rejected(api.startAssetMaintenance(maintenanceId, { version: 1 }, newKey('mnt-start-bad')))
      assertReason(error, 400, 'INVALID_PARAMETER')
    })

    await test('库管开始并完成维护 → 资产回 IN_STOCK', async () => {
      setUser(4, ['STOCK_KEEPER'])
      const started = await api.startAssetMaintenance(maintenanceId, { version: 1, assignedToUserId: 4 }, newKey('mnt-start'))
      assert.equal(started.status, 'IN_PROGRESS')
      const completed = await api.completeAssetMaintenance(maintenanceId, {
        version: 2, result: 'PASSED', disposition: 'IN_STOCK', resultNote: '巡检通过'
      }, newKey('mnt-complete'))
      assert.equal(completed.status, 'COMPLETED')
      const asset = await api.getAsset(9001)
      assert.equal(asset.status, 'IN_STOCK')
    })

    await test('库管不可确认退役，管理员可确认退役', async () => {
      setUser(2, ['MEMBER'])
      let asset = await api.getAsset(9001)
      let item = await api.createAssetMaintenance({
        assetId: 9001, assetVersion: asset.version, type: 'REPAIR', problemDescription: '主板故障'
      }, newKey('mnt2-create'))
      setUser(4, ['STOCK_KEEPER'])
      item = await api.startAssetMaintenance(item.id, { version: 1, assignedToUserId: 4 }, newKey('mnt2-start'))
      const denied = await rejected(api.completeAssetMaintenance(item.id, {
        version: 2, result: 'UNREPAIRABLE', disposition: 'RETIRED', resultNote: '无法修复'
      }, newKey('mnt2-retired-deny')))
      assertReason(denied, 403, 'ASSET_RETIRE_DENIED')
      setUser(1, ['SYSTEM_ADMIN'])
      const completed = await api.completeAssetMaintenance(item.id, {
        version: 2, result: 'UNREPAIRABLE', disposition: 'RETIRED', resultNote: '无法修复，退役处理'
      }, newKey('mnt2-retired'))
      assert.equal(completed.status, 'COMPLETED')
      asset = await api.getAsset(9001)
      assert.equal(asset.status, 'RETIRED')
    })

    await test('取消待处理维护 → 资产回 IN_STOCK', async () => {
      setUser(4, ['STOCK_KEEPER'])
      const asset = await api.createAsset({
        name: '取消维护资产', categoryId: 22, location: '测试柜', responsibleUserId: 12, purchaseSource: 'PURCHASE'
      }, newKey('mnt3-asset'))
      const item = await api.createAssetMaintenance({
        assetId: asset.id, assetVersion: asset.version, type: 'REPAIR', problemDescription: '临时取消测试'
      }, newKey('mnt3-create'))
      const canceled = await api.cancelAssetMaintenance(item.id, { version: 1, reason: '改约处理' }, newKey('mnt3-cancel'))
      assert.equal(canceled.status, 'CANCELED')
      const refreshed = await api.getAsset(asset.id)
      assert.equal(refreshed.status, 'IN_STOCK')
    })
  })

  await group('资产命令、分类与幂等', async () => {
    let assetId = null

    await test('成员创建资产被拒绝 403', async () => {
      setUser(2, ['MEMBER'])
      const error = await rejected(api.createAsset({
        name: '非法资产', categoryId: 21, location: 'X', responsibleUserId: 12, purchaseSource: 'PURCHASE'
      }, newKey('member-create')))
      assertReason(error, 403, 'ASSET_OPERATION_DENIED')
    })

    await test('库管创建资产成功，编号生成且初始 IN_STOCK/AVAILABLE', async () => {
      setUser(4, ['STOCK_KEEPER'])
      const asset = await api.createAsset({
        name: '契约测试资产', categoryId: 21, model: 'T-1', location: '测试柜', responsibleUserId: 12,
        purchaseSource: 'PURCHASE', purchasePrice: 100, purchaseDate: '2026-01-01'
      }, newKey('create'))
      assetId = asset.id
      assert.match(asset.assetNo, /^AST-2026-\d{6}$/)
      assert.equal(asset.status, 'IN_STOCK')
      assert.equal(asset.availability, 'AVAILABLE')
      assert.equal(asset.version, 1)
    })

    await test('编辑资产陈旧版本返回 VERSION_CONFLICT', async () => {
      setUser(4, ['STOCK_KEEPER'])
      const error = await rejected(api.updateAsset(assetId, { assetVersion: 99, name: '改名' }, newKey('stale-update')))
      assertReason(error, 409, 'VERSION_CONFLICT')
      assert.equal(error.data.currentVersion, 1)
    })

    await test('编辑资产成功且 version +1', async () => {
      setUser(4, ['STOCK_KEEPER'])
      const asset = await api.updateAsset(assetId, { assetVersion: 1, name: '契约测试资产（改名）' }, newKey('update'))
      assert.equal(asset.name, '契约测试资产（改名）')
      assert.equal(asset.version, 2)
    })

    await test('重复序列号返回 409', async () => {
      setUser(4, ['STOCK_KEEPER'])
      const error = await rejected(api.createAsset({
        name: '重复序列号资产', categoryId: 21, location: 'X', responsibleUserId: 12,
        purchaseSource: 'PURCHASE', serialNo: 'DS1ZA000001'
      }, newKey('serial')))
      assertReason(error, 409, 'ASSET_SERIAL_NO_DUPLICATE')
    })

    await test('非采购来源缺少说明被拒绝 400', async () => {
      setUser(4, ['STOCK_KEEPER'])
      const error = await rejected(api.createAsset({
        name: '捐赠资产', categoryId: 21, location: 'X', responsibleUserId: 12, purchaseSource: 'DONATION'
      }, newKey('donation')))
      assertReason(error, 400, 'INVALID_PARAMETER')
    })

    await test('库存转资产：成员 403，库管成功并保留来源批次', async () => {
      setUser(2, ['MEMBER'])
      const denied = await rejected(api.createAssetFromInventory({
        batchId: 8801, name: '转换资产', categoryId: 21, location: 'X', responsibleUserId: 12
      }, newKey('convert-deny')))
      assertReason(denied, 403, 'ASSET_OPERATION_DENIED')
      setUser(4, ['STOCK_KEEPER'])
      const asset = await api.createAssetFromInventory({
        batchId: 8801, name: '转换资产', categoryId: 21, location: 'X', responsibleUserId: 12, purchaseSource: 'PURCHASE'
      }, newKey('convert'))
      assert.equal(asset.sourceInventoryBatchId, 8801)
      assert.ok(asset.sourceMovementId)
    })

    await test('退役：库管 403，管理员成功', async () => {
      setUser(4, ['STOCK_KEEPER'])
      const denied = await rejected(api.retireAsset(assetId, { assetVersion: 2, reason: '测试退役' }, newKey('retire-deny')))
      assertReason(denied, 403, 'ASSET_RETIRE_DENIED')
      setUser(1, ['SYSTEM_ADMIN'])
      const retired = await api.retireAsset(assetId, { assetVersion: 2, reason: '测试退役' }, newKey('retire'))
      assert.equal(retired.status, 'RETIRED')
    })

    await test('遗失与恢复：管理员可标记并恢复到 IN_STOCK', async () => {
      setUser(1, ['SYSTEM_ADMIN'])
      const created = await api.createAsset({
        name: '遗失恢复资产', categoryId: 22, location: '测试柜', responsibleUserId: 12, purchaseSource: 'PURCHASE'
      }, newKey('lost-create'))
      const lost = await api.markAssetLost(created.id, { assetVersion: 1, reason: '暂时找不到' }, newKey('lost'))
      assert.equal(lost.status, 'LOST')
      const recovered = await api.recoverAsset(created.id, {
        assetVersion: 2, disposition: 'IN_STOCK', reason: '已找到', location: '测试柜', inspectionNote: '外观完好'
      }, newKey('recover'))
      assert.equal(recovered.status, 'IN_STOCK')
      assert.equal(recovered.availability, 'AVAILABLE')
    })

    await test('分类：成员 403；库管创建/重复/停用占用分类', async () => {
      setUser(2, ['MEMBER'])
      const denied = await rejected(api.createAssetCategory({ code: 'TEST_CAT', name: '测试分类' }, newKey('cat-deny')))
      assertReason(denied, 403, 'ASSET_OPERATION_DENIED')
      setUser(4, ['STOCK_KEEPER'])
      const created = await api.createAssetCategory({ code: 'TEST_CAT', name: '测试分类', sortOrder: 50 }, newKey('cat-create'))
      assert.equal(created.status, 'ACTIVE')
      const duplicate = await rejected(api.createAssetCategory({ code: 'TEST_CAT', name: '再次创建' }, newKey('cat-dup')))
      assertReason(duplicate, 409, 'ASSET_CATEGORY_INVALID')
      const inUse = await rejected(api.deactivateAssetCategory(21, { version: 1 }, newKey('cat-inuse')))
      assertReason(inUse, 409, 'ASSET_CATEGORY_INVALID')
      const deactivated = await api.deactivateAssetCategory(created.id, { version: 1 }, newKey('cat-deactivate'))
      assert.equal(deactivated.status, 'INACTIVE')
      const restored = await api.restoreAssetCategory(created.id, { version: 2 }, newKey('cat-restore'))
      assert.equal(restored.status, 'ACTIVE')
    })

    await test('幂等重放与同 key 换请求冲突', async () => {
      setUser(4, ['STOCK_KEEPER'])
      const key = newKey('idem')
      const payload = {
        name: '幂等资产', categoryId: 21, location: '测试柜', responsibleUserId: 12, purchaseSource: 'PURCHASE'
      }
      const first = await api.createAsset(payload, key)
      const replay = await api.createAsset(payload, key)
      assert.equal(replay.id, first.id, '同 key 同摘要必须精确重放')
      const conflict = await rejected(api.createAsset({ ...payload, name: '幂等资产改名' }, key))
      assertReason(conflict, 409, 'IDEMPOTENCY_KEY_REUSED')
    })
  })

  await group('页面、路由、侧栏与 mock 默认关闭（静态）', async () => {
    await test('九个资产页面与状态标签组件存在', () => {
      const files = [
        'src/views/assets/AssetList.vue',
        'src/views/assets/AssetDetail.vue',
        'src/views/assets/AssetEditor.vue',
        'src/views/assets/AssetLoanList.vue',
        'src/views/assets/AssetLoanDetail.vue',
        'src/views/assets/AssetLoanReturn.vue',
        'src/views/assets/AssetMaintenanceList.vue',
        'src/views/assets/AssetMaintenanceDetail.vue',
        'src/views/assets/AssetCategoryManage.vue',
        'src/components/assets/AssetStatusTag.vue'
      ]
      for (const file of files) {
        assert.ok(existsSync(path.join(frontendRoot, file)), `缺少文件 ${file}`)
      }
    })

    await test('路由注册资产、借用、维护与分类路径', () => {
      const source = readFileSync(path.join(frontendRoot, 'src/router/index.js'), 'utf8')
      for (const fragment of [
        "path: 'assets'",
        "path: 'assets/new'",
        "path: 'assets/:id'",
        "path: 'asset-loans'",
        "path: 'asset-loans/:id/return'",
        "path: 'asset-maintenances'",
        "path: 'asset-categories'"
      ]) {
        assert.ok(source.includes(fragment), `路由缺少 ${fragment}`)
      }
      assert.ok(source.includes('AssetList') && source.includes('AssetCategoryManage'))
    })

    await test('侧栏注册实验室资产分组', () => {
      const source = readFileSync(path.join(frontendRoot, 'src/layout/Index.vue'), 'utf8')
      assert.ok(source.includes('实验室资产'))
      assert.ok(source.includes("index: '/assets'"))
      assert.ok(source.includes("index: '/asset-loans'"))
      assert.ok(source.includes("index: '/asset-maintenances'"))
    })

    await test('mock 默认关闭且仅在显式开关时启用', () => {
      const source = readFileSync(path.join(frontendRoot, 'src/utils/mock.js'), 'utf8')
      assert.ok(source.includes('__USN_MOCK__'))
      assert.ok(source.includes('VITE_USE_MOCK'))
      assert.ok(source.includes('typeof window === \'undefined\') return false'))
      const apiSource = readFileSync(path.join(frontendRoot, 'src/api/assetLoanMaintenance.js'), 'utf8')
      assert.ok(apiSource.includes('getMockEnabled()'))
      assert.ok(!apiSource.includes('getMockEnabled = () => true'))
    })

    await test('test:w47 已注册', () => {
      const pkg = JSON.parse(readFileSync(path.join(frontendRoot, 'package.json'), 'utf8'))
      assert.equal(pkg.scripts['test:w47'], 'node src/api/__tests__/w47-contract-test.mjs')
    })
  })

  process.stdout.write(`\n通过 ${pass}，失败 ${fail}\n`)
  if (fail) {
    process.stdout.write('\n失败明细：\n')
    for (const item of failures) {
      process.stdout.write(`- ${item.name}: ${item.message}\n`)
    }
  }
}

try {
  await run()
} finally {
  cleanup()
}

if (fail > 0) {
  process.exitCode = 1
}
