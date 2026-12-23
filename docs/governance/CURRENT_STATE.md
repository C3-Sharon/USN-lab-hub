# USN Lab Hub 当前状态

> 事实基线：GitHub `origin/dev` commit `68f1370`
> 更新规则：仅在功能合入 `dev` 且完成验证后更新
> 禁止：把计划、mock、未合并 PR 或口头完成写成已完成

## 已验证能力

### 人员与考勤

- 用户登录和 JWT 鉴权（Authorization Bearer + 旧 token Header 兼容）。
- 五档全局角色：SYSTEM_ADMIN、TEACHER、STOCK_KEEPER、MEMBER（GUEST 为逻辑角色）。
- 管理员成员查询、新增、更新和状态管理；TEACHER 只读查看成员和考勤。
- 学生签到、签退、今日记录、时长统计。
- 管理员考勤分页和导出。
- 禁用用户 Token 立即失效（每次鉴权查库）。
- 默认演示账号及 Flyway V6 迁移。
- 401/403 统一响应格式 + reason 枚举（TOKEN_MISSING/INVALID/EXPIRED、ACCOUNT_DISABLED、ACCESS_DENIED）。

### 个人工作台

- `GET /api/workbench/overview` 首页聚合接口（六区域 + state 三态）。
- 角色化首页：不同全局角色看到正确的区域和数据范围。
- 今日考勤、设备提醒、项目、任务和学习为真实数据；待办为 NOT_AVAILABLE 占位。
- loading / success / empty / error / permission / offline 六态。
- 三视口布局：1440x900、1280x800、390x844。
- UI_SPEC 设计 Token 落地，移除 Unsplash 外链。

### 单项目、单设备 IoT 闭环

- PM-001 使用 `iot/power-monitor/PM-001/telemetry` 上报 MQTT telemetry。
- 保存原始 payload 与 voltage/current/power 结构化指标。
- latest、history 和 15 秒 ONLINE/OFFLINE 状态。
- 阈值告警、规则建议、建议确认或忽略。
- 指令创建、MQTT 发布、ACK、超时和操作日志。
- 设备健康评分、公开项目展示和登录后 IoT 总览。
- SSE 最新遥测推送、断线重连和轮询降级（公开接口保留）。
- Python PM-001 模拟器用于契约和联调，不是生产接口的事实源。

### 工程基础

- Spring Boot 3.1.5、JDK 17、MyBatis-Plus、MySQL 8、Flyway。
- Vue 3、Vite、Element Plus、Vue Router、Axios。
- 后端单元/集成测试和前端 SSE Node 测试已有基础。
- GitHub `dev` 集成、PR 协作和 GitLab 单向归档约定。

### 学习实验与实验模板

- 入门学习路线、阶段、单元、成员加入、完成进度和首页 learning 聚合已实现。
- 系统模板和项目模板已实现创建、编辑、预览、复制、发布与废弃；项目模板受项目成员权限约束。
- 模板 Schema 使用受控 JSON Schema 子集：扁平对象、string/number/integer/boolean、enum、required、default 和基础范围/长度约束，禁止脚本、数组、嵌套对象和 `$ref`。
- 模板版本状态为 DRAFT / PUBLISHED / DEPRECATED；已发布和已废弃版本内容不可修改、不可物理删除，发布后自动滚动下一份 DRAFT。
- 学习单元固定关联具体 `templateVersionId`；模板发布新版本不会自动升级旧单元，版本废弃也不会破坏既有引用。

## 已合入但尚未完成周验收

### 元器件目录与通用媒体（2026-W44）

- PR #55/#56（产品）、#57（后端）、#58（前端）已合入 `dev`。
- 后端已包含 V12、元器件分类/制造商/型号、外部规格候选、不可变规格快照、JPEG/PNG 媒体、本地单实例存储端口、媒体 ACL 和事务补偿。
- 后端台账记录 MySQL 8.0.45 的 V11→V12、规格并发、真实图片与文件目录验证；完整测试报告 165 项、0 失败、0 错误、8 项条件测试按设计跳过，跳过测试打包通过。
- 前端已包含目录、分类/制造商、候选确认、手工快照、规格历史、图库和确定性占位页面；W44 契约测试 44/44、生产构建通过。
- 真实后端页面联调与 1440×900、1280×800、390×844 三视口截图已补齐：`docs/evidence/2026-W44/integration-real-api.md` 与 `docs/evidence/2026-W44/frontend-real/`，第 8 周已收口为 VERIFIED。

