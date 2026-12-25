/**
 * W51 UI 权限与只读状态回归（组件渲染级）
 *
 * 目的：修复"权限展示/只读状态遗漏 versionWritable"后，用**真实 SFC 渲染**验证操作入口，
 * 而不是仅依赖 API 权限矩阵。含两部分：
 *   A. 纯派生矩阵：deriveTraceAccess / bomActions / fabricationOrderActions /
 *      canRegisterFromEmpty / canEditSerialRule（组件模板与事件守卫共用同一函数）
 *   B. 真实渲染：SerialRuleEditor 三态 × 可编辑；FabricationTracePanel 角色/版本状态矩阵
 *
 * 依据：docs/contracts/BOM_FABRICATION_API.md §1（FROZEN）+ W49 硬件权限（HardwareService）
 * 运行：npm run test:w51:ui
 * 说明：本测试为 mock/隔离环境下的界面门禁验证，不代表真实后端联调验收。
 */

import assert from 'node:assert/strict'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { createServer } from 'vite'
import vue from '@vitejs/plugin-vue'
import { createSSRApp, h } from 'vue'
import { renderToString } from '@vue/server-renderer'

const here = path.dirname(fileURLToPath(import.meta.url))
const frontendRoot = path.resolve(here, '../..')

let pass = 0
let fail = 0

async function test(name, fn) {
  try {
    await fn()
    pass++
    process.stdout.write(`  ✓ ${name}\n`)
  } catch (err) {
    fail++
    process.stdout.write(`  ✗ ${name}\n    ${err?.message || err}\n`)
  }
}
const has = (html, s) => html.includes(s)

// ========== 浏览器 API 兜底（store/request 在 Node 下的最小依赖） ==========
function memoryStorage() {
  const m = new Map()
  return {
    getItem: (k) => (m.has(k) ? m.get(k) : null),
    setItem: (k, v) => m.set(k, String(v)),
    removeItem: (k) => m.delete(k),
    clear: () => m.clear()
  }
}
globalThis.localStorage = memoryStorage()
globalThis.sessionStorage = memoryStorage()

// ========== Element Plus 桩：只渲染用于断言的结构 ==========
function passthrough(tag = 'div') {
  return { name: 'ElStub', setup(_, { slots }) { return () => h(tag, {}, slots.default ? slots.default() : []) } }
}
function registerStubs(app) {
  const map = {
    'el-drawer': passthrough(),
    'el-tag': passthrough('span'),
    'el-button': passthrough('button'),
    'el-tabs': passthrough(),
    'el-tab-pane': passthrough(),
    'el-form': passthrough(),
    'el-form-item': passthrough(),
    'el-radio-group': passthrough(),
    'el-radio-button': passthrough('span'),
    'el-descriptions': passthrough(),
    'el-descriptions-item': passthrough(),
    'el-divider': passthrough(),
    'el-empty': { setup(p) { return () => h('div', {}, p.description || '') } },
    'el-alert': {
      setup(p, { slots }) {
        return () => h('div', { class: 'stub-alert' }, [p.title || '', slots.default ? slots.default() : ''])
      }
    },
    // 表格列必须不渲染（作用域插槽需要 row）；行级入口由纯函数矩阵覆盖
    'el-table': passthrough(),
    'el-table-column': { setup() { return () => null } },
    'el-dialog': { setup() { return () => null } },
    'el-input': { setup() { return () => null } },
    'el-input-number': { setup() { return () => null } },
    'el-date-picker': { setup() { return () => null } },
    'el-select': { setup() { return () => null } },
    'el-option': { setup() { return () => null } },
    'el-pagination': { setup() { return () => null } },
    'el-icon': passthrough('span')
  }
  for (const [name, comp] of Object.entries(map)) app.component(name, comp)
}

