# 实验室资产借用与维护 API 契约

> 状态：REVIEW（前后端书面评审与 D1-D10 负责人确认已完成；W46 专项门恢复待完成）\
> 候选版本：v1.0-draft\
> 提议确认周：第 11 周（2026-W47 / M03-W04）\
> 影响范围：API、权限、前端字段、数据库 V15 候选、通用媒体 `ownerType` additive 扩展\
> 关联周文档：`docs/weekly/2026-W47.md`\
> 前置门：2026-W46 专项门为 `BLOCKED`。本契约可进入书面评审，资产实现须等待 W46 专项门通过。

## 1. 目标、对象边界与非目标

本契约把实验室资产从消耗品库存中独立出来：每件资产有唯一编号、状态、位置、责任人、可选图片、借还记录、维护记录和不可变审计；成员申请借用，库管或管理员确认实物交接与归还验收。

四类对象不得共用一个“出库”流程：

| 对象 | 管理粒度 | 本周动作 | 禁止混用 |
|---|---|---|---|
| 元器件 | 数量、批次 | 继续使用 W46 领用/退回/损耗/报废 | 不创建资产借用单 |
| 模块/开发板 | 默认数量；确认后可一件一号 | D1 候选的一次性库存转资产命令 | 不用 `ISSUE_OUT` 冒充资产化 |
| 实验室资产 | 独立编号 | 借用、归还、维护、退役、遗失 | 不按数量扣减 |
| 自研硬件 | 产品/版本/BOM/打板/装配/板卡实例 | 第 13-15 周实现 | 本周不创建板卡实例 |

明确不做：预约排队、罚款/赔偿会计、采购退款、报销/ERP、自研硬件、MQTT v2、Serial/BLE、Edge Collector、Agent 调控、新中间件、通用对象存储平台、直接修改数据库状态、缓存事实源。

## 2. D1-D10 待负责人确认

本节均为推荐方案，不是已冻结结论。以下 D1-D10 及两项 V15 专项（转换命令表、生成列唯一索引）已于 2026-11-30 由负责人全部确认。

| 决策 | 推荐方案 | 取舍 |
|---|---|---|
| D1 模块/开发板转换 | 保持库存或经 STOCK_KEEPER/SYSTEM_ADMIN 一次性转为独立资产；每次按 `PCS/SET` 的 1 件转换。V15 新增 `asset_conversion_command` 作为流水来源：同事务扣未预占可用量、写 `ASSET_CONVERSION_OUT`（`source_type=ASSET_CONVERSION_COMMAND`、`source_id=该命令 id`）、创建资产并回填 `sourceMovementId`；资产的 `purchaseSource/purchaseRequestId` 由来源批次对应的采购单派生，不能追溯时需负责人指定来源。W47 不支持反向转库存 | 追溯完整；以独立命令表避免资产↔流水循环引用，并受控扩展 W46 流水 CHECK 与并发测试 |
| D2 借用审批 | 不设独立审批层；成员提交 `REQUESTED`，库管/管理员确认实物交接后才成为 `BORROWED` | 流程短；贵重资产若需审批应后续版本化策略，不在本周临时加角色 |
| D3 预约/排队 | 不支持；同一资产同一时刻只允许一条进行中借用，重复申请返回 409 | 一致性简单；暂不满足未来预约场景 |
| D4 逾期/损坏/遗失 | 只记录事实、原因、媒体和责任人，不生成应收款/罚款；逾期由数据库时间派生；遗失由管理员状态动作处理 | 可审计但不承担会计语义 |
| D5 维护完成去向 | 不新增“待检”资产状态；完成动作本身包含验收，结果为 `IN_STOCK` 或经管理员确认 `RETIRED`；取消回 `IN_STOCK` | 状态较少；验收必须是完成命令的必填内容 |
| D6 资产编号/来源 | `AST-{YYYY}-{6位序号}`，创建后不可修改、全局唯一；允许 PURCHASE/DONATION/TRANSFER/SELF_BUILT/OTHER，外部/捐赠资产可建档 | 统一编号；外部来源须保留说明而不伪造采购单 |
| D7 分类 | 建立独立 `AssetCategory`，不复用元器件分类 | 避免分类语义和权限串联；增加一组小型 CRUD |
| D8 成本/来源/发票可见性 | SYSTEM_ADMIN/TEACHER/STOCK_KEEPER 可见采购价格与来源；MEMBER 和仅凭项目角色者不返回这些字段；发票继续沿用 W45 owner ACL | 防成本泄露；老师保留监督只读能力 |
| D9 项目关联 | `projectId` 只扩展可见范围和上下文，不授予资产管理、交接、维护或退役权 | 复用项目 ACL，不把项目角色升级成全局资产管理员 |
| D10 V15 | 仅 additive 新建资产/分类/借用/维护/审计表，扩展媒体 ownerType 与必要库存流水 CHECK；不得修改 V1-V14 文件、覆盖 W45 入库或 W46 领用事实 | 数据保留优先；真实 MySQL 迁移和回滚演练是实现门 |

