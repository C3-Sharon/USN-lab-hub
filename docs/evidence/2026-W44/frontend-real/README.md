# M03-W01 前端真实后端联调证据（VITE_USE_MOCK=false）

> 分支：`origin/dev@75a5a6f`
>
> 检查日期：2026-12-01
>
> 渲染方式：Playwright 驱动本机 Microsoft Edge，页面由实际 Vue 应用渲染，Vite dev server 代理 `/api` 与 `/usnhub` 到真实后端。

## 与 mock 证据的区别

本目录截图在 `VITE_USE_MOCK=false` 下取得，数据全部来自真实 MySQL + Spring Boot 后端；不是 mock 布局截图。

## 环境

| 组件 | 配置 |
| --- | --- |
| 后端 | 隔离库启动，`http://127.0.0.1:8080`，MQTT 关闭 |
| 数据库 | MySQL 8.0.45，库 `usn_hub_close`，Flyway V15 |
| 前端 | Vite dev server `http://127.0.0.1:5173`，`VITE_USE_MOCK=false`，代理到 8080 |
| 前端代码 | `w46-frontend-integration` 工作树 commit `f1538b7`；W44 元器件/媒体文件与 `dev@75a5a6f` 无差异 |

## 账号与数据

- 管理员：`W43A1025153705`（SYSTEM_ADMIN），可写目录、管理分类/制造商、上传图片。
- 成员：`W43M1025153705`（MEMBER），只读 ACTIVE 型号。
- 真实后端闭环脚本已生成 ACTIVE 型号 id=3、规格候选 id=3、媒体 id=2；删除唯一图片后占位键稳定。

## 截图清单（24 张，真实 API 模式）

管理员三视口各 6 张：目录列表、新建型号、型号详情、规格候选与确认、分类树、制造商管理。
成员三视口各 2 张：目录列表、型号详情（只读）。

原始结果：`e2e-result.json`。

## 自动检查结果

| 检查 | 结果 |
| --- | --- |
| 真实登录（管理员 / 成员） | 通过 |
| 三个视口截图 | 24/24 通过 |
| `/api/*`、`/usnhub/*` HTTP 错误 | 0 条 |
| 浏览器 console error | 1 条，为默认 favicon 404 |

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
