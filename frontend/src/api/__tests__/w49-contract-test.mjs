/**
 * W49 契约测试：自研硬件产品与版本 API 对齐
 *
 * 契约来源：docs/contracts/HARDWARE_PRODUCT_VERSION_API.md（FROZEN）
 *
 * 覆盖：
 *   - 产品 2 态、版本 3 态、附件 5 类枚举与元数据
 *   - 项目作用域路由、Idempotency-Key、If-Match（带双引号）
 *   - 创建/修改/归档/发布/关联/媒体端点的 URL 与头部形状
 *   - 权限矩阵（按项目角色与全局角色）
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
    const detail = err instanceof Error ? err.message : JSON.stringify(err)
    failures.push({ name, message: detail })
    process.stdout.write(`  ✗ ${name}\n    ${detail}\n`)
  }
}

function makeStub(name, code) {
  const file = path.join(here, `.tmp-w49-stub-${name}-${Date.now()}-${Math.random().toString(36).slice(2)}.mjs`)
  writeFileSync(file, code)
  tmpFiles.push(file)
  return pathToFileURL(file).href
}

const requestStubUrl = makeStub('request', `export default {
  get(url, config) { globalThis.__W49_CALLS.push({ method: 'GET', url, data: undefined, config }); return Promise.resolve({ data: {}, headers: {} }) },
  post(url, data, config) { globalThis.__W49_CALLS.push({ method: 'POST', url, data, config }); return Promise.resolve({ data: {} }) },
  patch(url, data, config) { globalThis.__W49_CALLS.push({ method: 'PATCH', url, data, config }); return Promise.resolve({ data: {} }) },
  delete(url, config) { globalThis.__W49_CALLS.push({ method: 'DELETE', url, data: undefined, config }); return Promise.resolve({ data: {} }) }
}`)

const userStubUrl = makeStub('user', `export const currentRoles = () => globalThis.__W49_ROLES || ['MEMBER']`)
const roleStubUrl = makeStub('permission', `export const ROLE = {
  SYSTEM_ADMIN: 'SYSTEM_ADMIN',
  TEACHER: 'TEACHER',
  STOCK_KEEPER: 'STOCK_KEEPER',
  MEMBER: 'MEMBER'
}`)

const aliasTargets = {
  'utils/request': requestStubUrl,
  'store/user': userStubUrl,
  'utils/permission': roleStubUrl,
  'utils/idempotency': pathToFileURL(path.join(here, '../../utils/idempotency.js')).href
}

async function loadApi() {
  const srcUrl = new URL('../hardwareProduct.js', import.meta.url)
  let code = readFileSync(srcUrl, 'utf8')
  code = code.replace(/from '@\/([^']+)'/g, (whole, sub) => {
    const target = aliasTargets[sub]
    assert.ok(target, `缺少别名映射 @/${sub}`)
    return `from '${target}'`
  })
  const tmpPath = path.join(here, `.tmp-w49-${Date.now()}-${Math.random().toString(36).slice(2)}.mjs`)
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
  return globalThis.__W49_CALLS[globalThis.__W49_CALLS.length - 1]
}

const run = async () => {
  globalThis.__W49_CALLS = []
  globalThis.__W49_ROLES = ['MEMBER']
  const api = await loadApi()

  await test('枚举与元数据符合冻结契约', () => {
    assert.deepEqual(Object.keys(api.PRODUCT_STATUS).sort(), ['ACTIVE', 'ARCHIVED'])
    assert.deepEqual(Object.keys(api.VERSION_STATUS).sort(), ['DEPRECATED', 'DRAFT', 'PUBLISHED'])
    // W51 BOM_FABRICATION_API §3/§4 扩展 GERBER/STENCIL（仅版本草稿可上传）
    assert.deepEqual(Object.keys(api.ATTACHMENT_KIND).sort(), ['FIRMWARE', 'GERBER', 'IMAGE', 'PCB', 'PLACEMENT', 'SCHEMATIC', 'STENCIL'])
    assert.equal(api.productStatusMeta('ACTIVE').label, '启用')
    assert.equal(api.versionStatusMeta('PUBLISHED').label, '已发布')
    assert.equal(api.attachmentKindMeta('PCB').label, 'PCB')
    assert.equal(api.isImmutableVersion('PUBLISHED'), true)
    assert.equal(api.isImmutableVersion('DRAFT'), false)
  })

  await test('权限矩阵：OWNER/MAINTAINER/MEMBER/OBSERVER', () => {
    assert.equal(api.canManageHardware('OWNER'), true)
    assert.equal(api.canManageHardware('MAINTAINER'), true)
    assert.equal(api.canManageHardware('MEMBER'), false)
    assert.equal(api.canDecideHardware('OWNER'), true)
    assert.equal(api.canDecideHardware('MAINTAINER'), false)
    assert.equal(api.canReadHardware('OBSERVER'), true)
    assert.equal(api.canReadHardware(null), false)
  })

  await test('产品列表与创建使用项目作用域和幂等头', async () => {
    await api.listHardwareProducts(7)
    let call = lastCall()
    assert.equal(call.method, 'GET')
    assert.equal(call.url, '/api/projects/7/hardware-products')

    await api.createHardwareProduct(7, { code: 'CTRL-1', name: '控制器', category: '控制板', ownerId: 8 }, 'k-create')
    call = lastCall()
    assert.equal(call.method, 'POST')
    assert.equal(call.url, '/api/projects/7/hardware-products')
    assert.equal(call.config.headers['Idempotency-Key'], 'k-create')
    assert.equal(call.config.headers['If-Match'], undefined)
  })

  await test('修改与归档携带 If-Match（带双引号）', async () => {
    await api.updateHardwareProduct(7, 21, { name: '控制器 v2' }, 'k-update', 3)
    let call = lastCall()
    assert.equal(call.method, 'PATCH')
    assert.equal(call.url, '/api/projects/7/hardware-products/21')
    assert.equal(call.config.headers['If-Match'], '"3"')

    await api.archiveHardwareProduct(7, 21, 'k-archive', 3)
    call = lastCall()
    assert.equal(call.method, 'POST')
    assert.equal(call.url, '/api/projects/7/hardware-products/21/archive')
    assert.equal(call.data, null)
    assert.equal(call.config.headers['If-Match'], '"3"')
  })

  await test('版本创建、发布与关联端点形状', async () => {
    await api.createHardwareVersion(7, 21, { versionNo: 'V1.0' }, 'k-version')
    let call = lastCall()
    assert.equal(call.method, 'POST')
    assert.equal(call.url, '/api/projects/7/hardware-products/21/versions')
    assert.equal(call.config.headers['Idempotency-Key'], 'k-version')

    await api.publishHardwareVersion(7, 21, 31, 'k-publish', 1)
    call = lastCall()
    assert.equal(call.url, '/api/projects/7/hardware-products/21/versions/31/publish')
    assert.equal(call.config.headers['If-Match'], '"1"')

    await api.createHardwareLink(7, 31, 'k-link')
    call = lastCall()
    assert.equal(call.url, '/api/projects/7/hardware-versions')
    assert.deepEqual(call.data, { hardwareVersionId: 31 })
  })

  await test('媒体上传与附件删除路径正确', async () => {
    await api.uploadProductImage(7, 21, {}, 'k-image', 3)
    let call = lastCall()
    assert.equal(call.method, 'POST')
    assert.equal(call.url, '/api/projects/7/hardware-products/21/images')
    assert.equal(call.config.headers['If-Match'], '"3"')

    await api.deleteVersionAttachment(7, 21, 31, 61, 'k-att-del', 1)
    call = lastCall()
    assert.equal(call.method, 'DELETE')
    assert.equal(call.url, '/api/projects/7/hardware-products/21/versions/31/attachments/61')
    assert.equal(call.config.headers['If-Match'], '"1"')
  })

  await test('项目内嵌面板已接入，旧顶层路由已移除', () => {
    assert.ok(existsSync(path.join(frontendRoot, 'src/views/projects/HardwarePanel.vue')), '缺少 HardwarePanel.vue')
    const detail = readFileSync(path.join(frontendRoot, 'src/views/projects/ProjectDetail.vue'), 'utf8')
    assert.ok(detail.includes("name=\"hardware\""), 'ProjectDetail 缺少 hardware 标签页')
    assert.ok(detail.includes('HardwarePanel'), 'ProjectDetail 未引入 HardwarePanel')
    const routerSource = readFileSync(path.join(frontendRoot, 'src/router/index.js'), 'utf8')
    assert.ok(!routerSource.includes('hardware/products'), 'router 仍保留旧硬件路由')
    const layoutSource = readFileSync(path.join(frontendRoot, 'src/layout/Index.vue'), 'utf8')
    assert.ok(!layoutSource.includes("index: '/hardware'"), 'layout 仍保留旧硬件侧栏')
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