### 采购、分批到货与库存增加（2026-W45）

- PR #59（产品）、#61（后端）、#60（前端）已合入 `dev@ae871cb`。
- 后端已包含 V13、采购策略/申请/审批/下单、分批到货、库存批次、`PROCUREMENT_RECEIPT_IN`、库存余额和采购附件 ACL；确认到货在单事务内更新全部库存与采购事实。
- `docs/backend/execution/2026-W45.md` 与 `docs/evidence/2026-W45/backend/README.md` 记录 MySQL 8 的 V1→V13/V12→V13、首次余额双并发、四角色真实验收、受控故障完整回滚、183 项回归和打包成功。
- 前端采购页面已合入，关闭 mock 后完成真实 API 人工检查；记录覆盖 390×844、1280×800 和默认桌面视口。
- W45 固定视口截图已补齐：`docs/evidence/2026-W45/frontend-real/` 覆盖 1440×900、1280×800、390×844 三角色页面，第 9 周已收口为 VERIFIED。

### 库存领用、条件审批与并发一致性（2026-W46）

- PR #62（产品）、#63（后端）、#64（前端）已合入 `origin/dev@f98ba88`；代码包含 V14、领用策略/申请、预占/审批/释放、确认发放、退回、损耗/报废和前端页面。
- 后端执行台账与 `docs/evidence/2026-W46/backend/README.md` 记录真实 MySQL 8 的 V14 数据保留、六类并发/竞争/幂等/五账号门、受控故障完整回滚、242 项完整回归与打包成功。
- `docs/evidence/2026-W46/frontend/` 存在 30 张互不相同的 PNG，准确覆盖五账号 × 列表/详情 × 1440×900、1280×800、390×844；README 记录真实 API 正常主链、成本脱敏和无关成员 404。
- 现有前端证据未逐项记录 empty、error、version conflict、库存不足、预占、过期、幂等重放、事务失败、附件 ACL 和审批/发放关键动作，也未记录本周自动化测试与生产构建结果；代表截图抽查还发现列表页可见“项目请求参数不合法”提示和移动端标题裁切风险。因此第 10 周专项门初始为 `BLOCKED`；恢复分支 `feature/m03-w03-frontend-w46-gate-recovery`（PR #66）已修复上述缺陷并补齐自动化测试与构建证据，经产品复核后 W46 专项门为 `VERIFIED`。

## 已知局限

- `lab_project` 表已扩展为正式项目表（状态、分类、封面等字段）；已有 lab_project_member 多对多关系表承载项目角色。
- 项目工作台首页 projects 区域已切换为 state=READY，返回用户参与的真实项目列表。
- 项目创建、成员添加、幂等处理、权限校验已通过真实 MySQL 联调。
- 里程碑和任务状态机已实现：PLANNED/IN_PROGRESS/COMPLETED（里程碑）、TODO/IN_PROGRESS/BLOCKED/DONE/CANCELED（任务）。
- 乐观锁 version 机制已实现，过期更新返回 409 VERSION_CONFLICT。
- 首页 tasks 区域已切换为 state=READY，返回当前用户负责的任务统计和最近 5 条。
- doneThisWeek 按 Asia/Shanghai 自然周统计；V8 未设独立 completedAt，以 DONE 任务 updateTime 判断（已知限制）。
- 旧 `/iot/projects` 路由仍存在但真实请求 `/api/iot/projects` 返回 404（首轮 IoT 遗留缺口，不是回归；正式路径为 `/projects` + `/api/projects`）。
- 硬件指令暂时仅限 SYSTEM_ADMIN（历史演示兼容，待第 16-17 周平台化后重新设计）。
- 实验记录、内容修订、导师反馈、采集计划/批次、文件/人工导入、冻结快照和转项目草案已合入，且 W43 真实前后端联调已收口：`docs/evidence/2026-W43/integration-real-api.md` 与 `docs/evidence/2026-W43/frontend-real/`。
- W42 前端保留主 JS chunk size 告警；学习单元的废弃版本提示依赖模板版本查询，学习单元响应本身不增加 `templateVersionStatus`。
- 库存领用/预占/扣减/释放实现已合入，W46 前端验收已由恢复分支 PR #66 收口为 VERIFIED；自研硬件、知识/RAG、Agent 尚未实现。
- W47 资产契约已 FROZEN（PR #65 合入 `dev`）；后端 V15 与资产/借还/维护/媒体闭环已在实现分支完成真实 MySQL 验收，前端实现与三方真实联调已收口：`docs/evidence/2026-W47/frontend-real/`。
- MinIO、OpenSearch、双实例、Outbox、监控和恢复体系尚未进入正式实现。
- 前端自动化测试仍以 Node 契约测试为主，组件级 Vitest 待建立。
- 旧 README 的长期 `feature/iot-*` 分支规则已经过期，下一阶段使用每周短分支。