## 3. 资产与分类字段

以下均为 REVIEW 候选字段；负责人确认前不得标记 FROZEN。

### 3.1 `Asset`

| 字段 | 类型 | 必填 | 长度/约束 | 空值语义 | 样例 |
|---|---|---|---|---|---|
| `id` | long | 自动 | 主键 | 不可空 | `9001` |
| `assetNo` | string | 自动 | 4-32；全局唯一；创建后不可改 | 不可空 | `AST-2026-000231` |
| `name` | string | 是 | 2-120 | 不可空 | `RIGOL DS1054Z 示波器` |
| `categoryId` | long | 是 | 必须为 ACTIVE 资产分类 | 不可空 | `21` |
| `categoryName` | string | 响应 | 分类名称快照/联表展示 | 不可空 | `示波器` |
| `model` | string | 否 | 1-120 | 未知为 null，不用空串 | `DS1054Z` |
| `serialNo` | string | 否 | 1-120；非空值规范化后唯一；V15 增加可空 `normalized_serial_no` 列 + 唯一索引（多个 NULL 允许） | 无厂商序列号为 null | `DS1ZA...` |
| `location` | string | 是 | 1-200 | 不可空 | `A201-仪器柜-03` |
| `status` | enum | 自动 | 见 §4 | 不可空 | `IN_STOCK` |
| `availability` | enum | 响应 | AVAILABLE/HELD_FOR_HANDOVER/BORROWED/MAINTENANCE/RETIRED/LOST | 不可空 | `AVAILABLE` |
| `responsibleUserId` | long | 是 | 有效用户；停用不抹历史 | 不可空 | `12` |
| `responsibleUserName` | string | 响应 | 展示字段 | 不可空 | `李老师` |
| `purchaseSource` | enum | 是 | PURCHASE/DONATION/TRANSFER/SELF_BUILT/OTHER | 不可空 | `PURCHASE` |
| `purchaseSourceNote` | string | 条件 | 非 PURCHASE 时 1-500 | PURCHASE 可空 | `校友捐赠` |
| `purchaseRequestId` | long | 否 | W45 采购关联；只有 PURCHASE 可填 | 无关联采购为 null | `501` |
| `purchaseDate` | date | 否 | `YYYY-MM-DD`，不得晚于当前日期 | 未知为 null | `2026-09-10` |
| `purchasePrice` | decimal(19,2) | 否 | >=0；CNY；按权限返回 | 未知/无价为 null | `2399.00` |
| `projectId` | long | 否 | 必须为可见有效项目 | 公共实验室资产为 null | `10` |
| `projectName` | string | 响应 | 展示字段 | 未关联为 null | `智能气象站` |
| `sourceInventoryBatchId` | long | 否 | 仅 D1 库存转资产 | 非转换创建为 null | `8801` |
| `sourceMovementId` | long | 否 | 指向唯一 `ASSET_CONVERSION_OUT` | 非转换创建为 null | `9901` |
| `mediaIds` | array<long> | 响应/写入 | 最多 5 个 READY 的 ASSET 图片 | 无图为 `[]` | `[701,702]` |
| `primaryMediaId` | long | 否 | 必须属于本资产且 READY | 无图为 null | `701` |
| `imageState` | enum | 响应 | READY/PLACEHOLDER | 不可空 | `READY` |
| `placeholderKey` | string | 响应 | `asset:{categoryCode}:{firstAlphaNumeric(assetNo)}` | 有主图可为 null | `asset:OSCILLOSCOPE:A` |
| `notes` | string | 否 | 0-2000 | 无备注为 null | `探头 4 支` |
| `version` | int | 自动/写入 | 从 1 开始；每次可变事实更新 +1 | 不可空 | `3` |
| `createdBy/updatedBy` | long | 自动 | 操作者 | 不可空 | `1` |
| `createTime/updateTime` | datetime | 自动 | ISO 8601，Asia/Shanghai 展示 | 不可空 | `2026-11-25T10:00:00+08:00` |

`assetNo`、已有借还/维护/审计记录、来源批次与来源流水不可编辑或物理删除。普通成员响应必须把 `purchaseSource`、`purchaseSourceNote`、`purchaseRequestId`、`purchaseDate`、`purchasePrice` 和采购附件相关字段置为 null 或从专用成员 VO 中省略；不得先返回再由前端隐藏。

`serialNo` 的唯一性由 V15 的可空 `normalized_serial_no` 唯一索引保证，多个空序列号互不冲突；创建/编辑时后端规范化后落列，不依赖先查后插。

### 3.2 `AssetCategory`

| 字段 | 类型 | 必填 | 约束 | 样例 |
|---|---|---|---|---|
| `id` | long | 自动 | 主键 | `21` |
| `code` | string | 是 | `[A-Z][A-Z0-9_]{1,31}`；全局唯一；创建后不可改 | `OSCILLOSCOPE` |
| `name` | string | 是 | 2-60；同层唯一 | `示波器` |
| `parentId` | long | 否 | 最多 2 级；父级需 ACTIVE | null |
| `status` | enum | 自动 | ACTIVE/INACTIVE | `ACTIVE` |
| `sortOrder` | int | 是 | 0-9999 | `10` |
| `version` | int | 自动/写入 | 乐观锁 | `1` |
| 审计字段 | — | 自动 | 创建/更新人和时间 | — |

