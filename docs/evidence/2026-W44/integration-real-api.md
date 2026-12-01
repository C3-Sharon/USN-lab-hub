# 2026-W44 第 8 周真实前后端联调证据

## 联调基线

- 集成顺序：`origin/dev@75a5a6f` 启动后端，前端 W44 页面以 `VITE_USE_MOCK=false` 代理到该后端。
- 数据库：独立 MySQL 8 隔离库 `usn_hub_close`，Flyway V15，保留 W43 验收账号。
- 后端：`http://127.0.0.1:8080`，MQTT 关闭。
- 前端：`http://127.0.0.1:5173`，`VITE_USE_MOCK=false`。
- 账号：SYSTEM_ADMIN `W43A1025153705`、MEMBER `W43M1025153705`。

## 接口闭环

`scripts/acceptance/w44-component-catalog-integration.ps1` 在隔离库上完整通过：

```text
W44 REAL INTEGRATION PASSED: component=3 candidate=3 media=2
```

覆盖主链路：分类/制造商/型号创建与幂等、重复 MPN 409、MEMBER 对 DRAFT 的 404 与写操作 403、乐观锁冲突、外部候选确认形成不可变快照 v1、手工回退形成 v2、激活后成员可读、图片上传与媒体基础设施字段零泄露、逻辑删除后占位键稳定、匿名 401。

## 脚本修复

当前 `dev` 的媒体校验要求 multipart 文件部分显式声明 `image/png`，原脚本 `Invoke-RestMethod -Form` 只发送通用二进制类型，上传会返回 `MEDIA_TYPE_UNSUPPORTED`。已改为与 W45 一致的 `curl.exe --form "file=@...;type=image/png"`，并修正删除响应不含 `placeholderKey` 的断言，改为从型号详情校验占位键稳定。

## 前端真实页面

- 管理员：`/components`、`/components/new`、`/components/3`、`/components/3/spec-candidates`、`/component-categories`、`/component-manufacturers`。
- 成员：`/components`、`/components/3`（只读 ACTIVE）。
- 三个视口共 24 张截图；`e2e-result.json`：`apiErrors=0`，唯一 console error 为 favicon 404。

## 结论

第 8 周真实前后端与 MySQL 链路可用，元器件目录、规格候选/快照、通用媒体身份与权限边界形成完整闭环。