## 当前阶段

26 周路线第 6 周（2026-W42）已验收通过，状态为 VERIFIED。实验模板、受控 JSON Schema、不可变版本、系统模板复制为项目模板、发布/废弃，以及学习单元固定模板版本关联已经合入 `dev`。

Phase 1（第 1-4 周）全部 VERIFIED。原 v0.2 发布 PR 因 `dev` 已继续纳入第 5 周内容而过期，不得按旧说明直接合入 `main`；稳定版本发布应使用与说明一致的冻结提交或后续阶段版本。

第 14 周已验收，W51 产品契约已冻结，业务实现与验收待完成。第 11 周（W47，资产借还维护）与第 12 周（W48，资源闭环验收）均已收口：产品 #65/#69、后端（W47 直接合入 `dev`、W48 #70/#71）、前端 #67/#72 已合入 `dev`；W48 验收脚本在隔离库 `usn_hub_v15_test` 上通过，Phase 3（第 8-12 周，资源管理）全部 VERIFIED。稳定版本 `v0.4`（采购库存资产）范围已齐备，待按稳定版本规则从 `dev` 冻结提交发布。盘点已于 W50 恢复。

## 更新格式

每周总联调通过后，由产品负责人或当周集成人更新：

```markdown
### 2026-WNN
- 合入 PR：#<product>、#<backend>、#<frontend>
- 新增已验证能力：
- 验证证据：命令、截图或报告路径
- 新增限制或债务：
- 下一周输入：
```

### 2026-W37

- 合入 PR：#24（产品）、#25（后端）、#26（前端）
- 新增已验证能力：无（本周为现状清点周，不新增业务能力）
- 验证证据：
  - `docs/audits/2026-W37-backend-baseline.md`：85 个 Java 文件、9 个 Controller、16 张表、9 个测试套件，`mvn test` 27/27 通过
  - `docs/audits/2026-W37-frontend-baseline.md`：14 个业务页面、10 张 1440x900 基线截图，`npm run build` 成功，SSE 测试 23/23 通过
  - `docs/evidence/2026-W37/frontend/`：03-dashboard 至 12-admin-attendance 共 10 张截图
- 新增限制或债务：
  - 后端：鉴权范围不完整、JWT 默认密钥、无项目角色、人员/考勤无回归测试、`mvnw.cmd` 不可用
  - 前端：UI_SPEC Token 未落地、Unsplash 外链、10 处 API 数据取值错误、详情页未截图、主 chunk > 2.4 MB
- 下一周输入：
  - 产品：冻结首页字段、全局角色枚举、考勤查看范围、Token Header 名称和 401/403 响应格式
  - 后端：补登录/拦截/角色/考勤读取测试，实现角色权限和首页聚合契约
  - 前端：落地 UI_SPEC Token、修复 API-1~API-10、移除 Unsplash 外链、抽取公共组件

### 2026-W41