分类只停用/恢复，不物理删除；存在 IN_STOCK/BORROWED/MAINTENANCE 资产时不能停用。

## 4. 资产状态机

### 4.1 状态定义

| 状态 | 语义 | 可借用 |
|---|---|---|
| `IN_STOCK` | 实物仍在库；只有没有进行中借用/维护时才可新借 | 条件可用 |
| `BORROWED` | 已确认交接给借用人 | 否 |
| `MAINTENANCE` | 已登记待处理或处理中 | 否 |
| `RETIRED` | 已退役，终态 | 否 |
| `LOST` | 遗失/待处理；仅管理员可恢复 | 否 |

禁止使用 `OUT/IN`。资产状态不能由通用 PUT 任意赋值，只能由下列命令条件更新。待交接申请期间实物状态仍为 IN_STOCK，但派生 `availability=HELD_FOR_HANDOVER`，不得把状态文字单独当作可借判断：

```text
IN_STOCK --confirm-handover--> BORROWED
BORROWED --confirm-return(NORMAL)--> IN_STOCK
BORROWED --confirm-return(DAMAGED/MISSING_PARTS)--> MAINTENANCE
IN_STOCK --create-maintenance--> MAINTENANCE
MAINTENANCE --complete(IN_STOCK)--> IN_STOCK
MAINTENANCE --complete(RETIRED, SYSTEM_ADMIN)--> RETIRED
MAINTENANCE --cancel--> IN_STOCK
IN_STOCK --retire(SYSTEM_ADMIN)--> RETIRED
IN_STOCK/BORROWED --mark-lost(SYSTEM_ADMIN)--> LOST
LOST --recover(SYSTEM_ADMIN, disposition=IN_STOCK)--> IN_STOCK
LOST --recover(SYSTEM_ADMIN, disposition=MAINTENANCE)--> MAINTENANCE
```

借出中禁止直接创建/开始维护或退役；必须先完成实物归还。唯一例外是管理员专用遗失处理：BORROWED→LOST 与借用单→LOST 在同一事务完成。维护中的资产不能直接退役，必须通过维护完成结果进入 RETIRED。`RETIRED` 不恢复；`LOST` 恢复必须填写原因、位置、检查结果与 `disposition`（IN_STOCK/MAINTENANCE）。损坏归还的确认事务先结束借用保管，再原子创建维护记录，因此不存在“BORROWED 同时 MAINTENANCE”。

## 5. 借用与归还

### 5.1 `AssetLoan`

| 字段 | 类型 | 必填 | 约束 |
|---|---|---|---|
| `id/loanNo` | long/string | 自动 | `LOAN-{YYYYMMDD}-{6位}`；唯一 |
| `assetId/assetNo/assetName` | long/string | 自动 | 提交时冻结展示快照 |
| `borrowerUserId/borrowerName` | long/string | 自动 | 发起人；管理员代办时仍明确 borrower |
| `projectId/projectName` | long/string | 否 | 必须与资产可见范围兼容 |
| `purpose` | string | 是 | 2-500 |
| `dueAt` | datetime | 是 | 必须晚于当前数据库时间；推荐最长 90 天，待 D2 确认 |
| `status` | enum | 自动 | REQUESTED/BORROWED/RETURN_REQUESTED/RETURNED/CANCELED/LOST |
| `overdue` | boolean | 响应 | `status in (BORROWED,RETURN_REQUESTED) && DB_NOW > dueAt` 派生，不人工写 |
| `handoverCondition` | string | 条件 | 确认交接时 1-1000 |
| `handoverMediaIds` | array<long> | 否 | 最多 5 张，继承借用 ACL |
| `handedOverBy/handedOverAt` | long/datetime | 条件 | 确认交接后必有 |
| `returnReportedCondition` | enum | 条件 | NORMAL/DAMAGED/MISSING_PARTS |
| `returnNote` | string | 条件 | 损坏/缺件时 2-1000，正常可空 |
| `returnMediaIds` | array<long> | 否 | 最多 5 张 |
| `returnRequestedAt` | datetime | 条件 | 发起归还后必有 |
| `acceptedCondition` | enum | 条件 | NORMAL/DAMAGED/MISSING_PARTS；库管验收事实 |
| `acceptedNote` | string | 条件 | 与申报不一致或非正常时必填 |
| `acceptedBy/acceptedAt` | long/datetime | 条件 | 确认归还后必有 |
| `cancelReason/canceledBy/canceledAt` | mixed | 条件 | 取消时必有 |
| `version` | int | 自动/写入 | 乐观锁 |
| 审计字段 | — | 自动 | 创建/更新时间 |

