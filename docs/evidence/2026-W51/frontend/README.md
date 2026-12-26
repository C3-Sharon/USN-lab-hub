# 2026-W51 前端证据（BOM 快照 / 打板单 / 序列化规则 / 裸板批次）

分支：`feature/m04-w04-frontend-bom-fabrication`（基于 `origin/dev@d464f32`，含产品 PR #81）
契约：[BOM_FABRICATION_API.md](../../../contracts/BOM_FABRICATION_API.md)（FROZEN，D1–D5）
周任务：[2026-W51.md](../../../weekly/2026-W51.md)
状态：**前端实现与自动化验证完成；真实后端联调与三视口截图 BLOCKED（W51 后端未合入 dev）**

## 1. 交付范围

| 能力 | 前端入口 | 说明 |
|---|---|---|
| BOM 列表/详情/建单/发布 | 硬件版本行「追溯」→ BOM 快照 | 物料复用元器件目录；单位取 `baseUnit`；重复物料/重复位号/用量校验；发布后只读 |
| 打板单列表/建单/确认/取消 | 追溯 → 打板单 | 仅可选已发布 BOM；附件仅本版本固定附件；UTC 返回、本地展示；展示已产/剩余 |
| 序列化规则 RANGE/LIST | 追溯 → 序列化规则 | 前缀/位数/模式；实时预览补零与越界；首批后 `locked` 只读 |
| 裸板批次列表/分批登记 | 追溯 → 裸板批次 | 区间或单列输入；超量与重复拦截；提交带 `ruleVersion`；反查单与 BOM 面包屑 |

实现文件：

- `frontend/src/api/bomFabrication.js`（枚举/状态机/权限/reason/端点/严格 mock/序列预览/UTC 工具）
- `frontend/src/views/projects/FabricationTracePanel.vue`（追溯抽屉，4 页签 + 面包屑）
- `frontend/src/components/hardware/BomEditorDialog.vue`
- `frontend/src/components/hardware/FabricationOrderDialog.vue`
- `frontend/src/components/hardware/SerialRuleEditor.vue`
- `frontend/src/components/hardware/BatchRegisterDialog.vue`
- `frontend/src/views/projects/HardwarePanel.vue`（版本行新增「追溯」入口）
- `frontend/src/api/hardwareProduct.js`（按契约 §3/§4 增加 `GERBER`/`STENCIL` 附件类型）
- `frontend/src/api/__tests__/w51-contract-test.mjs`

## 2. 自动化结果

```
npm run test:w51      → 13 通过 / 0 失败（API 契约层）
npm run test:w51:ui   → 20 通过 / 0 失败（组件渲染级权限/只读门禁）
npm run test:w49      → 7 通过 / 0 失败（含附件枚举扩展后的回归）
npm run build         → 成功（chunk > 500 kB 为既有债务）
```

W51 用例覆盖：枚举与状态机、剩余量、reason 全集、权限矩阵（SYSTEM_ADMIN/OWNER/MAINTAINER/MEMBER/OBSERVER）、
BOM/打板/批次/规则端点与 `Idempotency-Key`/`If-Match`/`If-None-Match:*`/`ruleVersion`、
RANGE/LIST 预览补零与越界、`maxSerialIndex`、本地时间 RFC3339 与 UTC 展示。

### 2.1 权限展示与只读状态修复（组件渲染级）

**根因**
1. `SerialRuleEditor.vue` 仅在 `rule.locked` 时只读；未判断角色与版本可写，`save()` 无前端权限保护。
2. `FabricationTracePanel.vue` 打板单确认/取消/登记及空批次登记入口仅判断 `canDecide` + 订单状态，**遗漏 `versionWritable`**；未向 `SerialRuleEditor` 传递规则编辑权限。
3. `versionWritable` 只判断产品 ACTIVE + 版本 PUBLISHED，遗漏**版本显式关联本项目**与**项目只读状态**（后端 `HardwareService.READ_ONLY_PROJECT_STATUSES = PAUSED/COMPLETED/ARCHIVED`）。

