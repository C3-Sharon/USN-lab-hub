/**
 * W43 mock 状态注入（仅在 mock 构建中生效）
 *
 * 用途：契约 §11.3 要求完整覆盖 loading/empty/error/permission/success/conflict/immutable。
 * 真实后端无法稳定复现这些边界，故 mock 分支读取 `?mockState=` 返回对应状态，
 * 供三视口证据与人工验收使用；真实接口（VITE_USE_MOCK=false）完全忽略该参数。
 */

const STATES = Object.freeze([
  'loading',
  'empty',
  'error',
  'permission',
  'conflict',
  'immutable',
  'success',
  'partial-received',
  'transaction-failed',
  'inactive',
  'placeholder',
  'insufficient-stock',
  'reserved',
  'expired',
  'overdue',
  'maintenance',
  'unavailable'
])

export function currentMockScenario() {
  if (typeof window === 'undefined') return ''
  const raw = new URLSearchParams(window.location.search).get('mockState') || ''
  return STATES.includes(raw) ? raw : ''
}

export function isMockScenario(state) {
  return currentMockScenario() === state
}

export function mockDelay(ms = 2200) {
  return new Promise((resolve) => setTimeout(resolve, ms))
}

export function mockReject(code, msg, reason, data = null) {
  return Promise.reject({ code, msg, reason, data })
}

/** 契约 §10.5：错误响应必须包含 traceId，前端错误态展示该值便于排查 */
export function mockTraceId(scope = 'w43') {
  return `mock-${scope}-${Date.now().toString(36)}`
}

export const MOCK_STATE_META = Object.freeze({
  loading: { label: '加载中', desc: '骨架屏与按钮局部 loading' },
  empty: { label: '空数据', desc: '无记录/无计划/无批次/无反馈' },
  error: { label: '加载失败', desc: 'reason 文案、traceId 与重试' },
  permission: { label: '无权限', desc: '隐藏写操作并显示只读原因' },
  conflict: { label: '版本冲突', desc: '409 VERSION_CONFLICT 提示刷新对比' },
  immutable: { label: '不可变', desc: '发布修订/完成批次/快照只读' },
  success: { label: '操作成功', desc: '展示新 version/specVersion/mediaId 与操作时间' },
  'partial-received': { label: '部分到货', desc: '仅显示 PARTIALLY_RECEIVED，保留剩余数量与进度' },
  'transaction-failed': { label: '入库事务失败', desc: '确认到货返回 500，批次/流水/数量均不改变' },
  inactive: { label: '已停用', desc: '灰色只读提示，仅提供恢复' },
  placeholder: { label: '无图占位', desc: '确定性 placeholderKey，固定比例不布局跳动' },
  'insufficient-stock': { label: '库存不足', desc: '提交返回 409 INVENTORY_INSUFFICIENT_STOCK，展示可用量与 traceId' },
  reserved: { label: '预占中', desc: '展示预占到期倒计时与释放条件，审批不扣库存' },
  expired: { label: '预占过期', desc: '预占已释放，禁用审批/发放并要求重新申请' },
  overdue: { label: '逾期借用', desc: '数据库时间派生 overdue，展示逾期时长但不生成费用' },
  maintenance: { label: '维护中', desc: '资产 MAINTENANCE 时禁止借出，仅可查看维护记录与处理' },
  unavailable: { label: '不可用', desc: 'RETIRED/LOST 等不可借状态，展示原因并禁用借用入口' }
})
