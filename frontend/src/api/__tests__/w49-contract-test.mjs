/**
 * W49 契约测试：自研硬件产品与版本（第 13 周 / M04-W01）
 *
 * 路线语义来源：docs/governance/ROADMAP_26_WEEKS.md 第 13 周
 *   产品「硬件产品/版本字段」、前端「产品和版本页面」、验收「项目关联硬件版本」。
 *
 * 覆盖：
 *   - 产品 3 态、版本 3 态、产品分类 5 类与元数据（路线语义）
 *   - 权限矩阵：成员项目内可读、老师/库管/管理员可维护、版本发布仅老师/管理员
 *   - loading / empty / error / permission / conflict / immutable 状态注入
 *   - 产品创建/编辑/版本创建/编辑/发布/废弃全链路、版本号重复、不可变约束
 *   - 幂等重放与同 key 换请求冲突
 *   - 页面 / 路由 / 侧栏静态检查与 mock 默认关闭
 *
 * 运行：npm run test:w49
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
  const file = path.join(here, `.tmp-w49-stub-${name}-${Date.now()}-${Math.random().toString(36).slice(2)}.mjs`)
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
  get userInfo() { return { id: globalThis.__W49_USER_ID ?? 2, name: '测试用户' } }
}
export const currentRoles = () => globalThis.__W49_ROLES || ['MEMBER']`)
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
  const tmpPath = path.join(here, `.tmp-w49-${Date.now()}-${Math.random().toString(36).slice(2)}.mjs`)
  writeFileSync(tmpPath, code)
  tmpFiles.push(tmpPath)
  return pathToFileURL(tmpPath).href
}

async function loadApi() {
  return import(await loadModule('../hardwareProduct.js'))
}

function cleanup() {
  for (const file of tmpFiles) {
    try { rmSync(file, { force: true }) } catch { /* 忽略清理失败 */ }
  }
}

globalThis.__W49_USER_ID = 2
globalThis.__W49_ROLES = ['MEMBER']

function setUser(id, roles) {
  globalThis.__W49_USER_ID = id
  globalThis.__W49_ROLES = roles
}

function setScenario(state) {
  globalThis.window = { location: { search: state ? `?mockState=${state}` : '' } }
}

