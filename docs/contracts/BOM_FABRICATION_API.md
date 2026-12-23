# BOM 与打板 API V1 · W51 · FROZEN

负责人直接冻结，#81 合入 dev 生效。以[硬件版本](HARDWARE_PRODUCT_VERSION_API.md)为根，查清每批裸板的项目、打板时间、用料快照、文件及编号依据。见[周任务与决定](../weekly/2026-W51.md)。

## 1 路径和权限

沿用 W49 登录凭据、项目可见性和可写限制。V = /api/projects/{projectId}/hardware-products/{productId}/versions/{hardwareVersionId}。逐层校验归属。新写须 ACTIVE 产品、PUBLISHED 且已显式关联本项目的版本。归档或废弃后只读，保留历史。

|主体|读及下载|建 BOM、建打板草稿|发布、设规则、下单、取消、登记批次|
|---|---|---|---|
|SYSTEM_ADMIN、项目 OWNER|是|是|是|
|MAINTAINER|是|是|否|
|MEMBER、OBSERVER、仅全局查看 TEACHER|是|否|否|
|其他未参与者|否|否|否|

## 2 数据字典和约束

以下为完整对象。默认必填，? 表示可省略且读回 null。只读字段不得提交。ID 为正 long，无单位。编号 string(40)，沿用 W49 字符集、去空白及小写判重。文本去首尾空白，提供时非空。数组不得含 null。

|对象|客户端字段|只读字段|
|---|---|---|
|全部根对象|项目、硬件版本来自 V|id、projectId、hardwareVersionId、version（long 初始 0，每次变更 +1）|
|BOM|bomVersion（版本内唯一编号）、lines（1..500 行）|status = DRAFT / PUBLISHED|
|行|componentId（元器件目录 FK）、quantity（每板 decimal(19,3) >0）、unit（string(20)，与目录 baseUnit 一致）、designators?（string(255)，逗号分隔位号）、note?（string(500)）|无|
|打板单|orderNo（项目唯一编号）、bomId、fabricatedAt（实际打板时间，RFC3339 带偏移，秒精度，返回 UTC，不晚于当前时间）、supplier（string(100)）、quantity（int 1..10000 片）、attachmentIds（去重 mediaId 数组，可空数组）|status = DRAFT / ORDERED / COMPLETED / CANCELLED、producedQuantity（int 片，初始 0）|
|规则|prefix（1..16 位大写 ASCII 字母数字或短横线）、digits（int 1..9 位）、mode（RANGE / LIST）|locked（boolean，初始 false）|
|裸板批次|batchNo（项目唯一编号）、quantity（int 1..10000 片）、start?（int 起号）、numbers?（int 数组）|orderId（路径）、ruleId、serials（string 数组）、status = RECORDED 终态|

同一 BOM 每种元器件一行，位号全表去空白后不区分大小写判重。创建时校验有效目录，锁定 FK、用量、单位及行文本，目录变更不回写。BOM 一次提交完整快照，只允许 DRAFT → PUBLISHED，修正另建不同 bomVersion。打板只引用同版本已发布 bomId，不随新 BOM 切换。

打板单为事后登记，ORDERED 表示已确认打板记录。DRAFT → ORDERED 或 CANCELLED。禁止改内容，取消后新编号重建。ORDERED 可分批登记，累计满额自动 COMPLETED，禁止超量或撤销已发号批次。每批只属于一个订单。

每硬件版本仅一条规则。RANGE 只传 start，连续取 quantity 个整数。LIST 只传 numbers，长度等于 quantity，按输入顺序且不重复。整数范围 1..10^digits−1，左补零后直接拼前缀。完整串全库唯一，永不回收。首批成功同时锁定规则并递增规则 version，后续禁止修改。将来实例只能继承对应编号。

## 3 请求和响应

相对 V。GET /boms、/fabrication-orders、/fabrication-orders/{orderId}/batches 返回完整对象数组，按 id 升序，追加 /{id} 取单条。GET /serial-rule 返回规则或 data=null。无查询参数。GET V 沿用 W49。创建返回 201，其余 200，data 为目标完整对象。JSON 写入仅接受表内字段。

