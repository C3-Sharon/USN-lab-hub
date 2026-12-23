# 生效契约索引

## 1. 使用规则

契约是三人并行开发的边界。产品负责人冻结业务语义和样例，后端负责人确认可实现性和错误语义，前端负责人确认页面状态和字段消费。契约 PR 合入 `dev` 后才生效。

任何契约变化必须：

1. 在当周文档中写变化原因和兼容策略。
2. 修改对应契约文件和样例。
3. 在 PR 中标注 API、MQTT、数据库、前端字段、权限是否受影响。
4. 后端提供契约或集成测试，前端至少用真实响应联调一次。
5. 更新本索引的状态、版本和最后确认周。

## 2. 当前生效契约

| 契约 | 文件 | 状态 | 用途 |
|---|---|---|---|
| 全局角色与个人工作台 V1 | `docs/contracts/AUTH_WORKBENCH_V1.md` | FROZEN | 五档全局角色、权限矩阵、鉴权 Header、401/403、首页聚合接口 |
| 项目工作台 API V1.2 | `docs/contracts/PROJECT_WORKSPACE_API.md` | FROZEN | 项目状态、项目角色、项目 CRUD、成员管理、里程碑、任务状态机、乐观锁、首页 tasks 区域、实验来源追溯字段 |
| 学习实验域 API V1 | `docs/contracts/LEARNING_EXPERIMENT_API.md` | FROZEN | 学习路线、阶段、单元、成员学习记录、进度计算、首页 learning 区域 |
| 实验模板与版本 API V1 | `docs/contracts/EXPERIMENT_TEMPLATE_API.md` | FROZEN | 系统/项目模板、版本状态机、JSON Schema 子集、学习单元版本关联、第7周预留 |
| 实验记录、采集批次与导师反馈 API V1 | `docs/contracts/EXPERIMENT_RECORD_ACQUISITION_API.md` | FROZEN | 内容修订、导师反馈、FILE/MANUAL 批次、文件映射、人工记录、冻结快照和转项目草案；D1-D6 于 W43 确认 |
| 元器件目录与通用媒体 API V1.0.6 | `docs/contracts/COMPONENT_CATALOG_MEDIA_API.md` | FROZEN | 第 8 周元器件分类、制造商、型号、不可变规格快照、外部候选人工确认、可选图片、确定性占位与供应商中立媒体边界；替换、主图、排序与重复媒体语义于 2026-10-31 完成冻结 |
| 采购、分批到货与库存增加 API V1 | `docs/contracts/PROCUREMENT_INVENTORY_API.md` | FROZEN | 第 9 周采购单/明细、条件审批、下单、分批到货、库存批次、库存增加流水和采购附件；PR #59/#61/#60 已合入，功能与真实联调通过，固定视口截图证据待补 |
| 库存领用、预占与受控库存流水 API V1 | `docs/contracts/INVENTORY_ISSUANCE_API.md` | FROZEN | 第 10 周领用申请、条件审批、库存预占、发放扣减、释放、退回、损耗/报废与并发一致性；D1-D12 和前后端可实现性于 2026-11-19 确认，产品 PR 合入后生效 ；W49 D11 语义冻结，W50 D11 FROZEN，#80 补丁及联调 VERIFIED |
| 硬件产品与版本 V1 | `docs/contracts/HARDWARE_PRODUCT_VERSION_API.md` | FROZEN | W49 项目关联、版本附件和实验修订外键，2026-12-17 负责人代表前后端确认，W51 扩展 GERBER/STENCIL |
| BOM 与打板 API V1 | [BOM_FABRICATION_API.md](BOM_FABRICATION_API.md) | FROZEN | W51 负责人直接冻结 D1–D5，#81 合入 dev 生效 |
| 实验室资产借用与维护 API V1 | `docs/contracts/ASSET_LOAN_MAINTENANCE_API.md` | FROZEN | 第 11 周独立资产编号、分类、借还、维护、媒体、权限、并发与审计；D1-D10 与两项 V15 专项已于 2026-11-30 由负责人确认，PR #65 合入 `dev`；W46 专项门已恢复 VERIFIED，后端/前端进入实现 |
| 首轮 IoT API | `docs/agent-guides/04_API_CONTRACT.md` | ACTIVE_LEGACY | PM-001 latest/history/告警/指令等基线 |
| 首轮 MQTT | `docs/agent-guides/05_MQTT_CONTRACT.md` | ACTIVE_LEGACY | PM-001 telemetry/command/ack |
| 首轮测试验收 | `docs/agent-guides/07_TESTING_AND_ACCEPTANCE.md` | REFERENCE | 已完成 IoT 阶段测试参考 |
| 总体产品与架构 | `docs/superpowers/specs/2026-08-19-usn-lab-hub-platform-design.md` | ACTIVE | 六个月目标和不可突破边界 |
| Knowledge Radar 设计 | `docs/superpowers/specs/2026-08-21-knowledge-radar-design.md` | ACTIVE_DESIGN | 来源、候选、审批、版本、通知和 Agent 权限边界 |
| 软硬件数据采集设计 | `docs/superpowers/specs/2026-08-22-data-acquisition-design.md` | ACTIVE_DESIGN | 采集计划、批次、MQTT、Edge、导入、质量和实验快照边界 |
| 周业务契约 | `docs/weekly/2026-WNN.md` | WEEK_SCOPED | 当周字段、样例、错误和验收 |

`ACTIVE_LEGACY` 表示当前运行代码仍遵守该契约，但它不能直接代表第 16-17 周通用 IoT 目标已完成。通用契约建立后必须记录替代关系和迁移窗口。

## 3. 后续契约目录

按阶段新增，禁止提前创建空壳文件：

- 项目与权限：第 2-4 周。
- 学习实验、模板 Schema、采集计划/批次和文件/人工导入：第 5-7 周。
- 采购、库存和资产状态机：第 8-12 周。
- 硬件版本、BOM、装配、通用 MQTT、Serial/BLE Edge 和质量：第 13-17 周。
- Knowledge Resource、Radar 来源/候选/审批、摄取、RAG Trace：第 18-21 周。
- Git Adapter、Agent Tool、Pending Action：第 22-24 周。

契约文件应包含：目标、鉴权、请求、响应、枚举、状态转换、错误、幂等键、权限矩阵、正常样例、空状态、失败样例和版本兼容说明。

## 4. 冲突处理

- 运行代码与生效契约不同：停止合并，修正代码或通过产品 PR 正式变更契约。
- 两份文档定义同一字段：以本索引标记 ACTIVE 且最后确认周更新者为准。
- mock 与真实响应不同：真实响应不是自动正确，先对照生效契约定位责任。
- 产品需求无法满足一致性或安全：后端提交风险与替代方案，三人确认后改契约。
- 外部硬件无法按契约发送：优先适配边缘网关，不能让单设备特殊字段污染通用模型。
