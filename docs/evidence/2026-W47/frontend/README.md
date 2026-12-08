# 2026-W47 前端证据（M03-W04 实验室资产借用与维护）

> 日期：2026-12-08\
> 分支：`feature/m03-w04-frontend-asset-loan-maintenance`\
> 构建：`VITE_USE_MOCK=true`（mock 强制开启）\
> 结论：**临时 mock 证据，不构成 W47 真实验收，不得据此把 W47 标为 VERIFIED。**

## 1. 证据性质与边界

本周后端尚未实现资产模块，仓库内没有 `/api/assets`、`/api/asset-loans`、`/api/asset-maintenances` 的真实端点，也没有 V15 迁移。因此本目录只做两件事：

1. 用后端尚未合入前的 mock 数据，验证真实 Vue 页面在三固定视口下的布局、权限可见性、成本脱敏与九态渲染；
2. 为后续真实联调固定截图位与页面状态，避免实现阶段临时补页面。

本目录**不能**证明以下任何一项，W47 验收时必须以真实后端 + 真实 MySQL 重新采集：

- 真实五账号鉴权、项目可见性、不可见资源 404；
- 真实 API 状态机、并发唯一借用、version 冲突、Idempotency-Key 精确重放；
- V15 迁移、事务回滚、唯一约束、EXPLAIN 与四类故障注入；
- 真实图片上传、ACL 与采购字段零泄露；
- 真实逾期由数据库时间派生。

真实联调入口见 `scripts/acceptance/w47-asset-loan-maintenance-integration.ps1`。该脚本在后端未实现前无法通过，属预期阻塞。

## 2. 运行环境

| 项 | 值 |
|---|---|
| 页面来源 | `npm run build` 后的 `frontend/dist` 静态产物 |
| 服务 | 脚本内置 `http://127.0.0.1:4173` |
| 浏览器 | 系统 Microsoft Edge，headless |
| 驱动 | `playwright-core`（仅驱动本机 Edge，不下载浏览器） |
| 视口 | `1440×900`、`1280×800`、`390×844` |
| 脚本 | `frontend/.w47-e2e.mjs` |
| 采集结果 | 38 张 PNG，横向溢出 0 张（见 `screenshot-results.json`） |

## 3. mock 角色

mock 数据固定为五个账号，截图通过 `localStorage` 注入登录态，未经过登录页：

| 截图角色 | mock 用户 | 角色 | 说明 |
|---|---|---|---|
| admin | 系统管理员 / `admin` | SYSTEM_ADMIN | 全部资产、成本与来源可见 |
| member | 李同学 / `20260001` | MEMBER | 项目 10 成员，全部借用/维护的借用人；成本与来源隐藏 |
| teacher | 王老师 / `teacher001` | TEACHER | 仅用于成本可见性对照，未进入本轮截图矩阵 |
| stockkeeper | 张库管 / `stockkeeper001` | STOCK_KEEPER | 交接、归还验收、维护处理 |
| unrelated | 赵旁观 / `unrelated001` | MEMBER | 无项目；本轮未单列截图，404 态由 `mockState=permission` 模拟 |

## 4. 三视口截图矩阵

每个视口 10 张，共 30 张；390×844 使用整页截图以覆盖纵向滚动内容。

| 页面 | 文件（位于 `<视口>/`） | 角色 | 核对点 |
|---|---|---|---|
| 资产台账 | `assets-list-admin.png` | admin | 筛选、分页、状态/可用性标签、成本列可见 |
| 资产台账（成员） | `assets-list-member.png` | member | 无采购价格/来源列，列表正常无报错 |
| 资产详情 | `asset-detail-admin.png` | admin | 基本信息、成本、图片、借用/维护入口 |
| 资产编辑 | `asset-editor-admin.png` | admin | 字段、版本提示、状态只读说明 |
| 资产分类 | `asset-categories-admin.png` | admin | 分类列表、启停用入口 |
| 借用队列 | `loan-list-member.png` | member | 本人借用、状态标签、逾期标识 |
| 借用详情（逾期） | `loan-detail-overdue-member.png` | member | 逾期由页面派生、无罚金/费用字段 |
| 归还验收 | `loan-return-stockkeeper.png` | stockkeeper | 完好/损坏/缺件选择、损坏转维护提示 |
| 维护记录 | `maintenance-list-stockkeeper.png` | stockkeeper | 维护类型/状态、资产关联 |
| 维护详情 | `maintenance-detail-stockkeeper.png` | stockkeeper | 开始/完成入口、结果与处置字段 |

