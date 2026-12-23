# W50 盘点写入真实 MySQL 验收证据

- 日期：2026-12-23
- 分支：`feature/m04-w03-backend-stocktake-close`
- 后端 jar：`backend/target/lab-hub-0.0.1-SNAPSHOT.jar`
- 隔离库：`usn_hub_v15_test`；恢复库：`usn_hub_v15_test_recover`
- 夹具：`scripts/acceptance/w50-stocktake-seed.sql`（两库管 100/101、普通成员 102、物料 1 三批 A/B/C 各 10，A 有 ACTIVE 预占 3，含三条入库流水）
- HTTP 验收：`scripts/acceptance/w50-stocktake-integration.ps1`

## 结果

| 组 | 结论 | 关键证据 |
|---|---|---|
| 1 错误矩阵 | PASS | 空列表 200；未登录 401；普通成员 403；不存在详情 404；空行/重复批次 400 INVALID_PARAMETER；批次不存在 404 INVENTORY_BATCH_NOT_FOUND；伪填 counterId 400 INVALID_PARAMETER 且无写入 |
| 2 建单/提交/驳回/零差 | PASS | DRAFT v0 → PENDING_REVIEW v1 → 乙驳回 REJECTED v2；自审与代提 403；驳回零调整；零差复核 POSTED 且 0 流水；提交伪填 deltaQuantity 400；复核伪填 reviewerId 400 且单据仍 PENDING_REVIEW v1、reviewerId 为空 |
| 3 并发/重放/汇总 | PASS | keeperB=200 admin=409 恰一赢家；赢家同键重放幂等；同键异请求 409；逐批 8/13/10，汇总 31，预占 3，可用 28；调整 A −2、B +3、C 无 |
| 4 账变/不足/故障 | PASS | 账变 409 STOCKTAKE_BOOK_CHANGED；实盘低于预占 409 INVENTORY_INSUFFICIENT_STOCK；故障注入 500 STOCKTAKE_TRANSACTION_FAILED 且整单回滚（批次/余额/流水/状态/幂等均未变），故障解除后同键重试 200 |
| 5 恢复重算 | PASS | 逐批流水累加 8/13/10；汇总 31/预占 3/可用 28；ACTIVE 剩余分配 A=3、B/C=0；双签身份与时间齐全；调整流水 2 笔且按批次唯一关联 |
| 6 缺头 | PASS | 缺 Idempotency-Key 与缺 If-Match 均 400 INVALID_PARAMETER 且无写入 |

## 复现步骤

1. 重建隔离库并启动后端：
   ```powershell
   # DB_URL 指向 usn_hub_v15_test，IOT_MQTT_ENABLED=false
   java -jar backend/target/lab-hub-0.0.1-SNAPSHOT.jar --server.port=8082
   ```
2. 导入夹具：
   ```powershell
   mysql --host=127.0.0.1 -uroot -p usn_hub_v15_test < scripts/acceptance/w50-stocktake-seed.sql
   ```
3. 运行 HTTP 验收：
   ```powershell
   powershell -NoProfile -ExecutionPolicy Bypass -File scripts/acceptance/w50-stocktake-integration.ps1
   ```
4. 故障注入（第 4 组）：停正常后端，用 `--spring.profiles.active=dev,test --usnhub.stocktake.test-fault-point=AFTER_FIRST_MOVEMENT` 启动，复核非零差单应 500 回滚；停故障后端恢复普通启动后同键重试应 200。
5. 恢复重算（第 5 组）：
   ```powershell
   mysqldump --host=127.0.0.1 -uroot -p --single-transaction --skip-lock-tables usn_hub_v15_test | mysql --host=127.0.0.1 -uroot -p usn_hub_v15_test_recover
   ```
   然后在恢复库按流水重算批次与汇总并核对双签。

## 已知偏差

- 「伪填服务端字段返回 400」已关闭：5 个盘点请求 DTO 增加 `@JsonAnySetter` 局部拒绝未知字段，伪填 `counterId`/`deltaQuantity`/`reviewerId` 均返回 400 `INVALID_PARAMETER` 且不落库，不影响全局 Jackson 行为。
- 第 4 组「账变」用 SQL 直写一条 `ISSUE_OUT` 与一条 `RETURN_IN` 流水模拟合法出库再退回，未走完整领用 API；结论同样覆盖 `currentQuantity` 与 `lastMovementId` 两项账变判定。
