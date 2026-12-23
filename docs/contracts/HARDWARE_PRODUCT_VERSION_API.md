# 硬件产品与版本 API V1 · W49

FROZEN ｜ 2026-12-17 负责人代表前后端确认外键、事务、错误与媒体保护，以及表单、状态和兼容回显的可实现性。合入 dev 生效。仅覆盖项目内硬件及实验引用。

## 1. 字段字典

ID 均为正 long，无单位。字符串按字符计，必填文本去首尾空白后非空。编号和版本号限 ASCII 字母数字及 ._-，按小写判重。自动字段只读。

|对象|字段|类型与约束|样例|
|---|---|---|---|
|产品|id / projectId|自动 / 路径必填 FK，项目不可换|21 / 7|
|产品|code / name / category|必填 string(40/100/40)，项目内编号唯一|CTRL-1 / 控制器 / 控制板|
|产品|ownerId / teamName|必填项目有效成员 FK / 可选 string(80)，团队仅展示|8 / 嵌入式组|
|产品|summary|可选 string(1000)|温控主板|
|产品|status|自动 ACTIVE → ARCHIVED，归档终态|ACTIVE|
|产品|images|自动数组，空 []|见下|
|版本|id / productId|自动 / 路径必填 FK，所属产品不可换|31 / 21|
|版本|versionNo / codename|必填 string(40)，产品内唯一 / 可选 string(80)|V1.0 / 青竹|
|版本|status|自动 DRAFT → PUBLISHED → DEPRECATED|PUBLISHED|
|版本|attachments|自动数组，空 []，可无附件发布|见下|
|两者|version|自动 long 从 0 起，每次变更含媒体递增|2|
|关联|projectId / hardwareVersionId|路径 / 请求必填 FK，组合唯一|7 / 31|
|实验修订|hardwareVersionId / hardwareVersionRef|可空 FK / 可空旧 string|31 / null|

项目归属由产品确定，显式关联表示该项目选用此版本，可多选，不设 latest。服务端逐层校验，禁止跨项目、级联删除或改挂。归档产品保留历史，禁止新增关联、引用及所有变更。发布后仅允许废弃，废弃保留关联供回查，禁止新选。任何修正另建版本。

## 2. 接口和权限

P = /api/projects/{projectId}，H = P/hardware-products/{productId}，V = H/versions/{versionId}。沿用项目认证、响应包装和错误格式。以下为 data 语义。

|方法与路径|请求 → 成功结果|
|---|---|
|GET / POST P/hardware-products|无参列表 / 传产品业务字段 → 产品|
|GET / PATCH H|详情 / 仅改 name、category、ownerId、teamName、summary → 产品|
|POST H/archive|空体 → 归档产品|
|GET / POST H/versions|无参列表 / versionNo、可选 codename → 草稿|
|GET V，POST V/publish 或 V/deprecate|无体 → 版本详情|
|GET / POST P/hardware-versions|关联列表含版本详情 / { "hardwareVersionId":31 } → 关联|
|POST H/images 或 V/attachments|multipart file，版本另传 kind → 更新后所属对象|
|DELETE H/images/{mediaId} 或 V/attachments/{mediaId}|逻辑删除 → 更新后所属对象|
|GET H/images/{mediaId} 或 V/attachments/{mediaId}|鉴权读取原件，附件强制下载|

列表返回数组按 id 升序，详情含字典全部字段。创建及首次关联 201，其余成功 200。硬件写请求必带 Idempotency-Key（UUID），同用户、方法、具体路径、键在 24 小时内重验权限后同载荷重放原响应，异载荷 409 KEY_REUSED，文件按内容哈希比较。并发同键只执行一次。修改已有对象和上传、删除须 If-Match 携带该对象 version（带双引号），过期 409 STALE_VERSION。建版本校验父产品有效，关联与引用锁内重查状态。发布与附件变更串行，失败不留下半套清单。

|主体|读含下载|管理产品、草稿与媒体|发布、废弃、归档、关联|
|---|---|---|---|
|SYSTEM_ADMIN、项目 OWNER|是|是|是|
|MAINTAINER|是|是|否|
|MEMBER、OBSERVER、仅全局查看的 TEACHER|是|否|否|
|其他未参与者|否|否|否|