**修复**
- 新增纯派生 `deriveTraceAccess()`（角色 × 产品 × 版本 × 关联 × 项目状态），组件模板与事件守卫共用同一份判定；
  新增 `bomActions` / `fabricationOrderActions` / `canRegisterFromEmpty` / `canEditSerialRule` 统一行级入口。
- 行级入口与事件处理函数（`publish` / `confirm` / `cancel` / `openRegister` / `openOrderDialog`）统一加 `guardDecide()` / `guardDraft()` 守卫。
- `SerialRuleEditor` 新增 `canEdit`（默认 false）：未配置无权限→仅提示；有规则无权限→只读详情；已锁定→始终只读；`save()` 二次拦截。
- `HardwarePanel` 传入 `projectStatus` 与 `versionLinked`（由 W49 `listHardwareLinks` 的 `hardwareVersionId` 派生，未新增字段/接口）。

**已验证（mock/隔离渲染环境）**
- 20 条组件渲染断言：SerialRuleEditor 三态 × 可编辑；FabricationTracePanel 在 MEMBER/OBSERVER/MAINTAINER/OWNER
  及 归档/废弃/草稿/项目暂停/项目归档/未关联 六种只读情形下的入口可见性与只读提示；只读界面不出现写按钮。
- 纯矩阵覆盖行级入口（发布/确认/取消/登记）在 DRAFT/ORDERED/COMPLETED 的收敛。

**尚未执行（不计入验收）**
- 真实后端下的按钮点击与请求拦截 E2E、三视口截图；需 W51 后端合入后补齐。

## 3. 契约对齐要点

- 写请求一律 `Idempotency-Key`；改已存在对象 `If-Match:"version"`。
- 规则首次 `PUT` 带 `If-None-Match:*`，其后 `If-Match` 规则版本。
- 批次登记 `POST .../batches` 带订单版本 `If-Match` 与 body `ruleVersion`。
- 前端不计算最终差值/入账/发号；预览序列号仅展示，最终以服务端返回为准。
- 裸板 `batchNo` 不作为库存 `batchId` 或资产编号；不发起领用、不改余额、不展示成本。
- 超时重试复用同一幂等键与原请求；`STALE_VERSION`/`SERIAL_CONFLICT` 后需刷新并人工确认（不静默重提）。
- 归档产品、废弃/草稿版本：只读；新建与写操作仅在 ACTIVE 产品 + PUBLISHED 版本开放。

## 4. 异常与状态覆盖

- 加载 / 空 / 失败（含 `traceId`）/ 重试 / 越权只读：列表、批次、规则均覆盖。
- 重复提交：按钮 loading + 幂等键复用。
- 版本冲突：409 后刷新并提示人工确认。
- 超量登记：前端按剩余量限制并在提交前拦截；服务端 `QUANTITY_EXCEEDED` 兜底。
- 重复编号/串号：`DUPLICATE` / `SERIAL_CONFLICT` 展示 reason 与 traceId。

## 5. 已知限制 / 阻塞

1. **W51 后端未合入 dev**：`/boms`、`/fabrication-orders`、`/serial-rule`、`/batches` 真实端点尚不可用。
   因此**真实 API E2E 与三视口截图（1440×900 / 1280×800 / 390×844）未执行**，本证据不宣称联调通过。
2. mock 严格按冻结契约字段/枚举/reason/状态机构造，仅供并行开发；**mock 通过不等同最终验收**。
3. 后端合入 dev 后必须补：真实主链（版本→BOM→发布→规则→打板→确认→登记→完成）、
   403/404/409/413/415/503 分支、三视口截图与请求/traceId 证据，方可转 Ready。

## 6. 复现步骤（后端就绪后）

1. `cd frontend && npm install`
2. 关闭 mock（不设 `VITE_USE_MOCK=true`），代理指向本地后端 `:8080`
3. 以 OWNER 登录，进入项目 → 自研硬件 → 产品 → 版本 → 「追溯」
4. 依次验证 BOM 建单/发布、规则保存、打板建单/确认、批次登记与反查链路
5. 分别以 MAINTAINER（可建不可决策）、MEMBER/OBSERVER（只读）复验按钮可见性
