# M03-W04 前端真实后端联调证据（VITE_USE_MOCK=false）

> 分支：`origin/dev@75a5a6f`
>
> 检查日期：2026-12-01
>
> 渲染方式：Playwright 驱动本机 Microsoft Edge，页面由实际 Vue 应用渲染，Vite dev server 代理 `/api` 与 `/usnhub` 到真实后端。

## 环境

| 组件 | 配置 |
| --- | --- |
| 后端 | 隔离库启动，`http://127.0.0.1:8080`，MQTT 关闭 |
| 数据库 | MySQL 8.0.45，库 `usn_hub_close`，Flyway V15 |
| 前端 | Vite dev server `http://127.0.0.1:5173`，`VITE_USE_MOCK=false`，代理到 8080 |
| 前端代码 | 当前 `dev` 工作树（含 W47 资产页面），复用 `w46-frontend-integration` 的 `node_modules` |

## 账号与数据

- 管理员：`W43A1025153705`（SYSTEM_ADMIN）。
- 库管：`stockkeeper001`（STOCK_KEEPER）。
- 成员：`W43M1025153705`（MEMBER）。
- 真实种子数据：资产 id=3（MAINTENANCE）、借用 id=2（RETURNED，损坏归还自动生成维护）、维护 id=1（CREATED）。

## 截图清单（39 张，真实 API 模式，三个固定视口）

- 管理员三视口各 7 张：资产列表、资产详情、借用列表、借用详情、维护列表、维护详情、资产分类。
- 库管三视口各 4 张：资产列表、资产详情、借用详情、维护详情。
- 成员三视口各 2 张：资产列表、资产详情（公共资产只读）。

原始结果：`e2e-result.json`。

## 自动检查结果

| 检查 | 结果 |
| --- | --- |
| 真实登录（管理员 / 库管 / 成员） | 通过 |
| 1440×900 / 1280×800 / 390×844 | 39/39 通过 |
| `/api/*`、`/usnhub/*` HTTP 错误 | 0 条 |
| 浏览器 console error | 1 条，为默认 favicon 404 |

## 后端闭环说明

真实 MySQL 验收、并发与媒体 ACL 已记录在 `docs/evidence/2026-W47/backend/README.md`；本文补齐前端三视口真实 API 证据。
