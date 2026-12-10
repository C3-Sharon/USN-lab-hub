# 2026-W48 前端真实后端联调证据（资源闭环验收）

> 日期：2026-12-10
> 分支：`feature/m04-w01-backend-fulfillment-fix`（前端页面代码来自最新 `dev` 工作树）
> 模式：`VITE_USE_MOCK=false` 生产构建，Playwright 驱动本机 Microsoft Edge 无头模式

## 运行环境

| 组件 | 配置 |
| --- | --- |
| 后端 | 已运行于 `http://127.0.0.1:8081`，MQTT 关闭 |
| 数据库 | 本机 MySQL 8.0.45，隔离库 `usn_hub_v15_test`，未触碰业务库 `usn_hub` |
| 前端 | Vite 生产构建产物（mock 关闭），自托管于 `http://127.0.0.1:4173`，代理 `/api`、`/usnhub`、`/admin` 到 8081 |
| 浏览器 | Playwright + Microsoft Edge 无头模式 |
| 视口 | 1440x900、1280x800、390x844 |

## 账号与数据

- 管理员 `admin`（SYSTEM_ADMIN）、老师 `teacher001`（TEACHER）、库管 `stockkeeper001`（STOCK_KEEPER）、成员（MEMBER）、无关成员 `unrelated001`（MEMBER），均为真实登录。
- 真实闭环数据：元器件 `9`（ACTIVE）、采购单 `8`（RECEIVED）、到货 `14/15`（CONFIRMED，6+4 两批）、领用单 `6`（ISSUED）、资产 `24`（MAINTENANCE）、借用 `15`（RETURNED）、维护 `6`（CREATED）。

## 截图清单

六页面 × 三视口（18 张，E01/E14 成功态）：

| 页面 | 路由 | 截图前缀 |
| --- | --- | --- |
| 元器件目录 | `/components` | `success-catalog-*` |
| 采购单详情 | `/procurements/8` | `success-procurement-*` |
| 到货记录详情 | `/procurement-receipts/15` | `success-receipt-*` |
| 库存流水/批次 | `/inventory/movements` | `success-movements-*` |
| 领用申请详情 | `/inventory/issues/6` | `success-issue-*` |
| 资产详情归档 | `/assets/24` | `success-asset-*` |

九态证据：

| 状态 | 对应用例 | 截图 | 触发方式 |
| --- | --- | --- | --- |
| success | E01 | 上述 18 张 | 真实后端数据渲染 |
| loading | E02 | `state-loading-catalog-1440.png` | 受控延迟 `/api/components` 呈现骨架屏 |
| empty | E02 | `state-empty-catalog-1440.png` | 目录搜索无匹配，呈现空态 |
| error | E03 | `state-error-procurement-1440.png` | 注入 500，呈现列表加载失败与重试 |
| permission | E04/E10 | `state-permission-fulfillments-1440.png` | 成员访问库管专属发放队列被拒 |
| conflict | E05 | `state-conflict-component-1440.png` | 带旧 version 提交，弹出 409 版本冲突 |
| 库存不足 | E06 | `state-insufficient-dialog-1440.png` | 成员申请 99 超过可用 1，呈现库存不足横幅 |
| 超量 | E06 | `state-overquantity-receipt-1440.png` | 到货明细呈现“剩余 10 PCS”守卫，输入上限锁定剩余量 |
| 维护不可借用 | E13 | `state-maintenance-asset-1440.png` | 维护中资产呈现“禁止借出”横幅与维护标签 |

## 自动检查结果

- 六页面三视口 18/18 成功截图。
- 九态均有人工可辨识的对应 UI 状态截图。
- `apiErrors` 2 条：均为预期注入（error 态的 500、conflict 态的 409）。
- `consoleErrors` 2 条：对应上述 500 与 409 的资源加载错误，无其它错误。

## 本轮修复

领用明细的“领用数量”此前未把变更同步回提交体，导致新申请总是按默认数量 1 提交，真实提交无法触发库存不足校验。已在 `IssueLinesEditor.vue` 的数量输入增加 `@change="syncOut"`，修复后库存不足状态可真实触发。

## 边界说明

- “超量”在前端体现为剩余量守卫与输入上限锁定；服务端对超未到数量的硬拒绝由后端 E06 验证，不在前端重复模拟越权写库。
- 本目录所有截图均来自隔离库 `usn_hub_v15_test` 的真实前后端链路，不包含业务库数据。
