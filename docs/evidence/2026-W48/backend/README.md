# 2026-W48 后端真实验收证据

## 验收边界

- 日期：2026-12-06（Asia/Shanghai）
- 分支：`feature/m04-w01-backend-resource-e2e`
- 数据库：本机 MySQL 8.0.45，独立数据库 `usn_hub_v15_test`
- 服务：test profile，随机端口；MQTT 与指令超时任务关闭
- 账号：SYSTEM_ADMIN、TEACHER、STOCK_KEEPER、MEMBER、无关 MEMBER 五个独立角色
- 安全边界：未连接或修改 `usn_hub` 业务库；文档不记录密码、Token 或个人绝对媒体路径

## E08 故障注入回滚

补齐“领用提交预占”和“资产损坏归还”两个受控注入点后，四个事务分别整体回滚：

- 确认到货：`usnhub.procurement.test-fault-point=AFTER_FIRST_MOVEMENT`
- 确认发放：`usnhub.inventory.issue.test-fault-point=AFTER_FIRST_MOVEMENT`
- 领用提交预占：`usnhub.inventory.issue.test-fault-point=AFTER_SUBMIT_RESERVATION`
- 资产损坏归还：`usnhub.asset.test-fault-point=AFTER_MAINTENANCE_CREATED`

三个故障回滚测试类：

```text
InventoryIssueFaultRollbackIntegrationTest
InventoryIssueSubmitFaultRollbackIntegrationTest
AssetLoanFaultRollbackIntegrationTest
56 tests, 0 failures, 0 errors, 14 skipped
BUILD SUCCESS
```

每次注入都在事务已产生部分写之后抛 500，断言 request/loan/asset/balance/batch/reservation/maintenance 事实整体回滚；关闭注入后恢复路径正常。

## E07/E09 真实 MySQL 幂等与并发

在 `usn_hub_v15_test` 分别重建库后运行：

```text
InventoryIssueApiIntegrationTest
33 tests, 0 failures, 0 errors, 0 skipped

ProcurementReceiptApiIntegrationTest
4 tests, 0 failures, 0 errors, 0 skipped
```

覆盖：到货、领用提交、确认发放的同 key 同内容精确重放；并发领用提交一成功一冲突；双并发确认同一获批发放只有一次扣减与一组发放事实；确认发放与过期竞争；批次重分配与报废并发；并发退回不超量；五角色权限矩阵。

## E11 索引与查询计划

MySQL 8.0.45 上对代表查询的 EXPLAIN（`usn_hub_v15_test`）：

```text
批次 FEFO 选择
type=ref, key=idx_inventory_batch_fefo, rows=1

库存聚合
type=const, key=PRIMARY, rows=1

领用列表筛选
type=range, key=idx_inventory_issue_requester, rows=2

库存流水筛选
type=ref, key=idx_inventory_movement_component, rows=1
```

批次选择命中 `idx_inventory_batch_fefo(component_id,status,expiry_date,create_time,id)`，库存聚合走主键，领用列表命中申请人复合索引，流水筛选命中 `(component_id,occurred_at,id)`。p95 无硬门，耗时作为诊断记录。

## E12 迁移链验证

```text
ProcurementInventoryMigrationTest
InventoryIssuanceMigrationTest
AssetLoanMaintenanceMigrationTest
IotWeek6ReadinessIntegrationTest
10 tests, 0 failures, 0 errors, 2 skipped
BUILD SUCCESS
```

Flyway 空库到 V15 全量迁移已在 `usn_hub_v15_test` 成功应用（V1→V15）；`IotWeek6ReadinessIntegrationTest` 断言应用顺序为 1,2,4,5,6,7,8,9,10,11,12,13,14,15。V13/V14/V15 均为 additive 迁移，旧业务记录、外键、金额、库存/预占、流水和媒体关联按各自迁移测试验证保留。

## E10/E13 权限与资产独立验收

在 `usn_hub_v15_test` 重建库后运行：

```text
AssetApiIntegrationTest
19 tests, 0 failures, 0 errors, 0 skipped
```

覆盖：五角色资产权限矩阵、成本字段对 MEMBER 脱敏、库存转资产与原子流转、借用/交接/损坏归还/维护生命周期，以及资产动作不改变耗材库存或生成耗材发放流水。

## 完整后端测试与打包

```text
Full backend test suite
302 tests, 0 failures, 0 errors, 36 skipped
BUILD SUCCESS

Package (skip tests)
BUILD SUCCESS
```

36 项跳过是既有的外部 MySQL 条件测试，不作为通过证据；E07/E08/E09/E10/E13 相关用例已分别在隔离 MySQL 8 中执行并通过。

## 复现与恢复

1. 创建独立测试数据库 `usn_hub_v15_test`，不复用业务库；配置 MySQL URL、用户名和密码到环境变量。
2. 运行故障回滚测试用 H2 test profile；运行真实 MySQL 用例需设置 `USNHUB_TEST_MYSQL_URL` 为 `jdbc:mysql:...`。
3. 验收脚本 `scripts/acceptance/w48-resource-closure-integration.ps1` 由前端关闭 mock 后与真实后端联调执行。
4. V15 为 additive 迁移，保留表和证据，不执行 down migration。
5. 测试数据库和测试媒体目录在确认不再需要复核后人工清理，不纳入应用自动清理。