继承项目可读、可写限制，项目只读时拒写。负责人字段不授予权限。实验写还须 W43 修订编辑权及对应项目读取权，实验分享不授予附件读取权。

## 3. 媒体与历史

沿用 [媒体基线](COMPONENT_CATALOG_MEDIA_API.md) 的本地单实例端口、校验、去重与对象 ACL。产品图至多 5 张 JPEG/PNG，每张 ≤5 MiB。返回 { "mediaId":51,"role":"PRIMARY","sortOrder":0 }，首图 PRIMARY，其余 GALLERY，按上传顺序，删主图按最小 sortOrder 补位，无图按产品状态固定占位。替换用新 ID，旧图软删 DELETED。

版本附件示例 { "mediaId":61,"kind":"PCB","fileName":"board.pdf","sizeBytes":2048,"sha256":"<64位小写十六进制>" }。kind 必填 SCHEMATIC/PCB（PDF）、FIRMWARE（BIN）、PLACEMENT（UTF-8 CSV）、IMAGE（JPEG/PNG，含正反面、结构及演进图）。文件名 string ≤255 字符，大小正 long 字节，哈希由服务端计算。图片沿用 5 MiB，其他 ≤20 MiB，校验扩展名与内容，固件仅作不执行的二进制。W51 增加 GERBER、STENCIL（仅单文件 .gbr，ASCII RS-274X，≤20 MiB，校验格式与结束标记，拒绝压缩包及可执行内容）。新增类型只限版本附件。

发布原子固定 READY 清单、mediaId、对象版本及 SHA-256。草稿替换先软删再新传，发布或废弃后所有入口禁止覆盖、解绑、软删和清理被引用原件。去重只共享底层内容，各对象独立授权。下载校验失败报错，不回退新文件。禁止暴露路径、对象键或签名地址。

## 4. 实验兼容与验收

[实验记录](EXPERIMENT_RECORD_ACQUISITION_API.md) POST /api/experiment-records 的首修订和 PUT /api/experiment-records/{id}/revisions/{revisionId} 的 EDITABLE 修订增加 hardwareVersionId，读取同步返回。迁移只加可空外键，历史原文逐字保留，禁止按编号猜配。旧客户端仅传文本仍按 W43 校验，标为“历史文本，未关联”。省略 ID 保留已有绑定，显式 null 仅可在可编辑修订解绑。绑定后旧文本仅作历史展示，不可改写；同时提交 ID 和变更的非空文本报 400。旧修订不回填，复制修订保留原引用，已废弃项仅可原样保留。无项目学习记录不可绑定。

以可写项目 7、OWNER 8、合法 W43 项目实验模板及可编辑记录为前置，示例 ID 用实返值替代。每步重新 GET，任何不符即失败。

1. 新项目 GET 产品返回 200 []，展示空态；POST {"code":"CTRL-1","name":"控制器","category":"控制板","ownerId":8} 得 21、ACTIVE 和占位。
2. POST H/versions {"versionNo":"V1.0"} 得 31、DRAFT。上传 board.pdf，kind=PCB，记录 61 与哈希；POST V/publish 得 PUBLISHED。再删附件须 409 IMMUTABLE，重下载哈希一致。
3. POST P/hardware-versions {"hardwareVersionId":31}，列表恰有一条。重放同键不增加，换键重复 409 DUPLICATE。其他项目不得出现在选择器。
4. 在合法 W43 保存体加入 "hardwareVersionId":31，重读修订仍为 31，可打开原附件。废弃后历史仍可查，新记录绑定返回 409 VERSION_UNAVAILABLE。另取旧文本 V1.0，迁移后 ID 仍为空，人工选用有效关联才写 FK。
5. 未登录 401，OBSERVER 发布 403，无可见性或路径错配 404，缺字段、缺写请求头或格式错误 400，重复编号或同对象重复文件 409 DUPLICATE，非法流转或归档写 409 IMMUTABLE，未关联或草稿引用 409 VERSION_UNAVAILABLE，超限 413，类型错误 415，存储或校验和故障 503。失败均无业务副作用，UI 保留输入并提示刷新或重试，越权不展示对象详情。并发发布与删除必须只成功一个，另一个冲突。

后续追溯见 [W51 BOM 与打板契约](BOM_FABRICATION_API.md)。W51 仅扩展草稿版本附件类型，既有发布清单保持不可变。