同一资产只允许一条进行中借用，进行中定义为 `REQUESTED/BORROWED/RETURN_REQUESTED`；`RETURNED/CANCELED/LOST` 为借用终态。V15 必须用生成列唯一索引保证：`active_loan_asset_id = IF(status IN ('REQUESTED','BORROWED','RETURN_REQUESTED'), asset_id, NULL)` 加唯一索引（MySQL 无过滤唯一索引，多个 NULL 不冲突）；进行中维护同理 `IF(status IN ('CREATED','IN_PROGRESS'), asset_id, NULL)`。不得只靠“先查后插”。

### 5.2 动作与资产状态变化

| 动作 | 发起人 | 前置 | 借用结果 | 资产结果 |
|---|---|---|---|---|
| 创建申请 | 可见资产的 MEMBER/TEACHER/STOCK_KEEPER/SYSTEM_ADMIN | 资产 IN_STOCK 且无进行中借用/维护 | REQUESTED | 不变 |
| 取消 | 借用人；SYSTEM_ADMIN | REQUESTED | CANCELED | 不变 |
| 确认交接 | STOCK_KEEPER/SYSTEM_ADMIN | REQUESTED、assetVersion/loanVersion 匹配 | BORROWED | IN_STOCK→BORROWED |
| 发起归还 | 借用人；STOCK_KEEPER/SYSTEM_ADMIN 代办 | BORROWED | RETURN_REQUESTED | 仍 BORROWED |
| 确认归还 | STOCK_KEEPER/SYSTEM_ADMIN | RETURN_REQUESTED、版本匹配 | RETURNED | 正常→IN_STOCK；异常→MAINTENANCE |
| 标记遗失 | SYSTEM_ADMIN | IN_STOCK（不带 loan）或 BORROWED（带 loanId/loanVersion）、版本匹配、reason 必填 | LOST | IN_STOCK/BORROWED→LOST |

逾期不自动结束借用，也不自动改变资产状态；列表和详情用数据库时间计算 `overdue/overdueDurationMinutes`。逾期归还沿用同一归还流程并在审计中记录逾期时长。

### 5.3 必验流程

1. 正常：申请→交接→归还申请→正常验收，资产最终 IN_STOCK。
2. 空列表：`items=[]/total=0`，不返回 404。
3. 重复借用：已有 REQUESTED/BORROWED/RETURN_REQUESTED 时返回 409 `ASSET_LOAN_ACTIVE_EXISTS`。
4. 越权：无关项目成员查看受限资产/借用统一 404；MEMBER 确认交接返回 403。
5. 逾期归还：仍可发起/确认，响应 `overdue=true` 并写审计，不生成费用。
6. 损坏/缺件：归还说明必填；确认后借用 RETURNED、资产 MAINTENANCE，并生成不可覆盖维护记录。

## 6. 维护

### 6.1 `AssetMaintenance`

| 字段 | 类型 | 必填 | 约束 |
|---|---|---|---|
| `id/maintenanceNo` | long/string | 自动 | `MNT-{YYYYMMDD}-{6位}`；唯一 |
| `assetId/assetNo/assetName` | mixed | 自动 | 资产快照 |
| `type` | enum | 是 | REPAIR/MAINTENANCE/INSPECTION（维修/保养/巡检） |
| `status` | enum | 自动 | CREATED/IN_PROGRESS/COMPLETED/CANCELED |
| `reportedBy/reportedAt` | long/datetime | 自动 | 报修/登记人和时间 |
| `assignedToUserId/assignedToName` | mixed | 否 | 处理人；开始时必填 |
| `problemDescription` | string | 是 | 2-2000 |
| `startedBy/startedAt` | mixed | 条件 | 开始后必有 |
| `completedBy/completedAt` | mixed | 条件 | 完成后必有 |
| `cost` | decimal(19,2) | 否 | >=0，CNY；只记录，不生成会计凭证 |
| `result` | enum | 条件 | REPAIRED/MAINTAINED/PASSED/UNREPAIRABLE/NO_FAULT |
| `completionDisposition` | enum | 条件 | IN_STOCK/RETIRED |
| `resultNote` | string | 条件 | 完成时 2-2000 |
| `mediaIds` | array<long> | 否 | 最多 10 张，维修前后证据 |
| `cancelReason` | string | 条件 | 取消时 2-500 |
| `sourceLoanId` | long | 否 | 损坏归还自动产生时关联 |
| `version` | int | 自动/写入 | 乐观锁 |
| 审计字段 | — | 自动 | 创建/更新时间 |

创建维护记录要求资产为 IN_STOCK，并在同事务把资产置为 MAINTENANCE；损坏归还是唯一从 BORROWED 原子创建维护记录的入口。`start` 只接受 CREATED，指定处理人；`complete` 只接受 IN_PROGRESS；`cancel` 只接受 CREATED，已开始的维护不得删除或用取消抹掉，需完成并记录结果。所有记录追加保留，不可覆盖或物理删除，同一资产最多一条 CREATED/IN_PROGRESS 维护。

维护 `complete` 的去向 `completionDisposition`：STOCK_KEEPER 只能提交 `IN_STOCK`，`RETIRED` 仅 SYSTEM_ADMIN 可提交。

