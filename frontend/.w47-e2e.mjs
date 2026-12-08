/**
 * M03-W04（2026-W47）实验室资产借用与维护三视口 mock 证据采集
 *
 * 用途：用 Playwright 驱动本机 Microsoft Edge，对 mock 构建（VITE_USE_MOCK=true）
 *       的真实 Vue 应用做三视口截图，产出 docs/evidence/2026-W47/frontend/。
 *
 * 重要：真实后端尚未实现资产模块，本脚本采集的是 mock 临时证据，只验证页面布局、
 *       权限可见性、成本脱敏与九态渲染，不冒充真实 API 联调，不用于把 W47 标 VERIFIED。
 *
 * 运行：
 *   1) $env:VITE_USE_MOCK='true'; npm run build
 *   2) node .w47-e2e.mjs
 *
 * 环境变量：
 *   W47_BASE_URL  预览地址，默认 http://127.0.0.1:4173
 *   W47_EDGE      Edge 可执行文件路径
 *   W47_OUT       输出根目录，默认 ../docs/evidence/2026-W47/frontend
 */

import { chromium } from 'playwright-core'
import { mkdirSync, createReadStream, existsSync, statSync, writeFileSync } from 'node:fs'
import { createServer } from 'node:http'
import path from 'node:path'

const BASE = process.env.W47_BASE_URL || 'http://127.0.0.1:4173'
const EDGE = process.env.W47_EDGE || 'C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe'
const OUT_ROOT =
  process.env.W47_OUT || path.resolve(process.cwd(), '..', 'docs', 'evidence', '2026-W47', 'frontend')
const DIST = path.resolve(process.cwd(), 'dist')
const MIME = {
  '.html': 'text/html; charset=utf-8',
  '.js': 'text/javascript; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.png': 'image/png',
  '.jpg': 'image/jpeg',
  '.svg': 'image/svg+xml',
  '.ico': 'image/x-icon',
  '.woff2': 'font/woff2',
  '.woff': 'font/woff'
}

const staticServer = createServer((req, res) => {
  const pathname = decodeURIComponent(new URL(req.url, BASE).pathname)
  let file = path.join(DIST, pathname)
  if (!file.startsWith(DIST)) {
    res.writeHead(403)
    res.end()
    return
  }
  if (!existsSync(file) || statSync(file).isDirectory()) file = path.join(DIST, 'index.html')
  res.writeHead(200, { 'Content-Type': MIME[path.extname(file)] || 'application/octet-stream' })
  createReadStream(file).pipe(res)
})
await new Promise((resolve) => staticServer.listen(4173, '127.0.0.1', resolve))

const VIEWPORTS = [
  { name: '1440x900', width: 1440, height: 900 },
  { name: '1280x800', width: 1280, height: 800 },
  { name: '390x844', width: 390, height: 844 }
]

function authOf(id, name, memberId, roleKey) {
  return {
    token: `w47-mock-${roleKey}-${id}`,
    userInfo: {
      id,
      memberId,
      username: name,
      name,
      primaryRoleKey: roleKey,
      primaryRoleName: roleKey,
      roles: [roleKey]
    },
    todayAttendance: null
  }
}

// mock 锚点：1=系统管理员、2=李同学（项目 10 成员、全部借用/维护的借用人）、
// 3=王老师、4=张库管、5=赵旁观（无关成员，无项目）。
const ROLE_AUTH = {
  admin: authOf(1, '系统管理员', 'admin', 'SYSTEM_ADMIN'),
  member: authOf(2, '李同学', '20260001', 'MEMBER'),
  teacher: authOf(3, '王老师', 'teacher001', 'TEACHER'),
  stockkeeper: authOf(4, '张库管', 'stockkeeper001', 'STOCK_KEEPER')
}

const results = []

async function shot(page, vp, name, { fullPage = false } = {}) {
  const dir = path.join(OUT_ROOT, vp.name)
  mkdirSync(dir, { recursive: true })
  await page.screenshot({ path: path.join(dir, `${name}.png`), fullPage })
  const overflow = await page.evaluate(
    () => document.documentElement.scrollWidth > document.documentElement.clientWidth + 1
  )
  results.push({ viewport: vp.name, shot: name, overflow })
  process.stdout.write(`  [${vp.name}] ${name}.png${overflow ? '  ⚠ 横向溢出' : ''}\n`)
}

const fullPageOnMobile = (vp) => vp.width <= 768

async function goto(page, url, selector, timeout = 15000) {
  await page.goto(`${BASE}${url}`, { waitUntil: 'networkidle' })
  await page.waitForSelector(selector, { timeout })
  await page.waitForTimeout(400)
}

async function openContext(browser, vp, auth) {
  const context = await browser.newContext({
    viewport: { width: vp.width, height: vp.height },
    deviceScaleFactor: 1
  })
  await context.addInitScript((payload) => {
    localStorage.setItem('usn_lab_hub_auth', JSON.stringify(payload))
    localStorage.setItem('token', payload.token)
  }, auth)
  return context
}

