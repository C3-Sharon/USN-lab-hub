# W50 前端真实联调证据

本目录记录第 14 周（M04-W03 / W50）资源盘点录入与独立双签复核的前端真实联调结果。

## 环境

- 前端：Vite dev server，`http://127.0.0.1:5173`
- 后端：真实 Java 后端，`http://127.0.0.1:8080`
- 数据库：隔离库 `usn_hub_v15_test`
- 浏览器：Playwright 驱动 Edge headless
- mock：关闭（真实接口）

## 走查链路

1. `keeper001`（STOCK_KEEPER）登录，查看盘点列表。
2. `keeper001` 建单（批次 1），锁定账面快照。
3. `keeper001` 录入实盘数量并提交，单据进入 `PENDING_REVIEW`。
4. `admin`（SYSTEM_ADMIN）独立复核通过，单据进入 `POSTED`，版本 2。

## 截图清单

- `01-list-keeper.png`：盘点列表
- `02-create-draft.png`：建单后 DRAFT 实盘录入
- `03-pending-detail-keeper.png`：提交后待复核详情（盘点人视角）
- `04-pending-detail-admin.png`：待复核详情（复核人视角）
- `05-posted-detail-admin.png`：复核通过后已入账详情
- `list-{1440x900,1280x800,390x844}.png`：列表三视口
- `detail-{1440x900,1280x800,390x844}.png`：详情三视口

## 结果

- 流程：创建 -> 提交 -> 复核通过，全程真实后端，无 mock。
- API 错误：0
- 详情：`e2e-result.json`
