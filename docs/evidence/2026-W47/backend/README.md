# 2026-W47 后端真实验收证据：资产借用与维护、并发与媒体 ACL

## 验收边界

- 日期：2026-12-01（Asia/Shanghai）
- 分支：`feature/m03-w04-backend-asset-loan-maintenance`
- 数据库：本机 MySQL 8.0.45，独立数据库 `usn_hub_w47_b6_test`
- 服务：`dev` profile，RANDOM_PORT；MQTT 与指令超时任务关闭
- 账号：SYSTEM_ADMIN、TEACHER、STOCK_KEEPER、MEMBER、无关 MEMBER 五个独立角色
- 安全边界：未连接或修改 `usn_hub` 业务库；本文档不记录密码、Token 或绝对媒体路径

## 真实 MySQL 结果

`AssetApiIntegrationTest` 与 `AssetMediaApiIntegrationTest` 在隔离 MySQL 库 `usn_hub_w47_b6_test` 上执行：

```text
AssetApiIntegrationTest
Tests run: 19, Failures: 0, Errors: 0, Skipped: 0

AssetMediaApiIntegrationTest
Tests run: 4, Failures: 0, Errors: 0, Skipped: 0
```

其中 2 项 MySQL 门控用例在真实 MySQL 上运行并通过：

- `serializesConcurrentLoanRequestsForSameAssetOnMySql`：两名成员并发申请同一资产，只有一条进行中借用，另一方返回 409 `ASSET_LOAN_ACTIVE_EXISTS`。
- `verifiesFiveRolePermissionMatrixOnMySql`：五个独立账号的公共/项目资产可见性、成本脱敏、无关成员 404、分类管理、交接与退役权限边界。

其余 17 项资产 CRUD、库存转资产、借还、维护、退役/遗失/恢复用例同样在真实 MySQL 上执行并通过；媒体 4 项覆盖上传去重、主图/排序/逻辑删除、项目资产读 ACL 与证据媒体保护。

## 实际缺陷与修复

真实 MySQL 迁移首先在 V15 失败，暴露一个 H2 未捕获的兼容性问题：

- 问题：`lab_asset` 的 `ck_asset_purchase_date` CHECK 使用 `purchase_date <= CURRENT_DATE`，MySQL 8.0.16+ 禁止 CHECK 表达式包含非确定函数 `CURRENT_DATE`（错误码 3814：`An expression of a check constraint 'ck_asset_purchase_date' contains disallowed function: curdate`）。
- 修复：删除该数据库 CHECK。`purchaseDate` 的“不得晚于今天”规则已由 `AssetCreateDTO` / `AssetUpdateDTO` / `AssetFromInventoryDTO` 的 `@PastOrPresent` 应用层校验保证，数据库层无需重复该非确定约束。
- 验证：修复后 Flyway 从 V1 连续迁移到 V15 成功，真实 MySQL 全套资产/媒体用例通过。

该修复必须保留，不得在后续整理中回退。V15 仍为 additive 迁移，未修改 V1-V14。

## 故障回滚说明

W47 资产域没有像 W46 那样的受控故障注入开关。库存转资产（D1）的原子回滚由 H2 集成测试 `fromInventoryConvertsOneUnreservedUnitAndReplays` 覆盖：只扣 1 件未预占量、写唯一 `ASSET_CONVERSION_OUT` 流水与转换命令并回填 `sourceMovementId`，成员越权返回 403，余额与流水追溯断言完整；该用例在真实 MySQL 上同样通过。W45/W46 事实保留由 `AssetLoanMaintenanceMigrationTest` 的 V14→V15 连续迁移断言覆盖。

## 自动化质量门

```text
真实 MySQL 定向：AssetApiIntegrationTest + AssetMediaApiIntegrationTest
Tests run: 23, Failures: 0, Errors: 0, Skipped: 0

H2 完整后端测试套件
Tests run: 268, Failures: 0, Errors: 0, Skipped: 25

Package (-DskipTests)
BUILD SUCCESS
```

25 项跳过均为既有外部 MySQL 条件测试（含本周新增的 2 项资产 MySQL 门控用例），不作为 H2 通过证据；双并发、五账号权限、媒体 ACL 与 V14→V15 迁移已在隔离 MySQL 8 中执行并通过。

## 复现与恢复

1. 创建独立测试数据库 `usn_hub_w47_b6_test`，不复用业务库；将 MySQL URL、用户名和密码写入 `USNHUB_TEST_MYSQL_URL`、`USNHUB_TEST_MYSQL_USERNAME`、`USNHUB_TEST_MYSQL_PASSWORD`。
2. 使用 `test` profile 启动后端到 RANDOM_PORT，并关闭 MQTT 与 IoT 指令超时任务。
3. 资产/媒体测试默认走 H2；设置 `USNHUB_TEST_MYSQL_URL` 为 `jdbc:mysql:...` 时自动启用 2 项 MySQL 门控用例。
4. 验收后正常停止服务，确认临时端口不再监听；V15 为 additive 迁移，不做破坏性 down migration。
5. 测试数据库可在不再需要复核后人工清理，不纳入应用自动清理。

## 前后端联调交接

前端后续必须关闭 mock、使用真实 API 重走五账号权限、项目可见性、成本脱敏、无关成员 404、交接/归还/维护/退役/遗失/恢复关键动作与媒体 ACL，并补齐 1440x900、1280x800、390x844 三视口截图。本文档不代替前端三视口 UI 验收。