async function runViewport(browser, vp) {
  process.stdout.write(`\n=== ${vp.name} ===\n`)

  const adminContext = await openContext(browser, vp, ROLE_AUTH.admin)
  const adminPage = await adminContext.newPage()
  await goto(adminPage, '/assets', '.asset-list-page .page-title')
  await shot(adminPage, vp, 'assets-list-admin', { fullPage: fullPageOnMobile(vp) })

  await goto(adminPage, '/assets/9001', '.asset-detail-page .detail-grid')
  await adminPage.waitForTimeout(500)
  await shot(adminPage, vp, 'asset-detail-admin', { fullPage: fullPageOnMobile(vp) })

  await goto(adminPage, '/assets/9001/edit', '.asset-editor-page .editor-grid')
  await shot(adminPage, vp, 'asset-editor-admin', { fullPage: fullPageOnMobile(vp) })

  await goto(adminPage, '/asset-categories', '.category-page .page-title')
  await shot(adminPage, vp, 'asset-categories-admin', { fullPage: fullPageOnMobile(vp) })
  await adminContext.close()

  const memberContext = await openContext(browser, vp, ROLE_AUTH.member)
  const memberPage = await memberContext.newPage()
  await goto(memberPage, '/assets', '.asset-list-page .page-title')
  await memberPage.waitForTimeout(500)
  await shot(memberPage, vp, 'assets-list-member', { fullPage: fullPageOnMobile(vp) })

  await goto(memberPage, '/asset-loans', '.loan-list-page .page-title')
  await shot(memberPage, vp, 'loan-list-member', { fullPage: fullPageOnMobile(vp) })

  await goto(memberPage, '/asset-loans/3002', '.loan-detail-page .detail-grid')
  await memberPage.waitForTimeout(500)
  await shot(memberPage, vp, 'loan-detail-overdue-member', { fullPage: fullPageOnMobile(vp) })
  await memberContext.close()

  const keeperContext = await openContext(browser, vp, ROLE_AUTH.stockkeeper)
  const keeperPage = await keeperContext.newPage()
  await goto(keeperPage, '/asset-loans/3004/return', '.loan-return-page .detail-grid')
  await keeperPage.waitForTimeout(400)
  await shot(keeperPage, vp, 'loan-return-stockkeeper', { fullPage: fullPageOnMobile(vp) })

  await goto(keeperPage, '/asset-maintenances', '.maintenance-list-page .page-title')
  await shot(keeperPage, vp, 'maintenance-list-stockkeeper', { fullPage: fullPageOnMobile(vp) })

  await goto(keeperPage, '/asset-maintenances/4001', '.maintenance-detail-page .detail-grid')
  await keeperPage.waitForTimeout(400)
  await shot(keeperPage, vp, 'maintenance-detail-stockkeeper', { fullPage: fullPageOnMobile(vp) })
  await keeperContext.close()

  if (vp.width === 1440) {
    const stateContext = await openContext(browser, vp, ROLE_AUTH.member)
    const statePage = await stateContext.newPage()

    await statePage.goto(`${BASE}/assets?mockState=loading`, { waitUntil: 'domcontentloaded' })
    await statePage.waitForSelector('.region-state--loading', { timeout: 5000 })
    await shot(statePage, vp, 'state-loading-assets')

    await goto(statePage, '/assets?mockState=empty', '.empty-block')
    await shot(statePage, vp, 'state-empty-assets')

    await goto(statePage, '/assets?mockState=error', '.region-state--error')
    await shot(statePage, vp, 'state-error-assets')

    await goto(statePage, '/assets/9003?mockState=permission', '.region-state--permission')
    await shot(statePage, vp, 'state-permission-asset-detail')

    await goto(statePage, '/assets?mockState=maintenance', '.asset-list-page .data-panel')
    await statePage.waitForTimeout(500)
    await shot(statePage, vp, 'state-maintenance-assets')

    await goto(statePage, '/assets?mockState=unavailable', '.asset-list-page .data-panel')
    await statePage.waitForTimeout(500)
    await shot(statePage, vp, 'state-unavailable-assets')

    await goto(statePage, '/asset-loans/3002', '.loan-detail-page .detail-grid')
    await statePage.waitForTimeout(400)
    await shot(statePage, vp, 'state-overdue-loan-detail')
    await stateContext.close()

    const conflictContext = await openContext(browser, vp, ROLE_AUTH.admin)
    const conflictPage = await conflictContext.newPage()
    await goto(conflictPage, '/assets/9001/edit?mockState=conflict', '.asset-editor-page .editor-grid')
    await conflictPage.locator('button').filter({ hasText: '保存' }).first().click()
    await conflictPage.waitForSelector('.el-message-box', { timeout: 10000 })
    await conflictPage.waitForTimeout(500)
    await shot(conflictPage, vp, 'state-conflict-asset-edit')
    await conflictPage.locator('.el-message-box__btns button').first().click()
    await conflictPage.waitForTimeout(300)
    await conflictContext.close()
  }
}

const browser = await chromium.launch({ executablePath: EDGE, headless: true })
try {
  for (const vp of VIEWPORTS) {
    await runViewport(browser, vp)
  }
} finally {
  await browser.close()
  staticServer.close()
}

const overflow = results.filter((item) => item.overflow)
writeFileSync(
  path.join(OUT_ROOT, 'screenshot-results.json'),
  `${JSON.stringify({ generatedAt: new Date().toISOString(), total: results.length, overflow, results }, null, 2)}\n`,
  'utf8'
)
process.stdout.write(`\n共 ${results.length} 张；横向溢出 ${overflow.length} 张。\n`)
if (overflow.length) {
  process.stdout.write(`${overflow.map((item) => `${item.viewport}/${item.shot}`).join('\n')}\n`)
  process.exitCode = 1
}