- 合入 PR：#41、#43（产品）、#44（后端）、#42（前端）
- 新增已验证能力：学习路线管理与可见性、阶段/单元结构、成员加入与完成进度、首页 learning 真实聚合、学习实验台列表与详情。
- 验证证据：
  - 后端 V9 迁移、状态机、权限、事务幂等和首页独立降级均有定向测试；迁移与并发路径通过真实 MySQL 8 验证。
  - 前端 W41 62/62、W40 72/72、W39 32/32、W38 36/36，非 mock 构建通过。
  - `docs/evidence/2026-W41/frontend/`：三视口 24 张 PNG，无横向溢出。
  - `docs/evidence/2026-W41/real-api-integration.md`：真实登录、路线浏览、加入、完成/取消和首页进度同步通过。
- 新增限制或债务：详情契约不含 `learnerCount`，前端显示“暂未统计”；主 JS 仍有既有 chunk size 告警；实验模板、实验记录和反馈尚未进入实现。
- 下一周输入：产品冻结模板字段与版本语义；后端实现 JSON Schema 和模板版本；前端实现模板编辑、预览及版本展示。

### 2026-W42

- 合入 PR：#47（产品）、#48（后端）、#49（前端）
- 新增已验证能力：系统/项目实验模板、受控 JSON Schema、不可变版本发布与废弃、SYSTEM→PROJECT 复制、学习单元固定关联 PUBLISHED 版本、模板列表/详情/编辑/预览和版本历史。
- 验证证据：
  - 后端完整回归总计 124 项，实际执行 118 项全部通过，6 项真实环境条件测试按设计跳过；跳过测试打包成功。
  - 真实 MySQL 8 的 V1→V10 迁移与约束 2 项、并发发布 1 项以及登录→模板创建→Schema 编辑→发布→学习单元关联→项目模板复制主链路通过。
  - 前端 W42 契约测试 90/90，W41/W40/W39/W38 回归 62/62、72/72、32/32、36/36；生产构建通过。
  - `docs/evidence/2026-W42/frontend/`：三视口 45 张 PNG，横向溢出 0 处。
- 新增限制或债务：前端主 JS 仍有既有 chunk size 告警；学习单元响应不包含模板版本状态，废弃提示通过模板版本接口获取；实验记录和采集闭环进入 W43。
- 下一周输入：冻结实验记录/修订状态机、导师反馈、FILE/MANUAL 批次、冻结快照、幂等/乐观锁以及轻量转项目草案契约。

### 2026-W44

- 合入 PR：#55/#56（产品）、#57（后端）、#58（前端）
- 新增已合入能力：元器件目录、规格候选与不可变快照、通用 `mediaId`、本地单实例媒体适配、图片上传/替换/主图/排序/逻辑删除及确定性占位。
- 验证证据：
  - `docs/backend/execution/2026-W44.md`：MySQL 8.0.45、V12、真实图片/文件目录、并发与补偿；完整测试报告 165 项、0 失败、0 错误、8 项条件测试跳过，打包通过。
  - 前端 PR #58：W44 契约测试 44/44、生产构建通过；真实 API 闭环与三视口 24 张见 `docs/evidence/2026-W44/`。
- 新增限制或债务：契约索引与周文档曾滞后于权威契约 v1.0.6，本次校正；媒体上传脚本改为 `curl` 显式 `image/png` 类型。
- 结论：第 8 周 VERIFIED。
- 下一周输入：在不改变 `mediaId` 与供应商中立边界的前提下，冻结采购、条件审批、分批到货和库存增加事务契约。

### 2026-W45

- 合入 PR：#59（产品）、#61（后端）、#60（前端）
- 新增已合入能力：采购单/明细、版本化审批策略、自动或人工审批、登记下单、分批到货、库存批次、库存增加流水、余额和采购附件 ACL。
- 验证证据：
  - `docs/backend/execution/2026-W45.md`：B1-B6 VERIFIED；真实 MySQL 迁移、首次余额双并发、原子入库、故障回滚和完整回归。
  - `docs/evidence/2026-W45/backend/README.md`：四角色脚本输出 `W45 REAL INTEGRATION PASSED`；183 项通过、0 失败、0 错误；打包成功。
  - 前端 PR #60：W45 契约测试 43 项；关闭 mock 后通过真实 API 检查采购列表、详情、审批策略和附件。
  - `docs/evidence/2026-W45/frontend-real/`：1440×900、1280×800、390×844 三角色共 30 张真实 API 截图。