## 7. 权限与可见范围

| 操作 | SYSTEM_ADMIN | TEACHER | STOCK_KEEPER | MEMBER | GUEST |
|---|---|---|---|---|---|
| 查看公共/可见项目资产 | 全部 | 全部只读 | 全部 | 公共 + 参与项目 | 不可 |
| 查看采购价格/来源 | 可 | 可 | 可 | 不可 | 不可 |
| 查看采购发票 | 沿用 W45 ACL | 沿用 W45 ACL | 沿用 W45 ACL | 不因资产图片放宽 | 不可 |
| 创建/编辑资产与分类 | 可 | 不可 | 可 | 不可 | 不可 |
| 发起/取消本人借用 | 可 | 可 | 可 | 可 | 不可 |
| 确认交接/确认归还 | 可 | 不可 | 可 | 不可 | 不可 |
| 发起归还 | 可 | 可（本人） | 可代办 | 可（本人） | 不可 |
| 登记维护/报修 | 可 | 可 | 可 | 可见资产可报修 | 不可 |
| 开始/完成/取消维护 | 可 | 不可 | 可（complete 仅 IN_STOCK） | 不可 | 不可 |
| 标记遗失/恢复/退役 | 可 | 不可 | 不可 | 不可 | 不可 |
| 库存转资产 | 可 | 不可 | 可 | 不可 | 不可 |

`projectId=null` 的公共实验室资产对全部登录成员可见；有关联项目的资产对项目成员、TEACHER、STOCK_KEEPER、SYSTEM_ADMIN 可见。项目 OWNER/MAINTAINER 只扩展可见性，不扩展创建、编辑、交接、维护、成本或退役权限。不存在与不可见统一返回资源专用 404，列表 `total` 必须先按权限收敛。

## 8. 并发、幂等与审计

### 8.1 乐观锁与条件更新

- 所有资产可变命令携带 `assetVersion`；借用命令携带 `loanVersion`；维护命令携带 `maintenanceVersion`。
- 条件更新必须同时匹配 id、version 和当前状态；零行更新返回 409 `VERSION_CONFLICT` 或稳定状态冲突，不得自动覆盖。
- 确认交接锁定顺序建议：幂等记录→asset→loan；确认归还：幂等→asset→loan→待生成 maintenance；维护：幂等→asset→maintenance。D1 转换按 W46 `balance→batch` 顺序锁库存，再写 `ASSET_CONVERSION_OUT` 与 `asset_conversion_command`，最后创建 asset 并回填 `sourceMovementId`，不得反向取锁。
- 同一资产的进行中借用和进行中维护由数据库唯一约束兜底；维护与借用竞争只允许一个事务成功。

### 8.2 幂等

创建资产/分类、库存转资产、借用申请、确认交接、发起/确认归还、取消、创建/开始/完成/取消维护、退役、遗失和恢复均要求 8-128 字符 `Idempotency-Key`。作用域为 `actorId + method + canonicalPath + key`：同 key/同请求摘要精确重放首次状态与事实 ID；同 key 换请求返回 409 `IDEMPOTENCY_KEY_REUSED`。`canonicalPath` 指规范化后的资源路径（如 `/api/assets/{id}`），不含查询串；实现须与现有 `lab_request_idempotency` 的 operation 归一化一致。

### 8.3 冲突语义

| 场景 | HTTP/reason | 结果 |
|---|---|---|
| 过期 version | 409 `VERSION_CONFLICT` | 返回 currentVersion，前端刷新 |
| 两人并发申请同资产 | 一方成功；另一方 409 `ASSET_LOAN_ACTIVE_EXISTS` 或 `ASSET_CONCURRENT_CONFLICT` | 只有一条进行中借用 |
| 交接与维护创建竞争 | 一方成功；另一方 409 `ASSET_STATE_CONFLICT` | 不出现 BORROWED+MAINTENANCE |
| 重复同 key | 精确重放 | 不重复写交接/审计/状态 |
| 同 key 不同请求 | 409 `IDEMPOTENCY_KEY_REUSED` | 不产生新事实 |

涉及多实体的写操作（confirm-handover 更新 loan+asset、confirm-return 更新 loan+asset 并可能新建 maintenance）在 409 冲突响应中必须返回所有受影响实体的 currentVersion，前端一次性刷新全部实体，禁止半刷新。

### 8.4 审计

每次创建/编辑、借出、归还、维护、退役、遗失、恢复和库存转资产都追加 `AssetAuditEvent`：`id/assetId/eventType/actorId/actorName/occurredAt/reason/beforeStatus/afterStatus/projectId/loanId/maintenanceId/requestId/idempotencyKeyHash`。审计不可修改/删除，不保存 Token 或原始幂等键；业务记录与审计在同一事务提交。

## 9. 媒体

复用 W44 `mediaId`、文件校验、安全展示版本和 owner ACL，不新建对象存储、不暴露供应商字段。V15 候选只 additive 扩展 `ownerType=ASSET`；借用交接、归还和维护通过关联表引用该资产名下媒体，不新增 `ASSET_LOAN/ASSET_MAINTENANCE` ownerType，不得用 ASSET 图片 owner 绕过借用/维护可见性。

