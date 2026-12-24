# 2026-W51 后端真实 MySQL 验收证据

## 范围

验证硬件版本到 BOM 快照、打板单、序列化规则与裸板批次的真实追溯闭环，以及权限、幂等、并发、故障回滚与备份恢复一致性。

## 环境

- 后端：`backend/target/lab-hub-0.0.1-SNAPSHOT.jar`，端口 8082
- 数据库：MySQL 8 隔离库 `usn_hub_v15_test`；恢复库 `usn_hub_v15_test_recover`
- MQTT：关闭
- 夹具：`scripts/acceptance/w51-bom-fabrication-seed.sql`
- 验收：`scripts/acceptance/w51-bom-fabrication-integration.ps1`

## 六组真实 MySQL 验收

```text
base=http://127.0.0.1:8082 component=1
RESULT pass=24 fail=0
```

覆盖：登录与三角色权限、未认证 401、越权 404、BOM 发布与版本链接、规则创建与伪填字段 400、RANGE/LIST 分批登记、订单满额自动完结、规则首批锁定与不可变、过期 ruleVersion 409、超量 409、并发抢号恰一成功、幂等重放、KEY_REUSED、缺幂等头 400。

## 故障注入与恢复

- 注入点：`usnhub.fabrication.test-fault-point=AFTER_FIRST_SERIAL`（`test` profile）
- 结果：首个序列号写入后返回 500 `FABRICATION_TRANSACTION_FAILED`
- 回滚核对：`lab_fabrication_serial=0`、`lab_fabrication_batch=0`、订单 `produced_quantity=0`、规则未锁定
- 同 `Idempotency-Key` 恢复正常后重试：200 `RECORDED`，序列号 `FJ-0001`
- 重试后核对：订单 `COMPLETED / produced_quantity=1`、规则 `locked=1`、序列号计数 `1`

## 备份恢复一致性

```text
db   orders batches serials rules
src  9      4       6       7
rcv  9      4       6       7
```

订单 `id=9` 在源库与恢复库均为 `COMPLETED / produced_quantity=1`。

## 结论

W51 后端验收通过。前端联调仍需在其分支完成真实 API 与三视口证据。
