# 2026-W49 前端真实联调证据

日期：2026-12-18
分支：`feature/m04-w02-frontend-hardware-version`
契约：`docs/contracts/HARDWARE_PRODUCT_VERSION_API.md`（FROZEN）

## 环境

| 项 | 值 |
|---|---|
| 后端 | `lab-hub-0.0.1-SNAPSHOT.jar`，8080，`IOT_MQTT_ENABLED=false` |
| 前端 | Vite dev 5173，`VITE_USE_MOCK=false`，`VITE_API_PROXY_TARGET=http://localhost:8080` |
| 数据库 | 本机 MySQL 8.0.45，隔离库 `usn_hub_v15_test`，Flyway V17，未触碰业务库 `usn_hub` |
| 媒体目录 | 独立临时目录 `.tmp-w49-media` |

## 结果

`scripts/acceptance/w49-hardware-integration.ps1` 输出：

```text
W49 HARDWARE REAL INTEGRATION: pass=17 fail=1
```

通过的 17 项覆盖：登录、项目成员就绪、产品空列表与创建、重复编号 409、版本草稿创建、PCB 附件上传（含 SHA-256）、发布、附件重下载哈希一致、发布后删附件 409 IMMUTABLE、项目选用版本、幂等精确重放、重复选用 409、未登录 401、MEMBER 发布 403、非参与者读取 404、过期 If-Match 409 STALE_VERSION、归档。

## 已知后端偏差

缺少 `Idempotency-Key` 请求头时，后端返回 500 而非契约要求的 400。根因是 `GlobalExceptionHandler` 未单独处理 `MissingRequestHeaderException`。该偏差不影响前端（前端所有写请求必带该请求头），建议后端单独修复并补一条回归用例。

## 前端运行时验证

- `npm run test:w49`：7 项契约断言全部通过。
- `npm run build`：构建成功。
- 通过 5173 代理访问真实后端：`/usnhub/user/login` 与 `/api/projects/1/hardware-products` 均返回 200，代理链路正常。
