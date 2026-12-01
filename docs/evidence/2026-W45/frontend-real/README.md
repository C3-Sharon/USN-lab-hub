# M03-W02 前端真实后端联调证据（VITE_USE_MOCK=false）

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
| 前端代码 | `w46-frontend-integration` 工作树 commit `f1538b7`；W45 采购/到货文件与 `dev@75a5a6f` 无差异 |

## 账号与数据

- 管理员：`W43A1025153705`（SYSTEM_ADMIN）。
- 库管：`stockkeeper001`（STOCK_KEEPER）。
- 成员：`W43M1025153705`（MEMBER，采购申请人）。
- W45 主链生成采购单 id=1（APPROVED）、id=2（COMPLETED）、到货 id=1/3（CONFIRMED）、id=2（CANCELED，超量草稿）。

## 截图清单（30 张，真实 API 模式，三个固定视口）

- 管理员三视口各 5 张：采购列表、APPROVED 详情、COMPLETED 详情、采购审批、审批策略。
- 库管三视口各 3 张：采购列表、采购详情、到货详情。
- 成员三视口各 2 张：采购列表、采购详情。

原始结果：`e2e-result.json`。

## 自动检查结果

| 检查 | 结果 |
| --- | --- |
| 真实登录（管理员 / 库管 / 成员） | 通过 |
| 1440×900 / 1280×800 / 390×844 | 30/30 通过 |
| `/api/*`、`/usnhub/*` HTTP 错误 | 0 条 |
| 浏览器 console error | 1 条，为默认 favicon 404 |

## 后端闭环说明

本周后端真实验收主链已在 `docs/evidence/2026-W45/backend/README.md` 记录；本次补齐前端固定三视口截图。故障注入仍需 `test` profile，本轮未在本 dev 服务上重复执行。