- 新增限制或债务：无。
- 结论：第 9 周 VERIFIED。
- 下一周输入：在 W45 批次、余额和不可变流水上设计领用预占、条件审批、发放扣减和安全释放；不得改写既有入库流水。

### 2026-W46

- 合入 PR：#62（产品）、#63（后端）、#64（前端）。
- 新增已合入能力：V14、领用策略/申请、预占/审批/释放、确认发放、退回、损耗/报废及对应前端页面；本条不等于周验收通过。
- 验证证据：
  - `docs/backend/execution/2026-W46.md` 与 `docs/evidence/2026-W46/backend/README.md`：真实 MySQL 8 数据保留、并发/竞争/幂等/权限、故障回滚、242 项完整回归与打包成功。
  - `docs/evidence/2026-W46/frontend/README.md` 与同目录 30 张 PNG：五账号真实 API 正常主链、成本脱敏、无关成员 404，以及三固定视口的列表/详情。
- 新增限制或债务：前端证据未逐项覆盖完整状态/错误/幂等/事务/附件 ACL，也未记录本周自动化测试与生产构建；代表截图有可见错误提示和移动端裁切风险；该债务已由恢复分支 PR #66 补齐。
- 结论：第 10 周专项门初始为 `BLOCKED`；恢复分支 `feature/m03-w03-frontend-w46-gate-recovery`（PR #66）修复可见缺陷并补齐测试/构建证据，经产品复核后 W46 专项门 VERIFIED。
- 下一周输入：产品冻结资产契约；W46 门与资产契约冻结两项前置条件均已满足，后端/前端进入 W47 实现。

### 2026-W47

- 合入 PR：#65（产品）、#67（前端）；后端直接合入 `dev`。
- 新增已验证能力：V15、资产/借用/归还/维护状态机、资产与耗材分离、维护期间禁止借用、资产附件与 ACL。
- 验证证据：
  - `docs/evidence/2026-W47/backend/README.md`：真实 MySQL 8 的 V14→V15、资产借还维护状态机、权限与成本脱敏验证。
  - `docs/evidence/2026-W47/frontend-real/`：三角色 × 三视口真实 API 截图与 `e2e-result.json`。
- 新增限制或债务：无。
- 结论：第 11 周 VERIFIED。
- 下一周输入：冻结资源闭环验收契约（W48），前后端仅书面评审 D1–D8。

### 2026-W48

- 合入 PR：#69（产品）、#70/#71（后端）、#72（前端）。
- 新增已验证能力：资源闭环验收脚本、并发基线、索引检查、前端真实 E2E、错误态与视觉整理；V16 仅修复领用跨批次发放唯一键冲突，不新增业务能力。
- 验证证据：
  - `scripts/acceptance/w48-resource-closure-integration.ps1`：隔离库 `usn_hub_v15_test` 五角色验收输出 `W48 resource closure acceptance PASSED`。
  - `docs/evidence/2026-W48/backend/README.md`：迁移链、并发、索引 EXPLAIN、故障回滚与完整回归。
  - `docs/evidence/2026-W48/frontend/`：六页面 × 三视口 18 张成功截图、九态截图、`e2e-result.json` 与 README。
- 新增限制或债务：第 13 周恢复资源盘点契约评审；前端主 JS chunk size 告警仍为既有债务。
- 结论：第 12 周 VERIFIED。
- 下一周输入：恢复资源盘点契约评审，冻结硬件产品/版本字段契约（M04-W02）。

### 2026-W50

- 合入 PR：#77 产品、#78 后端、#79 前端、#80 后端补丁。
- 第 14 周 VERIFIED。实盘提交与独立双签、差异入账、并发重放、回滚、恢复和缺头回归见[隔离库证据](../evidence/2026-W50/README.md)及[真实联调](../evidence/2026-W50/frontend/README.md)。
- #80 已验证伪填 counterId、deltaQuantity、reviewerId 返回 400 且无写入。账变用 SQL 模拟出库退回，未覆盖完整领用 API。
- 下一周输入为硬件版本到裸板批次冻结契约。