// SSR 下用虚拟模块替换 HTTP 客户端与 element-plus（仅保留组件渲染所需的桩）
const STUB_REQUEST = '\0w51-stub-request'
const STUB_ELEMENT = '\0w51-stub-element-plus'
const stubPlugin = {
  name: 'w51-ssr-stubs',
  enforce: 'pre',
  resolveId(id) {
    if (id === '@/utils/request' || id.endsWith('/utils/request') || id === '@/utils/request.js') return STUB_REQUEST
    if (id === 'element-plus') return STUB_ELEMENT
    return null
  },
  load(id) {
    if (id === STUB_REQUEST) {
      return `const noop = () => Promise.resolve({ data: {} });
export default { get: noop, post: noop, put: noop, delete: noop, patch: noop, create: () => ({ get: noop, post: noop, put: noop, delete: noop, patch: noop, interceptors: { request: { use() {} }, response: { use() {} } } }), interceptors: { request: { use() {} }, response: { use() {} } } };`
    }
    if (id === STUB_ELEMENT) {
      return `const noop = () => {};
export const ElMessage = Object.assign(noop, { success: noop, warning: noop, error: noop, info: noop });
export const ElMessageBox = Object.assign(noop, { confirm: () => Promise.resolve(), alert: () => Promise.resolve() });
export const ElNotification = Object.assign(noop, { success: noop, warning: noop, error: noop });
export default {};`
    }
    return null
  }
}

const server = await createServer({
  root: frontendRoot,
  configFile: false,
  plugins: [stubPlugin, vue()],
  resolve: {
    alias: [{ find: '@', replacement: path.join(frontendRoot, 'src') }]
  },
  server: { middlewareMode: true },
  appType: 'custom',
  logLevel: 'error',
  // 关闭依赖预扫描，避免 esbuild 在 SSR 测试中扫描无关模块产生噪音
  optimizeDeps: { noDiscovery: true, include: [] }
})

async function renderSfc(relPath, props) {
  const mod = await server.ssrLoadModule(relPath)
  const app = createSSRApp(mod.default, props)
  registerStubs(app)
  return renderToString(app)
}

const ruleBase = { id: 51, version: 1, prefix: 'USN-', digits: 4, mode: 'RANGE', locked: false }
const panelBase = {
  modelValue: false,
  projectId: 7,
  productId: 21,
  versionId: 31,
  versionNo: 'V1',
  versionStatus: 'PUBLISHED',
  projectRole: 'OWNER',
  productStatus: 'ACTIVE',
  projectStatus: 'ACTIVE',
  versionLinked: true,
  attachments: []
}

