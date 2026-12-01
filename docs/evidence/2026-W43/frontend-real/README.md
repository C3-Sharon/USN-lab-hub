# M02-W03 前端真实后端联调证据（VITE_USE_MOCK=false）

> 分支：`origin/dev@75a5a6f`
>
> 检查日期：2026-12-01
>
> 渲染方式：Playwright 驱动本机 Microsoft Edge，页面由实际 Vue 应用渲染，Vite dev server 代理 `/api` 与 `/usnhub` 到第 7 周真实后端。

## 与 mock 证据的区别

`docs/evidence/2026-W43/frontend/` 的 69 张截图在 `VITE_USE_MOCK=true` 下取得，只用于布局、权限与交互可见性检查。
本目录截图在 `VITE_USE_MOCK=false` 下取得，数据全部来自真实 MySQL + Spring Boot 后端。

## 环境

| 组件 | 配置 |
| --- | --- |
| 后端 | 隔离库启动，`http://127.0.0.1:8080`，MQTT 关闭 |
| 数据库 | MySQL 8.0.45，库 `usn_hub_close`，Flyway V15 |
| 缓存 | Redis 127.0.0.1:6379（登录读取考勤概览所需） |
| 前端 | Vite dev server `http://127.0.0.1:5173`，`VITE_USE_MOCK=false`，代理到 8080 |
| 前端代码 | `w46-frontend-integration` 工作树 commit `f1538b7`；W43 实验记录/采集文件与 `dev@75a5a6f` 逐文件无差异 |

## 账号与数据

- 成员：`W43M1025153705`，角色 MEMBER，项目 `W43-ACCEPT-20261025153552`（id=3）OWNER。
- 真实后端闭环脚本已生成：实验记录 id=5（PUBLISHED）、FILE 计划 id=6 与批次 id=6（COMPLETED）、MANUAL 计划 id=7 与批次 id=7（COMPLETED）、快照 id=4，并转换出项目 id=5。

## 截图清单（18 张，真实 API 模式）

三个视口（1440×900、1280×800、390×844）各覆盖：

1. `/experiment/records`：记录列表真实数据。
2. `/experiment/records/5`：已发布记录详情、发布修订与快照。
3. `/experiment/records/new`：新建记录（固定模板版本入口）。
4. `/projects/3/collection`：项目数据采集计划列表。
5. `/collection/plans/6`：FILE 计划详情与批次。
6. `/collection/batches/6`：已完成批次冻结与快照证据。

原始结果：`e2e-result.json`。

## 自动检查结果

| 检查 | 结果 |
| --- | --- |
| 真实登录（W43M1025153705） | 通过 |
| 三个视口截图 | 18/18 通过 |
| `/api/*`、`/usnhub/*` HTTP 错误 | 0 条 |
| 浏览器 console error | 1 条，为默认 favicon 404，与业务接口无关 |

## 复现方式

```powershell
# 后端（隔离库）
$env:DB_URL='jdbc:mysql://127.0.0.1:3306/usn_hub_close?useSSL=false&serverTimezone=Asia/Shanghai&characterEncoding=utf8'
$env:DB_USERNAME='root'; $env:DB_PASSWORD='<本机密码>'
$env:IOT_MQTT_ENABLED='false'; $env:IOT_COMMAND_TIMEOUT_ENABLED='false'
java -jar backend/target/lab-hub-0.0.1-SNAPSHOT.jar

# 前端
cd frontend
$env:VITE_USE_MOCK='false'; $env:VITE_API_PROXY_TARGET='http://127.0.0.1:8080'
npm run dev -- --port 5173
```

## 接口级闭环

见 `../integration-real-api.md`。
