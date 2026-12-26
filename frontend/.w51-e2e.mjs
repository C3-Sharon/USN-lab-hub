/**
 * W51 前端真实 API E2E：BOM -> 打板单 -> 序列化规则 -> 裸板批次。
 *
 * 运行：
 *   1) 后端启动于 8082（隔离库 usn_hub_v15_test，MQTT 关闭）
 *   2) 前端 dev server 启动于 5173，VITE_API_PROXY_TARGET=http://127.0.0.1:8082
 *   3) node .w51-e2e.mjs
 *
 * 输出：docs/evidence/2026-W51/frontend/{viewport}/{shot}.png + e2e-result.json
 */

import { chromium } from 'playwright-core'
import { mkdirSync, writeFileSync, existsSync } from 'node:fs'
import path from 'node:path'

const API = process.env.W51_API || 'http://127.0.0.1:8082'
const BASE = process.env.W51_BASE_URL || 'http://127.0.0.1:5173'
const EDGE = process.env.W51_EDGE || 'C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe'
const OUT_ROOT =
  process.env.W51_OUT || path.resolve(process.cwd(), '..', 'docs', 'evidence', '2026-W51', 'frontend')

const ADMIN_MEMBER_ID = 'admin'
const ADMIN_PASSWORD = 'admin123'
const COMPONENT_ID = 1
const suffix = crypto.randomUUID().replace(/-/g, '').slice(0, 4).toUpperCase()
const projectCode = `W51E2E-${suffix}`

const viewports = [
  { name: '1440x900', width: 1440, height: 900 },
  { name: '1280x800', width: 1280, height: 800 },
  { name: '390x844', width: 390, height: 844 }
]

const results = []

function key() {
  return crypto.randomUUID()
}

async function api(method, apiPath, { token, body, headers = {} } = {}) {
  const res = await fetch(`${API}${apiPath}`, {
    method,
    headers: {
      'Content-Type': 'application/json',
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...headers
    },
    body: body === undefined ? undefined : JSON.stringify(body)
  })
  const text = await res.text()
  let json
  try {
    json = JSON.parse(text)
  } catch {
    json = { raw: text }
  }
  if (!res.ok) {
    throw new Error(`${method} ${apiPath} -> ${res.status} ${text}`)
  }
  return json
}

function write(apiPath, token, body, extra = {}) {
  return api('POST', apiPath, { token, body, headers: { 'Idempotency-Key': key(), ...extra } })
}

function put(apiPath, token, body, extra = {}) {
  return api('PUT', apiPath, { token, body, headers: { 'Idempotency-Key': key(), ...extra } })
}

async function setupChain() {
  const login = await api('POST', '/usnhub/user/login', {
    body: { memberId: ADMIN_MEMBER_ID, password: ADMIN_PASSWORD }
  })
  const auth = login.data
  const token = auth.token

  const project = await api('POST', '/api/projects', {
    token,
    body: { code: projectCode, name: `W51E2E ${projectCode}` }
  })
  const projectId = project.data.id

  const product = await write(`/api/projects/${projectId}/hardware-products`, token, {
    code: 'CTRL-W51E2E',
    name: 'W51E2E Board',
    category: 'ControlBoard',
    ownerId: auth.user.id
  })
  const productId = product.data.id

  const version = await write(`/api/projects/${projectId}/hardware-products/${productId}/versions`, token, {
    versionNo: 'V1.0'
  })
  const versionId = version.data.id

  await write(`/api/projects/${projectId}/hardware-products/${productId}/versions/${versionId}/publish`, token, undefined, {
    'If-Match': '"0"'
  })
  await write(`/api/projects/${projectId}/hardware-versions`, token, { hardwareVersionId: versionId })

  const bom = await write(`/api/projects/${projectId}/hardware-products/${productId}/versions/${versionId}/boms`, token, {
    bomVersion: 'B1',
    lines: [{ componentId: COMPONENT_ID, quantity: 2, unit: 'PCS' }]
  })
  const bomId = bom.data.id
  await write(`/api/projects/${projectId}/hardware-products/${productId}/versions/${versionId}/boms/${bomId}/publish`, token, undefined, {
    'If-Match': '"0"'
  })

  const order = await write(`/api/projects/${projectId}/hardware-products/${productId}/versions/${versionId}/fabrication-orders`, token, {
    orderNo: 'FO-W51E2E',
    bomId,
    fabricatedAt: '2026-01-01T00:00:00Z',
    supplier: 'W51E2E Fab',
    quantity: 1,
    attachmentIds: []
  })
  const orderId = order.data.id
  await write(`/api/projects/${projectId}/hardware-products/${productId}/versions/${versionId}/fabrication-orders/${orderId}/confirm`, token, undefined, {
    'If-Match': '"0"'
  })

  await put(`/api/projects/${projectId}/hardware-products/${productId}/versions/${versionId}/serial-rule`, token, {
    prefix: suffix,
    digits: 4,
    mode: 'RANGE'
  }, { 'If-None-Match': '*' })

  await write(`/api/projects/${projectId}/hardware-products/${productId}/versions/${versionId}/fabrication-orders/${orderId}/batches`, token, {
    batchNo: 'E1',
    quantity: 1,
    start: 1,
    ruleVersion: 0
  })

  return { auth, projectId, productId, versionId }
}

