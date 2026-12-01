# 2026-W43 第 7 周真实前后端联调证据

## 联调基线

- 集成顺序：`origin/dev@75a5a6f` 启动后端，前端 W43 页面以 `VITE_USE_MOCK=false` 代理到该后端。
- 数据库：独立 MySQL 8 隔离库 `usn_hub_close`，Flyway V15，保留 W43 验收账号、项目与已发布模板版本。
- 后端：`http://127.0.0.1:8080`，MQTT 关闭。
- 前端：`http://127.0.0.1:5173`，`VITE_USE_MOCK=false`。
- 账号：SYSTEM_ADMIN `W43A1025153705`、MEMBER `W43M1025153705`。

## 接口闭环

`scripts/acceptance/w43-real-integration.ps1` 在隔离库上完整通过：

```text
W43 REAL INTEGRATION PASSED
recordId=5 fileBatchId=6 manualBatchId=7 snapshotId=4 projectId=5
```

覆盖主链路：

1. 创建记录并固定模板版本，生成 revision 1。
2. 作者保存修订；评审人越权 403，旧乐观锁版本 409。
3. FILE 计划 READY 后创建批次，上传 CSV、重复上传复用、预览、映射、确认与幂等重放；追加映射修订后重新确认。
4. 完成 FILE 批次，生成 FULL_BATCH 快照并绑定修订。
5. MANUAL 计划/批次：未完成批次禁止快照；人工观测、更正追加修订、完成后快照、完成批次不可变。
6. 提交、自评 403、导师 CHANGE_REQUEST 生成新修订、成员修改重提、导师 APPROVAL、发布。
7. 从 PUBLISHED 记录转换 PREPARING 项目（项目 id=5）。

## 前端真实页面

- `/experiment/records`、`/experiment/records/5`、`/experiment/records/new`、`/projects/3/collection`、`/collection/plans/6`、`/collection/batches/6` 在三个视口各截图 6 张，共 18 张。
- `e2e-result.json`：`apiErrors=0`，唯一 console error 为 favicon 404。

## 结论

第 7 周真实前后端与 MySQL 链路可用，记录、FILE/MANUAL 采集、不可变快照、导师反馈、发布与转项目形成完整闭环；原有 mock 模式 69 张截图仍只作为布局证据。