let keySeq = 0
function newKey(prefix = 'w49') {
  keySeq += 1
  return `w49-${prefix}-${Date.now().toString(36)}-${keySeq}`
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

const run = async () => {
  const api = await loadApi()

  await group('枚举、元数据与不可变判定', async () => {
    await test('产品 3 态、版本 3 态、产品分类 5 类', () => {
      assert.deepEqual(Object.keys(api.PRODUCT_STATUS).sort(), ['ACTIVE', 'DRAFT', 'RETIRED'])
      assert.deepEqual(Object.keys(api.VERSION_STATUS).sort(), ['DEPRECATED', 'DRAFT', 'PUBLISHED'])
      assert.deepEqual(Object.keys(api.PRODUCT_CATEGORY).sort(), [
        'EDGE_TERMINAL', 'GATEWAY', 'OTHER', 'POWER_MONITOR', 'SENSOR_NODE'
      ])
    })

    await test('状态标签与终态/不可变判定', () => {
      assert.equal(api.productStatusMeta('ACTIVE').label, '在售')
      assert.equal(api.versionStatusMeta('DRAFT').label, '草稿')
      assert.equal(api.productCategoryMeta('POWER_MONITOR').label, '功耗监测板')
      assert.equal(api.isImmutableVersion('PUBLISHED'), true)
      assert.equal(api.isImmutableVersion('DEPRECATED'), true)
      assert.equal(api.isImmutableVersion('DRAFT'), false)
    })
  })

  await group('权限矩阵', async () => {
    await test('成员可访问硬件、不可维护；老师/库管可维护', () => {
      setUser(2, ['MEMBER'])
      assert.equal(api.canAccessHardware(), true)
      assert.equal(api.canManageHardware(), false)
      assert.equal(api.canPublishVersion(), false)
      setUser(3, ['TEACHER'])
      assert.equal(api.canManageHardware(), true)
      assert.equal(api.canPublishVersion(), true)
      setUser(4, ['STOCK_KEEPER'])
      assert.equal(api.canManageHardware(), true)
      assert.equal(api.canPublishVersion(), false)
    })

    await test('无关成员只能看到公共产品，项目内产品对其隐藏为 404', async () => {
      setUser(5, ['MEMBER'])
      const page = await api.listHardwareProducts({ pageSize: 100 })
      assert.ok(page.items.every((item) => item.projectId == null), '无关成员不应看到项目内产品')
      const error = await rejected(api.getHardwareProduct(90001))
      assertReason(error, 404, 'HARDWARE_PRODUCT_NOT_FOUND')
    })

    await test('成员创建产品被拒绝 403', async () => {
      setUser(2, ['MEMBER'])
      const error = await rejected(api.createHardwareProduct({
        productCode: 'HW-NO', name: '非法产品'
      }, newKey('member-create')))
      assertReason(error, 403, 'HARDWARE_OPERATION_DENIED')
    })
  })

  await group('UI 状态：empty / error / permission / loading / conflict', async () => {
    await test('empty 返回 items=[] 与 total=0', async () => {
      setScenario('empty')
      setUser(2, ['MEMBER'])
      const page = await api.listHardwareProducts({})
      assert.deepEqual(page.items, [])
      assert.equal(page.total, 0)
      setScenario(null)
    })

    await test('error 返回 500', async () => {
      setScenario('error')
      const error = await rejected(api.listHardwareProducts({}))
      assertReason(error, 500, 'INTERNAL_ERROR')
      setScenario(null)
    })

    await test('permission 列表 403、详情隐藏为 404', async () => {
      setScenario('permission')
      const listError = await rejected(api.listHardwareProducts({}))
      assertReason(listError, 403, 'HARDWARE_OPERATION_DENIED')
      const detailError = await rejected(api.getHardwareProduct(90001))
      assertReason(detailError, 404, 'HARDWARE_PRODUCT_NOT_FOUND')
      setScenario(null)
    })

    await test('loading 延迟后返回空页不抛错', async () => {
      setScenario('loading')
      const page = await api.listHardwareProducts({})
      assert.equal(page.total, 0)
      setScenario(null)
    })

    await test('conflict 写命令返回 VERSION_CONFLICT', async () => {
      setScenario('conflict')
      setUser(4, ['STOCK_KEEPER'])
      const error = await rejected(api.createHardwareProduct({
        productCode: 'HW-CF', name: '冲突产品'
      }, newKey('conflict')))
      assertReason(error, 409, 'VERSION_CONFLICT')
      setScenario(null)
    })
  })

  await group('产品与版本全链路', async () => {
    let productId = null
    let versionId = null

    await test('库管创建产品：编码生成、初始 DRAFT', async () => {
      setUser(4, ['STOCK_KEEPER'])
      const product = await api.createHardwareProduct({
        productCode: 'HW-TEST', name: '契约测试产品', category: 'SENSOR_NODE', projectId: 10
      }, newKey('create-product'))
      productId = product.id
      assert.equal(product.status, 'DRAFT')
      assert.equal(product.projectId, 10)
      assert.equal(product.version, 1)
    })

    await test('重复产品编码返回 409', async () => {
      setUser(4, ['STOCK_KEEPER'])
      const error = await rejected(api.createHardwareProduct({
        productCode: 'HW-TEST', name: '再次创建'
      }, newKey('dup-code')))
      assertReason(error, 409, 'HARDWARE_PRODUCT_CODE_DUPLICATE')
    })

    await test('编辑产品陈旧版本返回 VERSION_CONFLICT', async () => {
      setUser(4, ['STOCK_KEEPER'])
      const error = await rejected(api.updateHardwareProduct(productId, { productVersion: 99, name: '改名' }, newKey('stale')))
      assertReason(error, 409, 'VERSION_CONFLICT')
      assert.equal(error.data.currentVersion, 1)
    })

    await test('编辑产品成功且 version +1', async () => {
      setUser(4, ['STOCK_KEEPER'])
      const product = await api.updateHardwareProduct(productId, { productVersion: 1, name: '契约测试产品（改名）' }, newKey('update'))
      assert.equal(product.name, '契约测试产品（改名）')
      assert.equal(product.version, 2)
    })

    await test('创建版本草稿成功', async () => {
      setUser(4, ['STOCK_KEEPER'])
      const version = await api.createHardwareVersion({ productId, versionNo: 'v0.1', releaseNote: '草稿' }, newKey('create-ver'))
      versionId = version.id
      assert.equal(version.status, 'DRAFT')
      assert.equal(version.productId, productId)
    })

    await test('同产品版本号重复返回 409', async () => {
      setUser(4, ['STOCK_KEEPER'])
      const error = await rejected(api.createHardwareVersion({ productId, versionNo: 'v0.1' }, newKey('dup-ver')))
      assertReason(error, 409, 'HARDWARE_VERSION_NO_DUPLICATE')
    })

    await test('库管发布版本被拒绝 403', async () => {
      setUser(4, ['STOCK_KEEPER'])
      const error = await rejected(api.publishHardwareVersion(versionId, { version: 1 }, newKey('pub-deny')))
      assertReason(error, 403, 'HARDWARE_VERSION_PUBLISH_DENIED')
    })

    await test('老师发布草稿版本：状态 PUBLISHED 并回写版本', async () => {
      setUser(3, ['TEACHER'])
      const version = await api.publishHardwareVersion(versionId, { version: 1 }, newKey('pub'))
      assert.equal(version.status, 'PUBLISHED')
      assert.ok(version.publishedAt)
      assert.equal(version.version, 2)
    })

    await test('已发布版本再编辑返回 HARDWARE_VERSION_IMMUTABLE', async () => {
      setUser(4, ['STOCK_KEEPER'])
      const error = await rejected(api.updateHardwareVersion(versionId, { version: 2, releaseNote: '改已发布' }, newKey('immutable')))
      assertReason(error, 409, 'HARDWARE_VERSION_IMMUTABLE')
    })

    await test('老师废弃已发布版本：状态 DEPRECATED', async () => {
      setUser(3, ['TEACHER'])
      const version = await api.deprecateHardwareVersion(versionId, { version: 2 }, newKey('dep'))
      assert.equal(version.status, 'DEPRECATED')
      assert.ok(version.deprecatedAt)
    })

    await test('草稿版本列表可按产品过滤', async () => {
      setUser(2, ['MEMBER'])
      const list = await api.listHardwareVersions({ productId: 90001, pageSize: 50 })
      assert.ok(list.items.every((item) => item.productId === 90001))
    })
  })

  await group('幂等重放', async () => {
    await test('同 key 同摘要精确重放，同 key 换请求冲突', async () => {
      setUser(4, ['STOCK_KEEPER'])
      const key = newKey('idem')
      const payload = { productCode: 'HW-IDEM', name: '幂等产品' }
      const first = await api.createHardwareProduct(payload, key)
      const replay = await api.createHardwareProduct(payload, key)
      assert.equal(replay.id, first.id, '同 key 同摘要必须精确重放')
      const conflict = await rejected(api.createHardwareProduct({ ...payload, name: '改名' }, key))
      assertReason(conflict, 409, 'IDEMPOTENCY_KEY_REUSED')
    })
  })

  await group('页面、路由、侧栏与 mock 默认关闭（静态）', async () => {
    await test('五个硬件页面存在', () => {
      const files = [
        'src/views/hardware/HardwareProductList.vue',
        'src/views/hardware/HardwareProductDetail.vue',
        'src/views/hardware/HardwareProductEditor.vue',
        'src/views/hardware/HardwareVersionDetail.vue',
        'src/views/hardware/HardwareVersionEditor.vue'
      ]
      for (const file of files) {
        assert.ok(existsSync(path.join(frontendRoot, file)), `缺少文件 ${file}`)
      }
    })

    await test('路由注册硬件产品与版本路径', () => {
      const source = readFileSync(path.join(frontendRoot, 'src/router/index.js'), 'utf8')
      for (const fragment of [
        "path: 'hardware/products'",
        "path: 'hardware/products/new'",
        "path: 'hardware/products/:id'",
        "path: 'hardware/products/:productId/versions/new'",
        "path: 'hardware/versions/:id'"
      ]) {
        assert.ok(source.includes(fragment), `路由缺少 ${fragment}`)
      }
      assert.ok(source.includes('HardwareProductList') && source.includes('HardwareVersionEditor'))
    })

    await test('侧栏注册自研硬件分组', () => {
      const source = readFileSync(path.join(frontendRoot, 'src/layout/Index.vue'), 'utf8')
      assert.ok(source.includes('自研硬件'))
      assert.ok(source.includes("index: '/hardware/products'"))
    })

    await test('mock 默认关闭且仅在显式开关时启用', () => {
      const source = readFileSync(path.join(frontendRoot, 'src/utils/mock.js'), 'utf8')
      assert.ok(source.includes('__USN_MOCK__'))
      assert.ok(source.includes('VITE_USE_MOCK'))
      const apiSource = readFileSync(path.join(frontendRoot, 'src/api/hardwareProduct.js'), 'utf8')
      assert.ok(apiSource.includes('getMockEnabled()'))
      assert.ok(!apiSource.includes('getMockEnabled = () => true'))
    })

    await test('test:w49 已注册', () => {
      const pkg = JSON.parse(readFileSync(path.join(frontendRoot, 'package.json'), 'utf8'))
      assert.equal(pkg.scripts['test:w49'], 'node src/api/__tests__/w49-contract-test.mjs')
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