- 资产图库最多 5 张 READY 图片；借还/维护证据按各记录上限管理且不计入图库上限。上传图库首图自动主图，`sortOrder` 0-9999。
- 替换创建新 mediaId 并逻辑删除旧媒体；删除主图后选择最小 sortOrder 的 READY 图片，无图回确定性占位。
- 已被借还或维护事实引用的证据媒体不可删除或替换；更正只能追加新 mediaId 和更正审计，避免历史记录指向被覆盖内容。
- 借用/维护证据媒体不新增 ownerType，统一归属 `ASSET` 名下媒体；借还/维护通过 `asset_loan_media` / `asset_maintenance_media` 关联表引用 asset mediaId，关联表加 `(loanId,mediaId)` / `(maintenanceId,mediaId)` 唯一约束；被任一关联引用的媒体不可删除或替换。
- 图片可选；无图不创建媒体记录，不调用外部图片服务。
- 只有 SYSTEM_ADMIN/STOCK_KEEPER 可管理资产图库；可见资产的登录用户可读内容。
- 图片 ACL 只决定图片读取，绝不扩大采购价格、来源或发票 ACL。

## 10. API 草案（REVIEW）

下表均为草案路径；评审与负责人确认前不得作为 FROZEN 实现依据。响应沿用 `{code,msg,reason,data}`。

### 10.1 资产与分类

| 方法 | 路径 | 请求/响应重点 | 幂等/版本 |
|---|---|---|---|
| GET | `/api/assets` | page/pageSize、categoryId/status/projectId/responsibleUserId/keyword/sortBy/sortOrder；返回 `items/page/pageSize/total` | — |
| POST | `/api/assets` | §3.1 可写字段；返回完整 Asset | key |
| POST | `/api/assets/from-inventory` | batchId、name/category/location/responsible/project；不接收 batchVersion（服务端 `SELECT ... FOR UPDATE` 锁 balance→batch 后条件扣减未预占可用量） | key |
| GET | `/api/assets/{assetId}` | 权限收敛后的详情 | — |
| PUT | `/api/assets/{assetId}` | 可编辑字段 + assetVersion | key + version |
| POST | `/api/assets/{assetId}/retire` | assetVersion、reason | key + version |
| POST | `/api/assets/{assetId}/mark-lost` | assetVersion、reason；BORROWED 时另带 loanId/loanVersion | key + version |
| POST | `/api/assets/{assetId}/recover` | assetVersion、disposition(IN_STOCK/MAINTENANCE)、reason、location、inspectionNote | key + version |
| GET/POST | `/api/asset-categories` | 分类树/创建 | POST key |
| PUT | `/api/asset-categories/{id}` | name/sortOrder/version | key + version |
| POST | `/api/asset-categories/{id}/deactivate|restore` | version、reason | key + version |

资产列表排序白名单：`assetNo/name/status/updateTime/purchaseDate/location`，默认 `updateTime DESC,id DESC`；page 默认 1，pageSize 默认 20、最大 100；keyword 长度 1-80，只查 assetNo/name/model/serialNo。

### 10.2 借还

| 方法 | 路径 | 请求重点 | 成功结果 |
|---|---|---|---|
| GET/POST | `/api/asset-loans` | 列表筛选；创建含 assetId/purpose/dueAt/projectId | REQUESTED |
| GET | `/api/asset-loans/{loanId}` | 详情、overdue 派生 | AssetLoan |
| POST | `/api/asset-loans/{loanId}/cancel` | loanVersion、reason | CANCELED |
| POST | `/api/asset-loans/{loanId}/confirm-handover` | loanVersion、assetVersion、condition、mediaIds | loan BORROWED + asset BORROWED |
| POST | `/api/asset-loans/{loanId}/request-return` | loanVersion、condition、note、mediaIds | RETURN_REQUESTED |
| POST | `/api/asset-loans/{loanId}/confirm-return` | loanVersion、assetVersion、acceptedCondition、acceptedNote、mediaIds | RETURNED + asset IN_STOCK/MAINTENANCE |

列表筛选：status、assetId、borrowerUserId、projectId、overdue、dueAt 范围、keyword；排序白名单 `createTime/updateTime/dueAt/loanNo/status`。

### 10.3 维护与图片