390×844 整页截图文件与上表同名，位于 `390x844/`。

## 5. 九态映射（1440×900）

| 契约状态 | 证据文件 | 实现方式 |
|---|---|---|
| loading | `state-loading-assets.png` | `?mockState=loading`，页面骨架/加载态 |
| empty | `state-empty-assets.png` | `?mockState=empty`，列表空态 |
| error | `state-error-assets.png` | `?mockState=error`，请求失败与重试 |
| permission | `state-permission-asset-detail.png` | `?mockState=permission`，详情按 404 语义展示“资产不存在” |
| success | `assets-list-admin.png`、`assets-list-member.png` | 默认 mock 数据 |
| conflict | `state-conflict-asset-edit.png` | 编辑保存触发 409，弹出“版本冲突，请刷新后重试”，不自动覆盖 |
| overdue | `state-overdue-loan-detail.png` | 借用 3002 的 `dueAt` 早于当前时间，页面派生逾期 |
| maintenance | `state-maintenance-assets.png` | `?mockState=maintenance`，只显示 MAINTENANCE 资产 |
| unavailable | `state-unavailable-assets.png` | `?mockState=unavailable`，显示 RETIRED/LOST 不可借资产 |

所有场景态截图顶部均带“Mock 状态”横幅，注明 mock 场景名称与“真实接口忽略该参数”，避免与真实证据混淆。

## 6. 已核对结果

1. 三个视口共 38 张截图全部生成，`screenshot-results.json` 记录横向溢出 0 张。
2. 成员资产台账与详情不出现采购价格、采购来源、采购单、采购日期；管理员可见价格与来源。
3. 借用详情逾期提示为“逾期 18 天 5 小时”，同时明确“逾期不自动结束借用，也不生成费用”。
4. 归还验收页对损坏/缺件显示“资产原子转为 MAINTENANCE 并生成维护记录”的提示。
5. 版本冲突弹窗只提供“关闭 / 刷新数据”，没有自动覆盖或强制保存。
6. 390×844 下导航、筛选、表格转卡片、长标题均正常，无横向溢出。
7. 资产台账与详情页未出现“项目请求参数不合法”等无关错误提示。

## 7. 未覆盖与阻塞

- 本目录全部基于 mock，未调用真实后端；真实五账号权限、404、并发、幂等、事务与数据库断言均为 0 覆盖。
- mock 的 `permission` 场景只验证页面呈现，不代表真实 ACL；`conflict` 只验证前端提示，不代表真实乐观锁。
- 未采集图片上传/主图/排序/删除的真实 ACL 截图；mock 仅能展示占位与图库布局。
- 未验证 V14→V15、W45/W46 事实保留、`ASSET_CONVERSION_OUT` 与四类故障回滚。
- `state-loading-assets.png` 为快速请求下的加载态，真实弱网加载观感需联调时复核。

## 8. 复现

```powershell
cd frontend
npm install --no-save playwright-core --registry=https://registry.npmmirror.com
$env:VITE_USE_MOCK='true'; npm run build
node .w47-e2e.mjs
```

脚本退出码非 0 表示存在横向溢出或页面等待超时。真实联调时删除 mock、按 `VITE_USE_MOCK=false` 构建，并用验收脚本替换本目录证据。