|方法与路径|请求体示例|If-Match 对象及成功结果|
|---|---|---|
|POST /boms|{"bomVersion":"B1","lines":[{"componentId":11,"quantity":2,"unit":"个","designators":"R1,R2"}]}|新建，BOM 41|
|POST /boms/41/publish|{}|BOM 0 → PUBLISHED v1|
|PUT /serial-rule|{"prefix":"USN-","digits":4,"mode":"RANGE"}|首次 If-None-Match: *，其后 If-Match 规则版本，规则 51|
|POST /fabrication-orders|{"orderNo":"F1","bomId":41,"fabricatedAt":"2026-12-21T09:00:00+08:00","supplier":"甲厂","quantity":2,"attachmentIds":[61]}|新建，打板单 71|
|POST /fabrication-orders/71/confirm|{}|单 0 → ORDERED v1|
|POST /fabrication-orders/71/cancel|{}|独立取消用例，单 0 → CANCELLED v1|
|POST /fabrication-orders/71/batches|{"batchNo":"P1","quantity":2,"start":8,"ruleVersion":0}|单 1 → COMPLETED v2，返回批次 81|

批次另必传 ruleVersion（非负 long，仅请求，用于防止预览后规则变化）。LIST 示例 {"batchNo":"P2","quantity":2,"numbers":[8,12],"ruleVersion":0}。成功后重读订单和规则。

正常、空列表和失败示例分别为

~~~json
{"code":200,"msg":"操作成功","data":{"id":81,"projectId":7,"hardwareVersionId":31,"version":0,"batchNo":"P1","quantity":2,"start":8,"numbers":null,"orderId":71,"ruleId":51,"serials":["USN-0008","USN-0009"],"status":"RECORDED"}}
~~~
~~~json
{"code":200,"msg":"操作成功","data":[]}
~~~
~~~json
{"code":409,"msg":"序列号已占用","reason":"SERIAL_CONFLICT","data":{"traceId":"w51-01"}}
~~~

所有写必带 Idempotency-Key（UUID），已有目标必带 If-Match（双引号十进制 version，如 "1"）。同用户、方法、具体路径、键 24h 内重验权限后先判重放再验版本。相同 JSON 语义及条件头重放原成功响应，异载荷拒绝，同键并发仅执行一次。超时保留键及原请求重试，超窗先按编号查证。锁内复核父链、规则、订单余量，数据库唯一约束兜底。批次、全量编号、冻结、累计量、状态、审计及成功幂等结果同事务，任一失败全回滚。

## 4 文件、库存与兼容

仅选 V 已固定的 READY 附件，按 mediaId 固定对象版本、kind 和 SHA-256，读取及下载沿用 V/attachments 与原 ACL。坐标沿用 PLACEMENT。仅在 W49 草稿上传增加 GERBER、STENCIL（单文件 .gbr，ASCII RS-274X，须校验格式和结束标记，≤20 MiB，拒绝压缩包及可执行内容）。不得覆盖、清理或回退到最新文件。

裸板 batchNo 不属于库存 batchId 或资产编号。按 BOM 行 componentId 进入已有目录和授权领用查询，库存批次分配仍由领用流程决定。禁止据此推断实际耗料、创建领用、变更余额或暴露成本。实际用料批次关联留待装配。旧 W49 接口和旧数据不变，无历史快照返回空，不补造序列号。

## 5 HTTP 与 reason

|HTTP|语义|
|---|---|
|400 INVALID_PARAMETER|缺键或条件头、伪填只读字段、数量单位非法、重复行、位数溢出或模式错|
|401 UNAUTHORIZED / 403 FORBIDDEN|未登录 / 可见但角色不足或项目只读|
|404 NOT_FOUND|不存在、不可见、跨项目或父链不符|
|409 STALE_VERSION / KEY_REUSED|旧版本含 ruleVersion、首次创建竞争 / 同键异请求|
|409 DUPLICATE / SERIAL_CONFLICT|重复业务编号 / 已占用完整串，不返回占用方|
|409 IMMUTABLE / VERSION_UNAVAILABLE|非法流转、已锁规则或归档写 / 版本未关联、未发布、废弃、BOM 未发布或规则缺失|
|409 QUANTITY_EXCEEDED|超过单据余量|
|413 / 415 / 503|沿用 W49 上传超限、类型不符、存储或摘要校验失败|

错误均含 data.traceId。权限先于对象细节，旧锁先于状态冲突。冲突刷新后人工确认，不静默重提。