| 方法 | 路径 | 请求重点 | 成功结果 |
|---|---|---|---|
| GET/POST | `/api/asset-maintenances` | 筛选；创建含 assetId/type/problemDescription/mediaIds/assetVersion | CREATED + asset MAINTENANCE |
| GET | `/api/asset-maintenances/{id}` | 详情 | AssetMaintenance |
| POST | `/api/asset-maintenances/{id}/start` | version、assetVersion、assignedToUserId、note | IN_PROGRESS |
| POST | `/api/asset-maintenances/{id}/complete` | version、assetVersion、cost/result/disposition/resultNote/mediaIds | COMPLETED + asset IN_STOCK/RETIRED |
| POST | `/api/asset-maintenances/{id}/cancel` | version、assetVersion、reason | CANCELED + asset IN_STOCK |
| POST/GET | `/api/assets/{assetId}/images` | multipart 上传/列表 | MediaObject |
| POST | `/api/assets/{assetId}/images/{mediaId}/replacement` | 替换 | 新 mediaId |
| PUT | `/api/assets/{assetId}/images/{mediaId}/primary` | assetVersion/mediaVersion | 新主图 |
| PUT | `/api/assets/{assetId}/images/order` | assetVersion、完整 mediaId/sortOrder | 新顺序 |
| DELETE | `/api/assets/{assetId}/images/{mediaId}` | assetVersion/mediaVersion | 逻辑删除 |

### 10.4 错误 reason 草案

- 400：`INVALID_PARAMETER / ASSET_CATEGORY_INVALID / ASSET_SERIAL_NO_INVALID / ASSET_DUE_AT_INVALID / ASSET_RETURN_CONDITION_REQUIRED / ASSET_MAINTENANCE_RESULT_REQUIRED / ASSET_MAINTENANCE_DISPOSITION_INVALID`
- 403：`ASSET_OPERATION_DENIED / ASSET_HANDOVER_DENIED / ASSET_MAINTENANCE_DENIED / ASSET_RETIRE_DENIED`
- 404：`ASSET_NOT_FOUND / ASSET_CATEGORY_NOT_FOUND / ASSET_LOAN_NOT_FOUND / ASSET_MAINTENANCE_NOT_FOUND`；不存在与不可见相同
- 409：`VERSION_CONFLICT / IDEMPOTENCY_KEY_REUSED / ASSET_NO_DUPLICATE / ASSET_SERIAL_NO_DUPLICATE / ASSET_STATE_CONFLICT / ASSET_LOAN_ACTIVE_EXISTS / ASSET_LOAN_INVALID_TRANSITION / ASSET_MAINTENANCE_ACTIVE_EXISTS / ASSET_MAINTENANCE_INVALID_TRANSITION / ASSET_CONCURRENT_CONFLICT / ASSET_INVENTORY_RESERVED_STOCK_PROTECTED`
- 500：`ASSET_TRANSACTION_FAILED / ASSET_LOAN_TRANSACTION_FAILED / ASSET_MAINTENANCE_TRANSACTION_FAILED`；不得暴露 SQL、锁、表名、路径

### 10.5 代表请求/响应草案

创建资产：

```http
POST /api/assets
Idempotency-Key: 01J-ASSET-CREATE-001

{"name":"RIGOL DS1054Z 示波器","categoryId":21,"model":"DS1054Z","serialNo":"DS1ZA000001","location":"A201-仪器柜-03","responsibleUserId":12,"purchaseSource":"PURCHASE","purchaseDate":"2026-09-10","purchasePrice":2399.00,"projectId":null,"notes":"探头 4 支"}
```

```json
{"code":200,"msg":"操作成功","reason":null,"data":{"id":9001,"assetNo":"AST-2026-000231","name":"RIGOL DS1054Z 示波器","status":"IN_STOCK","availability":"AVAILABLE","primaryMediaId":null,"imageState":"PLACEHOLDER","placeholderKey":"asset:OSCILLOSCOPE:A","version":1}}
```

申请与确认交接：

```http
POST /api/asset-loans
Idempotency-Key: 01J-LOAN-REQUEST-001

{"assetId":9001,"purpose":"电源纹波测量","dueAt":"2026-12-05T18:00:00+08:00","projectId":10}
```

```http
POST /api/asset-loans/3001/confirm-handover
Idempotency-Key: 01J-HANDOVER-001

{"loanVersion":1,"assetVersion":1,"condition":"主机、探头 4 支、电源线完好","mediaIds":[7101]}
```

成功响应必须同时返回最新两个版本：

```json
{"code":200,"msg":"交接已确认","reason":null,"data":{"loanId":3001,"loanNo":"LOAN-20261129-000031","loanStatus":"BORROWED","loanVersion":2,"assetId":9001,"assetStatus":"BORROWED","assetVersion":2,"overdue":false}}
```

损坏归还：

```http
POST /api/asset-loans/3001/confirm-return
Idempotency-Key: 01J-RETURN-001

{"loanVersion":3,"assetVersion":2,"acceptedCondition":"DAMAGED","acceptedNote":"CH1 BNC 接口松动，已收回全部附件","mediaIds":[7201,7202]}
```

```json
{"code":200,"msg":"归还已验收并转维护","reason":null,"data":{"loanStatus":"RETURNED","loanVersion":4,"assetStatus":"MAINTENANCE","assetVersion":3,"maintenanceId":4001,"maintenanceStatus":"CREATED"}}
```

版本冲突：

```json
{"code":409,"msg":"资产已被他人更新，请刷新后重试","reason":"VERSION_CONFLICT","data":{"assetId":9001,"currentVersion":3,"traceId":"8b59..."}}
```

## 11. UI 页面与状态