async function shot(page, viewport, name) {
  const dir = path.join(OUT_ROOT, viewport.name)
  mkdirSync(dir, { recursive: true })
  await page.screenshot({ path: path.join(dir, `${name}.png`), fullPage: false })
  const overflow = await page.evaluate(
    () => document.documentElement.scrollWidth > document.documentElement.clientWidth + 1
  )
  results.push({ viewport: viewport.name, shot: name, overflow })
  process.stdout.write(`  [${viewport.name}] ${name}.png${overflow ? '  overflow' : ''}\n`)
}

const chain = await setupChain()
process.stdout.write(`chain project=${chain.projectId} product=${chain.productId} version=${chain.versionId}\n`)

const browser = await chromium.launch({ executablePath: EDGE, headless: true })

for (const viewport of viewports) {
  const context = await browser.newContext({ viewport: { width: viewport.width, height: viewport.height } })
  const auth = { token: chain.auth.token, userInfo: chain.auth.user, todayAttendance: chain.auth.attendance }
  await context.addInitScript(
    (auth) => {
      localStorage.setItem('usn_lab_hub_auth', JSON.stringify(auth))
      localStorage.setItem('token', auth.token)
    },
    auth
  )
  const page = await context.newPage()
  await page.goto(`${BASE}/projects/${chain.projectId}?tab=hardware`, { waitUntil: 'networkidle' })
  await page.waitForSelector('.hardware-panel', { timeout: 20000 })
  await page.locator('.hardware-panel .el-table__row').first().click()
  await page.waitForTimeout(600)
  await page.getByRole('button', { name: '追溯' }).first().click()
  await page.waitForSelector('.trace-drawer', { timeout: 15000 })
  await page.waitForTimeout(500)

  await shot(page, viewport, 'trace-bom')

  await page.getByRole('tab', { name: '打板单' }).click()
  await page.waitForTimeout(500)
  await shot(page, viewport, 'trace-orders')

  await page.getByRole('tab', { name: '裸板批次' }).click()
  await page.waitForTimeout(500)
  await shot(page, viewport, 'trace-batches')

  await page.getByRole('tab', { name: '序列化规则' }).click()
  await page.waitForTimeout(500)
  await shot(page, viewport, 'trace-rule')

  await context.close()
}

await browser.close()

const overflowShots = results.filter((r) => r.overflow)
writeFileSync(path.join(OUT_ROOT, 'e2e-result.json'), JSON.stringify({ projectCode, results, overflowShots }, null, 2))
if (overflowShots.length) {
  process.stdout.write(`FAIL: ${overflowShots.length} shots overflow horizontally\n`)
  process.exit(1)
}
process.stdout.write(`PASS ${results.length} shots, no overflow\n`)