async function main() {
  const api = await server.ssrLoadModule('/src/api/bomFabrication.js')
  const { deriveTraceAccess, bomActions, fabricationOrderActions, canRegisterFromEmpty, canEditSerialRule } = api

  process.stdout.write('\n[A] 纯派生权限矩阵\n')

  await test('MEMBER/OBSERVER/仅全局 TEACHER：可读但无任何写权限', () => {
    for (const role of ['MEMBER', 'OBSERVER']) {
      const a = deriveTraceAccess({ projectRole: role, roles: [], productStatus: 'ACTIVE', versionStatus: 'PUBLISHED', projectStatus: 'ACTIVE', versionLinked: true })
      assert.equal(a.canRead, true)
      assert.equal(a.canDraft, false)
      assert.equal(a.canDecide, false)
    }
    const t = deriveTraceAccess({ projectRole: '', roles: ['TEACHER'], productStatus: 'ACTIVE', versionStatus: 'PUBLISHED', projectStatus: 'ACTIVE', versionLinked: true })
    assert.equal(t.canRead, true)
    assert.equal(t.canDraft, false, '仅全局 TEACHER 不得建草稿')
    assert.equal(t.canDecide, false)
  })

  await test('MAINTAINER：可建草稿，不可决策（含发布/规则/确认/取消/登记）', () => {
    const a = deriveTraceAccess({ projectRole: 'MAINTAINER', roles: [], productStatus: 'ACTIVE', versionStatus: 'PUBLISHED', projectStatus: 'ACTIVE', versionLinked: true })
    assert.equal(a.canDraft, true)
    assert.equal(a.canDecide, false)
    assert.equal(bomActions({ status: 'DRAFT' }, a).publish, false)
    assert.equal(fabricationOrderActions({ status: 'DRAFT' }, a).confirm, false)
    assert.equal(fabricationOrderActions({ status: 'DRAFT' }, a).cancel, false)
    assert.equal(fabricationOrderActions({ status: 'ORDERED' }, a).register, false)
    assert.equal(canRegisterFromEmpty({ status: 'ORDERED' }, a), false)
    assert.equal(canEditSerialRule(null, a), false)
  })

  await test('OWNER：可决策，但草稿/ORDERED 的行级入口按状态收敛', () => {
    const a = deriveTraceAccess({ projectRole: 'OWNER', roles: [], productStatus: 'ACTIVE', versionStatus: 'PUBLISHED', projectStatus: 'ACTIVE', versionLinked: true })
    assert.equal(a.canDecide, true)
    assert.equal(bomActions({ status: 'DRAFT' }, a).publish, true)
    assert.equal(bomActions({ status: 'PUBLISHED' }, a).publish, false, '已发布 BOM 不可再发布')
    assert.equal(fabricationOrderActions({ status: 'DRAFT' }, a).confirm, true)
    assert.equal(fabricationOrderActions({ status: 'DRAFT' }, a).cancel, true)
    assert.equal(fabricationOrderActions({ status: 'DRAFT' }, a).register, false, '草稿单不可登记')
    assert.equal(fabricationOrderActions({ status: 'ORDERED' }, a).register, true)
    assert.equal(fabricationOrderActions({ status: 'COMPLETED' }, a).register, false, '终态不可登记')
    assert.equal(canRegisterFromEmpty({ status: 'ORDERED' }, a), true)
    assert.equal(canRegisterFromEmpty({ status: 'DRAFT' }, a), false)
  })

  await test('归档产品 / 废弃版本 / 只读项目 / 未关联 / 草稿版本：OWNER 也不可写', () => {
    const base = { projectRole: 'OWNER', roles: ['SYSTEM_ADMIN'], productStatus: 'ACTIVE', versionStatus: 'PUBLISHED', projectStatus: 'ACTIVE', versionLinked: true }
    const cases = [
      { ...base, productStatus: 'ARCHIVED' },
      { ...base, versionStatus: 'DEPRECATED' },
      { ...base, versionStatus: 'DRAFT' },
      { ...base, projectStatus: 'PAUSED' },
      { ...base, projectStatus: 'COMPLETED' },
      { ...base, projectStatus: 'ARCHIVED' },
      { ...base, versionLinked: false }
    ]
    for (const c of cases) {
      const a = deriveTraceAccess(c)
      assert.equal(a.canRead, true, `仍需可读历史：${JSON.stringify(c)}`)
      assert.equal(a.versionWritable, false)
      assert.equal(a.canDraft, false)
      assert.equal(a.canDecide, false)
      assert.equal(canEditSerialRule(null, a), false)
      assert.equal(fabricationOrderActions({ status: 'ORDERED' }, a).register, false)
    }
  })

  await test('已锁定规则：即便可决策也不可编辑', () => {
    const a = deriveTraceAccess({ projectRole: 'OWNER', roles: [], productStatus: 'ACTIVE', versionStatus: 'PUBLISHED', projectStatus: 'ACTIVE', versionLinked: true })
    assert.equal(canEditSerialRule({ ...ruleBase, locked: true }, a), false)
    assert.equal(canEditSerialRule({ ...ruleBase, locked: false }, a), true)
    assert.equal(canEditSerialRule(null, a), true)
  })

  process.stdout.write('\n[B] SerialRuleEditor 真实渲染（三态 × 可编辑）\n')

  await test('未配置 + 无编辑权限：提示未配置，无保存入口', async () => {
    const html = await renderSfc('/src/components/hardware/SerialRuleEditor.vue', { projectId: 7, productId: 21, versionId: 31, rule: null, canEdit: false })
    assert.ok(has(html, '尚未配置序列号规则'))
    assert.ok(!has(html, '保存规则'), '不得出现保存入口')
    assert.ok(has(html, '无法配置规则'))
  })

  await test('未配置 + 有编辑权限：展示表单与保存入口', async () => {
    const html = await renderSfc('/src/components/hardware/SerialRuleEditor.vue', { projectId: 7, productId: 21, versionId: 31, rule: null, canEdit: true })
    assert.ok(has(html, '尚未配置序列号规则'))
    assert.ok(has(html, '保存规则'))
    assert.ok(has(html, 'USN-0001'), '应展示预览')
  })

  await test('未锁定 + 无编辑权限：只读详情，无保存入口', async () => {
    const html = await renderSfc('/src/components/hardware/SerialRuleEditor.vue', { projectId: 7, productId: 21, versionId: 31, rule: { ...ruleBase }, canEdit: false })
    assert.ok(has(html, '只读：无规则编辑权限'))
    assert.ok(has(html, 'USN-'), '应展示规则详情')
    assert.ok(!has(html, '保存规则'))
  })

  await test('未锁定 + 有编辑权限：可编辑并保存', async () => {
    const html = await renderSfc('/src/components/hardware/SerialRuleEditor.vue', { projectId: 7, productId: 21, versionId: 31, rule: { ...ruleBase }, canEdit: true })
    assert.ok(has(html, '保存规则'))
    assert.ok(has(html, '修改规则'))
  })

  await test('已锁定 + 有编辑权限：始终只读，无保存入口', async () => {
    const html = await renderSfc('/src/components/hardware/SerialRuleEditor.vue', { projectId: 7, productId: 21, versionId: 31, rule: { ...ruleBase, locked: true }, canEdit: true })
    assert.ok(has(html, '规则已锁定（首批登记后不可修改）'))
    assert.ok(!has(html, '保存规则'))
  })

  process.stdout.write('\n[C] FabricationTracePanel 真实渲染（入口可见性）\n')

  await test('MEMBER：无新建 BOM / 打板单入口，无规则保存入口', async () => {
    const html = await renderSfc('/src/views/projects/FabricationTracePanel.vue', { ...panelBase, projectRole: 'MEMBER' })
    assert.ok(!has(html, '新建 BOM'))
    assert.ok(!has(html, '新建打板单'))
    assert.ok(!has(html, '保存规则'))
  })

  await test('OBSERVER：无任何写入口', async () => {
    const html = await renderSfc('/src/views/projects/FabricationTracePanel.vue', { ...panelBase, projectRole: 'OBSERVER' })
    assert.ok(!has(html, '新建 BOM'))
    assert.ok(!has(html, '新建打板单'))
    assert.ok(!has(html, '保存规则'))
  })

  await test('MAINTAINER：有新建入口，无规则保存入口', async () => {
    const html = await renderSfc('/src/views/projects/FabricationTracePanel.vue', { ...panelBase, projectRole: 'MAINTAINER' })
    assert.ok(has(html, '新建 BOM'))
    assert.ok(has(html, '新建打板单'))
    assert.ok(!has(html, '保存规则'), 'MAINTAINER 不可设规则')
  })

  await test('OWNER + 可写版本：有新建入口与规则保存入口', async () => {
    const html = await renderSfc('/src/views/projects/FabricationTracePanel.vue', { ...panelBase })
    assert.ok(has(html, '新建 BOM'))
    assert.ok(has(html, '新建打板单'))
    assert.ok(has(html, '保存规则'))
  })

  const readonlyCases = [
    { name: '产品已归档', patch: { productStatus: 'ARCHIVED' }, alert: '产品已归档（只读）' },
    { name: '版本已废弃', patch: { versionStatus: 'DEPRECATED' }, alert: '版本已废弃（只读）' },
    { name: '版本草稿', patch: { versionStatus: 'DRAFT' }, alert: '版本仍是草稿（需发布后可写）' },
    { name: '项目暂停', patch: { projectStatus: 'PAUSED' }, alert: '项目处于只读状态（暂停/完成/归档）' },
    { name: '项目归档', patch: { projectStatus: 'ARCHIVED' }, alert: '项目处于只读状态（暂停/完成/归档）' },
    { name: '版本未关联本项目', patch: { versionLinked: false }, alert: '该版本未关联本项目（只读）' }
  ]
  for (const c of readonlyCases) {
    await test(`OWNER + ${c.name}：无写入口并提示只读原因`, async () => {
      const html = await renderSfc('/src/views/projects/FabricationTracePanel.vue', { ...panelBase, ...c.patch })
      assert.ok(has(html, c.alert), `应提示：${c.alert}`)
      assert.ok(!has(html, '新建 BOM'))
      assert.ok(!has(html, '新建打板单'))
      assert.ok(!has(html, '保存规则'))
      // 历史查看能力保留：页签仍在
      assert.ok(has(html, 'BOM 快照'))
      assert.ok(has(html, '打板单'))
      assert.ok(has(html, '裸板批次'))
    })
  }

  await server.close()
  process.stdout.write(`\n结果：${pass} 通过 / ${fail} 失败\n`)
  if (fail) process.exit(1)
}

main().catch((err) => {
  process.stderr.write(`\n测试运行异常：${err?.stack || err}\n`)
  process.exit(1)
})