| 页面 | 主要内容 |
|---|---|
| 资产列表 `/assets` | 稳定筛选、表格/移动列表、状态/位置/责任人/可用性、创建入口 |
| 资产详情 `/assets/{id}` | 主图/占位、基本信息、借用时间线、维护记录、审计与权限动作 |
| 资产创建/编辑 | 字段校验、来源/项目/图片、version 冲突 |
| 借用队列 `/asset-loans` | 本人申请、待交接、借出中、待归还、逾期筛选 |
| 归还确认 | 申报与验收状况对比、媒体、损坏转维护结果 |
| 维护记录 `/asset-maintenances` | CREATED/处理中/完成历史、费用脱敏、结果与媒体 |
| 分类管理 `/asset-categories` | 独立分类树、停用/恢复 |

所有关键页面必须覆盖：`loading`、`empty`、`error`（reason/traceId/重试）、`permission`（404/无按钮/成本零泄露）、`success`、`conflict`（刷新对比，不自动覆盖）、`overdue`、`maintenance`、`unavailable`。无图使用固定尺寸确定性占位；页面是高密度工作台，不做营销 Hero、玻璃拟态或装饰性卡片堆叠。

固定视口：`1440×900`、`1280×800`、`390×844`。截图至少覆盖资产列表/详情、申请/交接、归还正常与损坏、维护中/完成、空/错误/权限/冲突/逾期/不可用；不能只用 CSS 静态断言或整图哈希。

## 12. V15 数据保留与实现前置门

V15 候选只能 additive：新建 `asset_category/asset/asset_loan/asset_maintenance/asset_audit`、证据媒体关联 `asset_loan_media/asset_maintenance_media`，以及 D1 确认后的 `asset_conversion_command`；为 asset 增加可空 `normalized_serial_no` 唯一索引；为 asset_loan/asset_maintenance 增加生成列唯一索引（唯一进行中约束）；扩展通用媒体 ownerType 为 ASSET；若 D1 确认，受控重建库存流水 CHECK 以加入 `ASSET_CONVERSION_OUT`（`source_type=ASSET_CONVERSION_COMMAND`）。这些改动只在 V15 新迁移内做 DROP+ADD，不修改 V1-V14 文件。不得删除/合并/重写 W45 `PROCUREMENT_RECEIPT_IN`、W46 `ISSUE_OUT/RETURN_IN/LOSS_OUT/SCRAP_OUT`、余额、批次、预占、发放或退回事实。

后端实现前必须展示并由负责人确认：表/索引/唯一进行中约束、固定锁序、DDL 失败恢复、V1→V15 与含真实 V14 事实的 V14→V15 保留验证。W46 专项门未 VERIFIED 时，不得创建 V15 或资产实现分支。

## 13. 独立验收脚本候选

1. 五账号登录：SYSTEM_ADMIN、TEACHER、STOCK_KEEPER、MEMBER、无关 MEMBER。
2. 创建公共资产和项目资产各一件；普通成员看不到价格/来源/发票，无关成员访问项目资产为 404。
3. 同一资产两名成员并发申请，只允许一条进行中借用。
4. MEMBER 申请后资产仍 IN_STOCK；STOCK_KEEPER 确认交接后原子变为 BORROWED；同 key 重放不重复。
5. BORROWED 状态直接创建维护/退役返回 409；维护与交接竞争只有一方成功。
6. 正常归还后资产 IN_STOCK；逾期归还保留 overdue 审计但不生成费用。
7. 损坏归还后借用 RETURNED、资产 MAINTENANCE、维护记录存在且不可覆盖。
8. 维修开始/完成后回 IN_STOCK；不可修复由 SYSTEM_ADMIN 完成到 RETIRED。
9. 标记 LOST 后不能借用；管理员恢复时填写检查结果并回 IN_STOCK 或 MAINTENANCE。
10. 若 D1 确认：库存转资产只扣未预占 1 件，写唯一 ASSET_CONVERSION_OUT，失败完整回滚且 W45/W46 事实不变。
11. 图片上传/主图/排序/逻辑删除/占位与 ACL 通过，图片读取不泄露采购敏感字段。
12. 前端 mock 默认关闭，用真实 API 覆盖完整 UI 状态和三个固定视口。

## 14. REVIEW → FROZEN 清单

- [x] 后端逐项书面评审 V15、模型、状态机、唯一约束、锁/幂等、权限/成本、媒体、错误语义
- [x] 前端逐项书面评审页面复用、字段/占位、状态、冲突、权限、真实联调与三视口
- [x] 负责人确认 D1-D10（确认人：负责人，2026-11-30）
- [x] 产品在同一 PR 吸收前后端必须改约条款（本稿已吸收，负责人 2026-11-30 确认）
- [x] 负责人确认 D1 转换命令表与生成列唯一约束方案（2026-11-30）
- [ ] W46 专项门恢复计划已明确；后端/前端未提前创建实现分支
- [ ] 契约状态、索引与周文档同步改为 FROZEN

当前所有字段、路径、状态、阈值和 V15 方案均处于 REVIEW；未勾选全部清单前不得声称已冻结。
