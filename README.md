# 智慧特种设备维保系统（电梯无纸化维保）

> 面向电梯维保单位的一体化作业系统：微信小程序现场作业 + Spring Boot 后端 + Vue3 管理端，覆盖区域抢单、签到认领、作业清单、签退上报、使用单位签署与合同收费。
>
> **最后更新**：2026-12-04（按当前代码实测）。系统事实、业务不变量与平台实测结论以 [docs/00-项目摘要.md](docs/00-项目摘要.md) 为准，开发规则见 [AGENTS.md](AGENTS.md)。
> 合规依据：TSG T5002《电梯维护保养规则》与重庆市监管平台《电梯维保记录上报接口规范 V1.5》（原文 `doc_text.txt` 为只读本地文件，不入库，全新克隆需另行获取；与实测冲突时以摘要 §4 为准）。

## 1. 业务闭环

```text
定时派单（每日 09:00 主扫 + 每 13 分钟兜底）→ 区域池发布（PENDING，不写主/配合人）
→ 主维保到场签到（GPS 围栏 + 水印自拍）即原子认领工单
→ 主维保签退前指定配合人（指定即自动登记签到，无需配合人扫码；签退前可改选）
→ 作业清单（周期项可"本次不执行"；关键项与必拍项强制照片）
→ 签退（≥30 分钟、随账号套用双人电子签名、异常项 S0—S7）→ 冻结快照并自动上报平台 2.6
→ 使用单位（客户）签字确认（小程序客户页或免登录 H5 链接）
→ 管理端归档 / PDF 导出
```

签名档案由管理端按员工维护（`sys_employee.signature_file_id`，仅管理员可写）。重庆不强制两人到场作业，但 2.6 上报要求两名维保人员平台 ID，因此**签退前必须已选配合人**且两人均须有可访问的电子签名档案，否则 `422` 阻断。

## 2. 项目组成（代码实测计数）

| 部分 | 位置 | 技术与现状 |
|---|---|---|
| 微信小程序 | 仓库根目录（微信开发者工具打开） | 原生小程序，47 页（主包 21 + 4 子包 26）；根 `services/` 12 个共享模块 + 分包私有服务 2 个；`mock/server.js` 141 条路由；支持 mock 独立演示或直连后端 |
| 自建后端 | `backend/` | Java 17 + Spring Boot 3.5.16 + MyBatis-Plus + MySQL 8 + Flyway V1—V91（89 个迁移文件，V30/V32/V69 缺号）+ JWT/BCrypt；36 个 Controller、1343 个 `@Test` |
| Web 管理端 | `admin/` | Vue3 + Vite + 自建组件库（`admin/src/ui/`，Element Plus 已移除）；33 个视图，另有开发态组件廊 |
| 联调与回归脚本 | `scripts/` | 平台 2.1—2.8 联调 PowerShell + 派单/模板/权限/客户端等回归 Node 脚本 |
| 部署 | `deploy/` + 根 `Dockerfile` | Docker Compose（MySQL 8 + backend + Nginx HTTPS）+ 多阶段分层 jar 构建 |
| 项目文档 | `docs/` | 仅 [docs/00-项目摘要.md](docs/00-项目摘要.md) 一份（docs/superpowers 为过程性规划文件，非交付文档） |

`miniapp/` 为微信开发者工具"多端应用"生成物，已 gitignore，不属于交付物。

## 3. 核心能力

- **派单与区域抢单**：每日 09:00 自动扫描到期电梯，每 13 分钟兜底自愈；到期基线按维保类型取最近一次已完成维保，同项目同日到期一次全派。工单落 `region_id` 区域快照并保持 PENDING（不带人），**主维保签到即原子认领**；落败 `1003` 回显认领人，无平台 ID `422` 且零副作用。读接口不触发派单。`APP_REGION_REQUIRED=true` 时无区域电梯不派单、无区域工单不进池、不可人工指派；维保人员可同时关联多个区域（区域集合），集合为空=不限区域，可认领/接收任意区域池工单，该开关只约束电梯与工单。管理端可对未认领 PENDING 工单人工指定主维保，派单后工单离开区域池、只出现在被指定人的待办；已签到工单仍须先退回池，不做直接换人。
- **签到（仅主维保）**：坐标必填，按电梯级→品种级→全局阈值做 Haversine 校验；电梯无坐标时留痕 `UNKNOWN`，以主维保现场定位回填 `SELF_COLLECTED` 并作为后续围栏基准。配合人**不走签到链路**，`role=ASSISTANT` 的签到请求一律 `422`。
- **配合人指定**：仅主维保本人可 `assignPartner`，候选须与工单区域有交集或为不限区域，且已完成平台人员登记；指定即合成 `assistantCheckinExtraJson`（自动登记签到，无 GPS/自拍/动态码）。签退前可改选，改选在乐观并发守卫下同事务清除旧签名快照。双人动态码链路（签发/校验/消费、逐单手写签字）**已整体移除**。
- **作业清单**：按维保类别加载 TSG 附件 A—D 模板；周期项可标记"本次不执行"；关键项及必拍项（轿顶、驱动主机、轿内显示/指令按钮、层门门锁电气触点、底坑环境）无现场照片一律 `422`（`NA` 除外）。异常项必须显式记录 S0—S7。
- **签退与上报**：校验检查项完整性、照片、作业时长（默认 ≥30 分钟）与双人电子签名（`workerPlatformId`/`assistantPlatformId` 反查员工档案，平台 ID 必须唯一关联且已有可访问签名，否则 `422`）。池化新单双人恒必填（D8）。冻结检查项与 `reportPayload` 快照后自动转发平台 2.6；失败只标记状态，仅逐条人工重报。
- **电子签名档案**：签名只存 `fileId`（`sys_employee.signature_file_id`），读路径统一经 `FileStorageService.urlOf()` 现签时效 URL。唯一维护入口为管理端 `POST /users/{id}/signature`（图片 ≤5MB，仅管理员可写）。
- **使用单位 H5 签署**：后端 `GET /sign` 匿名返回 `h5/sign.html`，复用 shareToken 接口；链接格式 `{APP_PUBLIC_BASE_URL}/sign#/r/{recordId}?t={shareToken}`，token 只在 URL hash。H5 仅在 `PENDING_CLIENT_SIGNATURE` 且未确认时可签，保持先签为准。
- **设备与急修**：小程序电梯列表/档案仅显示本人负责的电梯；现场可更正"项目名称（小区）"（与使用单位名称严格区分）。急修单登记、列表、派单、关闭与 PDF 导出。创建急修单写入 `deadline`（普通 240 分钟/困人 30 分钟），超时按 `fault_sla_enforce_from` 之后的新单升级并逐人通知。
- **合同收费与生命周期**：合同挂项目（`maintenance_contract.project_id`，同项目同一时刻仅一份有效合同）、收费账本（应收计划/收款流水，欠费按逾期派生、收款按最早到期先冲、红字冲销）、每日 09:05 临期/逾期站内提醒（`APP_BILLING_REMIND_DAYS`，默认 7）、手动催缴（同合同/期次 30 天防重）、合同编辑/终止/续签与派生状态（V83/V84），合同号按 `WB-{yyyyMM}-{三位顺序号}` 系统自动生成。
- **管理端**：工作台、组织架构、账号/角色、项目与合同、收费账本、使用单位档案、电梯台账、移交管理、维保计划、记录单复核、工单调度（含未认领维保工单人工派单）、统计报表、审计日志、上报异常/日志、平台人员登记、监管平台同步、消息模板与服务评价。
- **离线能力**：工单快照本地缓存 + 持久化补传队列，网络恢复自动补传照片/签名与检查项。
- **消息**：站内消息中心与合同收费可选的微信订阅消息（需配置 `APP_WX_SUBSCRIBE_ENABLED` 与模板 ID，未配置只发站内消息）；员工消息按收件人投递、已读按人隔离（派单按区域、人工派单按主/配合人、急修升级按派工对象/主管）。维保到期提醒的订阅消息仍未接入（见摘要 §6 C-01）。
- **系统就绪与文件治理**：管理端「系统就绪」检查公司/签名/平台 ID/区域/合同收费/移交停留等阻断与告警项；「文件治理」只读扫描文件引用与 4 年保留期（`retention_until`），默认 `REPORT_ONLY`、不自动删除。
- **移交超时提醒**：非 `ARCHIVED/VOIDED` 移交单阶段停留超过 `APP_HANDOVER_REMIND_DAYS`（默认 7 天）按当前处理角色逐人提醒，24 小时防重；可用 `POST /admin/handovers/remind-now` 人工触发。
- **日志留存**：`op_log` 默认保留 180 天，每日 03:20 分批清理。

## 4. 仓库结构

```text
├─ app.js / app.json / app.wxss   小程序入口（47 页：主包 21 + 4 子包；无原生 tabBar，custom-tabbar 菜单驱动）
├─ pages/                         小程序页面（每页 .js/.json/.wxml/.wxss 四件套）
├─ pkg-handover/ pkg-maintenance/ 分包：安装移交查验 / 维保作业
├─ pkg-admin/ pkg-client/         分包：管理端移动页 / 使用单位客户页
├─ services/                      小程序共享业务接口层（12 个模块）
├─ utils/request.js               统一请求封装（Bearer、幂等键、401、wx.request 看门狗）
├─ utils/offline.js               离线快照与补传队列
├─ config/index.js                小程序环境配置（ENV、useMock、apiBaseUrl、超时、时长下限）
├─ constants/                     枚举、错误码、权限矩阵生成镜像（源 V87 种子）
├─ mock/                          mock 契约层（server.js 141 条路由）
├─ backend/                       Spring Boot 后端（Flyway V1—V91、平台转发、文件、PDF、定时派单）
├─ admin/                         Vue3 管理端（自建组件库，33 个视图）
├─ scripts/                       联调与回归脚本（fixtures/ 为合成测试件）
├─ deploy/                        自建服务器部署（docker-compose.yml、nginx.conf）
├─ docs/                          仅 00-项目摘要.md 一份
├─ Dockerfile                     多阶段构建（管理端 dist + 后端分层 jar）
└─ README.md / AGENTS.md          项目说明与开发规则
```

开发约定（完整规则见 [AGENTS.md](AGENTS.md)）：

- 分层固定为 页面 → `services/*` → `utils/request`；页面不直接发请求，业务数据不走裸 storage；
- 新增/修改接口须两处同步：`services/`、`mock/server.js`；
- 提交前按改动范围跑根 `npm run lint`、`admin/` 三件套、`backend/` `mvn clean test`；
- 凭证、真实合同/证书、trace/HAR、`.env` 一律不入库；
- 上线门禁与未决事项见 [docs/00-项目摘要.md](docs/00-项目摘要.md) §6。

## 5. 快速开始

### 5.1 前置条件

- JDK 17、Maven 3.9+
- MySQL 8.0（本地库名 `maintenance`，Flyway 自动建表）
- Node.js 18+（建议 20 LTS）
- 微信开发者工具

#### 本地 MySQL 初始化（一次性）

```bash
# backend/scripts/local-db-init.sql 含明文口令、已 gitignore，全新克隆需自行准备：
# 建库 maintenance（utf8mb4 / utf8mb4_general_ci）+ 应用专用账号（只授权 maintenance.*）
mysql -h127.0.0.1 -P3306 -uroot -p < backend/scripts/local-db-init.sql
```

后端不用 root 跑。字符集固定 `utf8mb4` / `utf8mb4_general_ci`（不用 8.0 专属的 `utf8mb4_0900_ai_ci`，否则导入云上 5.7 库会报错）。表结构交给 Flyway 首次启动自动创建。

### 5.2 启动后端

```bash
# 1) 准备本地环境变量（只在本机 .env，严禁入库）
cp .env.example .env
# 至少填写：DB_HOST / DB_PORT / DB_NAME / DB_USER / DB_PASSWORD / JWT_SECRET
# 需要演示数据时首次启动设 SEED_DEMO_DATA=true，播种完成后改回 false

# 2) 从仓库根目录启动（加载根目录 .env；-f 指定 backend/pom.xml）
# workingDirectory 相对 backend 解析，必须传绝对路径，否则读不到根 .env 会回落 root/root：
mvn -f backend/pom.xml spring-boot:run \
  "-Dspring-boot.run.workingDirectory=$(pwd -W 2>/dev/null || pwd)"

# 健康检查：http://localhost:8080/health  →  {"code":0,"data":{"status":"UP"}}
```

`JWT_SECRET` 必须为 ≥32 字节强随机值；代码中无默认值，缺失或空白会直接启动失败。若在 `backend/` 目录直接执行 `mvn spring-boot:run`，Spring 读取的是 `backend/.env`，两种方式二选一，不要复制同一份凭证。

### 5.3 启动管理端

```bash
cd admin
npm ci
npm run dev
# http://localhost:5173 ，/api 由 Vite 代理到 http://localhost:8080
```

**开发时一律用 `5173`。** 后端 `8080` 也提供管理端，但读的是 `backend/src/main/resources/static/` 中的构建产物（gitignore 目录，不随源码更新），所以会出现"代码改了、8080 还是旧界面"。需要让 `8080` 显示最新界面时：

```bash
cd admin
npm run build:backend   # vite build + 清空并用 dist 覆盖后端 static（含 target/classes）
```

同步后浏览器可能命中旧 `index.html` 缓存，按 `Ctrl+F5` 强制刷新。

### 5.4 运行小程序

1. 微信开发者工具打开仓库根目录（工程 AppID 见 `project.config.json`）。
2. 纯前端演示：`config/index.js` 设 `useMock = true`，无需后端，所有接口走 `mock/server.js`。
3. 本地后端联调：`ENV = 'dev'`、`useMock = false`（dev 指向 `http://127.0.0.1:8080`），并勾选"不校验合法域名"。
4. 自建服务器联调：`ENV = 'prod'` 指向 `https://www.boweidt.top`；体验版/开发版需勾选"不校验合法域名"。
5. 开发/体验包可用 storage 覆盖环境而无需改源码：`wx.setStorageSync('em_config_override', { useMock: true, apiBaseUrl: 'http://127.0.0.1:8080' })`，`wx.removeStorageSync('em_config_override')` 恢复；release 包忽略该覆盖。

正式版需在域名备案 + HTTPS 完成后，将服务域名加入小程序后台的 **request / uploadFile 合法域名**。上传走 `services/upload.js` 的 `wx.uploadFile`；云托管已下架，不再使用 `wx.cloud.callContainer`。

### 5.5 演示账号

登录统一为 `POST /auth/login`（手机号 + 密码），后端按账号自动识别员工/客户主体；登录成功后尝试自动 `wx.login` 绑定 openid（绑定失败不阻断登录）。`SEED_DEMO_DATA=true` 首次启动会向**空库**播种 14 个账号（10 个内部 + 4 个客户），密码统一 `123456`：

| 账号 | 角色 | 用途 |
|---|---|---|
| `13800000009` | PLATFORM_ADMIN（唯一全权管理员；SYS_ADMIN/ADMIN 已并入） | 管理端全功能 |
| `13800000002` | LEADER 班组长 | 管理端只读 |
| `13800000001` / `13800000004` | MAINT_TECH 维保人员 | 小程序作业（主维保/配合候选，同班组"维保一班"） |
| `13800000011` | MAINT_TECH | 维保人员（维保一组） |
| `13800000013` / `13800000014` / `13800000017` | INST_PM / INST_CLERK / INSTALLER | 安装部项目负责人 / 资料员 / 安装员 |
| `13800000015` | MAINT_MGR | 维保部经理 |
| `13800000003` / `13800003005` | CLIENT_ADMIN | 世纪物业 / 蓝湾物业管理员 |
| `13800000012` / `13800000018` | CLIENT_SIGNER | 世纪物业签字人 |

> 管理端登录带 `client=admin` 做角色白名单校验，`MAINT_TECH` / 客户账号返回 403。客户账号在管理端「使用单位档案 → 客户账号」开通/停用/重置口令，不在「账号管理」中开通。班组数据权限：种子仅在 `sys_employee` 为空时写入；已建库若缺班组，班组长工单列表会为空，需在管理端补齐。

## 6. 配置与环境变量

本地放在根目录 `.env`（gitignore），生产放在容器环境变量。`.env.example` 只有变量名与格式说明。完整键表以 `.env.example` 与 `backend/src/main/resources/application.yml` 为准。

| 变量 | 说明 |
|---|---|
| `DB_HOST` / `DB_PORT` / `DB_NAME` / `DB_USER` / `DB_PASSWORD` | MySQL 连接；也兼容 `DB_USERNAME` |
| `JWT_SECRET` / `JWT_EXPIRE_HOURS` | 自建 JWT 签名密钥（≥32 字节，无默认值，缺失即启动失败）/ 会话有效期（默认 72 小时） |
| `WX_APPID` / `WX_APPSECRET` | 微信 `jscode2session` 换取 openid；未配置时绑定/一键登录返回 `2001` |
| `WX_GATEWAY_TRUST_SELF_SIGNED` / `WX_GATEWAY_TRUSTED_SHA256` | 云出口自签网关证书放行：前者仅对 `jscode2session` 按 CN 放行（默认 false），后者为 SHA-256 指纹白名单（逗号分隔，支持轮换） |
| `REG_AUTH_LOGIN_URL` / `REG_API_BASE_URL` | 监管平台登录地址与业务根路径 |
| `REG_USERNAME` / `REG_KEY` / `REG_APPCODE` / `REG_SECRET` | 平台凭证，只允许环境变量 |
| `REG_LEGACY_UPLOAD_ENABLED` | 平台 2.8 存量记录提交开关，默认 `false` |
| `APP_LEGACY_MODULES_ENABLED` | 已裁合规矩阵台账模块总开关，默认 `false`（一律 403） |
| `SEED_DEMO_DATA` | 演示种子开关（别名 `DB_SEED_DEMO`），生产必须 `false` |
| `APP_WORK_DURATION_MINUTES` | 签到→签退最短作业时长，默认 30 |
| `APP_CHECKIN_THRESHOLD_METERS` | 签到定位全局阈值（米），默认 200；电梯级阈值优先 |
| `APP_BILLING_REMIND_DAYS` | 合同收费临期提醒天数，默认 7 |
| `APP_WX_SUBSCRIBE_ENABLED` / `APP_WX_SUBSCRIBE_BILLING_TEMPLATE_ID` / `APP_WX_SUBSCRIBE_BILLING_PAGE` / `APP_WX_SUBSCRIBE_MINIPROGRAM_STATE` | 合同收费微信订阅消息：开关、模板 ID、跳转页、小程序版本；未配模板只发站内消息 |
| `COS_BUCKET` / `COS_REGION` / `COS_AUTH_URL` | 对象存储；托管桶走内网临时凭证 |
| `COS_SECRET_ID` / `COS_SECRET_KEY` | 仅自建 COS 桶联调时使用 |
| `LBS_AMAP_KEY` / `LBS_TENCENT_KEY` | 逆地址解析 key，不入库 |
| `FILE_STORAGE_DIR` / `APP_FILE_ROOT` / `APP_PUBLIC_BASE_URL` | 本地文件目录（COS 模式下为写穿缓存）/ 反向代理部署时文件 URL 基址（prod 必填） |
| `APP_TRUST_FORWARDED_HEADERS` | 仅在服务只经可信反代/网关访问时置 true；默认 false，防止伪造 X-Forwarded-For 绕过登录限流 |
| `APP_FAULT_SLA_MINUTES` / `APP_TRAPPED_SLA_MINUTES` | 急修 SLA（分钟），普通故障默认 240、困人默认 30；创建时写入 deadline |
| `APP_HANDOVER_REMIND_DAYS` | 移交单阶段停留超过 N 天提醒当前处理角色，默认 7；24 小时防重 |
| `APP_REGION_REQUIRED` | 区域强校验开关，默认 false；开启后无区域电梯不派单、无区域工单不进池、不可人工指派；维保人员可关联多个区域，空集合表示不限区域 |
| `APP_OP_LOG_RETENTION_DAYS` | 操作日志保留天数，默认 180；每日 03:20 分批清理 |
| `APP_FILE_RETENTION_YEARS` | 文件保留年限，默认 4 年；到期只进留存报告，不自动删除 |
| `SERVER_PORT` | 本地默认 8080；容器固定 80 |

> **自动重试未实现**：`originalRecordId` 幂等性未经平台书面确认前，后端没有自动重试逻辑；上报失败只保留状态并支持逐条人工重报。

小程序 `config/index.js`：`ENV`（`dev`/`prod`）、`useMock`、`apiBaseUrl`、`minWorkDurationMinutes`（默认 30，测试时临时调小、回归前恢复）。管理端开发期由 Vite 将 `/api` 代理到 8080，生产由 `VITE_API_BASE` 或同域静态资源访问。

## 7. 三端说明

### 7.1 小程序（47 页：主包 21 + 子包 26）

页面清单以 `app.json` 为准（4 个子包：pkg-handover 8 / pkg-maintenance 6 / pkg-admin 8 / pkg-client 4；无原生 tabBar，custom-tabbar 菜单驱动）。

- 页面只调 `services/*`，不直接 `wx.request` / `wx.uploadFile`；
- 所有 POST/PUT/PATCH 自动带 `X-Idempotency-Key`；401 清登录态并跳登录页；
- 工单数据可本地快照，断网时先写本地并在网络恢复后补传；
- 定位权限仅用于签到，`requiredPrivateInfos` 已声明 `getLocation`。

### 7.2 后端（`backend/`）

- 统一响应 `{code, message, data}`，业务码表见 `constants/index.js` 与 `mock/server.js`；
- JWT 鉴权；平台凭证只存在后端进程，不向前端下发；
- Flyway 自动迁移；库不存在时由 JDBC `createDatabaseIfNotExist` 自动创建；
- 平台 token 进程内缓存，TTL = `expires_in − 60s`；401 清缓存重登重试仅限查询类，写请求（2.3/2.4/2.6/2.8）绝不重放；
- 文件：`/files/upload` 代理上传 COS（或本地磁盘）；`GET /files/{id}` 必须带 `?s=` 时效签名（默认 1 小时）；配置 COS 时 COS 为唯一持久化源，本地磁盘为写穿/写回缓存；
- PDF：维保记录、急修单、移交查验模板可导出；
- 定时任务：每日 09:00 派单 + 每 13 分钟兜底、每日 09:05 合同收费提醒；读接口不产生写副作用。

```bash
mvn -f backend/pom.xml clean test    # 1343 个 @Test（surefire 配 -Djdk.attach.allowAttachSelf=true）
```

### 7.3 管理端（`admin/`）

按 `admin/src/router/index.js` 分组：概览（工作台）、公司管理（组织架构/账号/角色/使用单位档案）、项目管理（项目与合同/收费账本）、电梯管理（台账与档案）、维保管理（移交/计划/记录复核/工单调度）、急修报修（工单详情）、系统（统计/审计/迁移核对/配置）、数据对接（上报异常/日志、平台登记人员、监管平台同步）、监管与运营（消息模板、服务评价、大屏调度）。

统计报表的 KPI 由 `GET /stats` 后端聚合：最近 90 天的一次合格率、双签完整率、SLA 达成率，当前点值的待复核积压，以及未来 90 天的合同临期数；按当前账号数据范围统计，分母为 0 时显示「暂无数据」。

角色与权限（后端强校验，前端隐藏只是体验优化）：

- 授权事实源：`sys_role` / `sys_capability` / `sys_role_capability`（13 规范角色 × 86 业务能力码 + `console:read/console:write`，三态 Y/C/DENY）；管理端「角色权限矩阵」可编辑，`PLATFORM_ADMIN` 冻结。
- 管理端登录白名单由 `sys_role.admin_console` 决定；维保人员/客户账号登录 403。

```bash
cd admin
npm run lint && npm test && npm run build
```

Windows 下 esbuild 报 `Access is denied` 时，把 `TMP`/`TEMP` 指向 `admin/.tmp-build` 再构建。

## 8. 监管平台对接（实测优先）

- 业务根路径：`https://tzsb.scjgj.cq.gov.cn:1443/api/wlw/maintenance/`；除登录外全部接口需 `Authorization: Bearer`。
- **2.1 登录**：实际为 **GET + URL 查询串**（规范原文的 POST + Body 有误）。
- **2.2—2.8**：POST + `application/x-www-form-urlencoded`；2.3/2.4 为 **multipart + 文件**（`contractFile` / `certificateFile` 必传）。
- **2.3**：参数名实为 `useUnitName`；2.5 须先有 2.3 服务关系。
- **2.6**：`workMan2Id` **必填**，单人作业也要传第二人 ID（D8 双人必填的源头）；不校验电梯使用单位是否已建 2.3 关系，但本单位平台侧须保留至少一条有效 2.3 关系（2.4 依赖）。
- **2.7**：不支持按 `elevatorCode` 查询；按 `factoryNumber` / `registrationCode` / `deviceCode` 逐台查询，命中后回填未脱敏的 `elevatorAdminister*` / `emergencyPhone`；返回键为 `useUnitEntityID`（大写 ID，需兼容规范拼写）。
- **2.8**：存量记录提交由 `REG_LEGACY_UPLOAD_ENABLED` 控制，默认关闭。
- **token**：JWT，`expires_in ≈ 3599`，缓存 TTL = `expires_in − 60s`；五类手机号互斥平台不校验，本系统已移除相关门禁，仅保留账号唯一性 `1002`。
- **幂等**：相同 `originalRecordId` 重放返回成功但无法经 API 判定是否重复 → 书面确认前**禁止任何自动重试**。

完整实测证据、平台侧残留测试数据与环境事实见 [docs/00-项目摘要.md](docs/00-项目摘要.md) §4。

## 9. 部署（自建服务器）

```text
小程序 ──► https://<域名>/api/* ──► Nginx ──► backend 容器（Spring Boot :80）
管理端 ──► https://<域名>/*      ──► Nginx ──► 同容器静态资源（admin/dist）
                                        └──► MySQL 8 容器（Flyway 自动建表）
```

- 根目录 `Dockerfile` 多阶段构建：Node 20 构建管理端 → Maven 打包后端 → JRE 17 jammy 运行；采用 Spring Boot 分层 jar（`JarLauncher`），避免整包镜像拉取超时。
- `deploy/docker-compose.yml` 编排 MySQL + backend + Nginx HTTPS，证书放 `deploy/certs/`（含私钥，切勿入库）：

  ```bash
  docker compose --env-file .env -f deploy/docker-compose.yml up -d --build
  ```

- 容器监听 `80`，健康检查 `GET /health`；Nginx 访问日志只记 `$uri`，避免文件签名进入日志。
- **V84 迁移前置**：启动会自动检查重复合同号并中止并列出修复清单；升级旧库前先执行 `scripts/preflight-migration.sql`，按 `scripts/fix-duplicate-contract-no.sql` 人工订正后再启动。
- 生产必须设置 `SEED_DEMO_DATA=false`、强 `JWT_SECRET`、`APP_PUBLIC_BASE_URL`、`COS_*`，并注入 `WX_APPID/WX_APPSECRET` 与平台凭证。
- 原微信云托管服务已下架，旧后端/旧数据库不再可用；部署细节见摘要 §5。

## 10. 安全与合规

- 平台凭证 `REG_*`、`WX_APPSECRET`、`JWT_SECRET`、COS 密钥、LBS key **只允许**存在于本地 `.env` 或容器环境变量，严禁入库、写入文档/注释或下发前端。
- openid 只接受 `wx.login` code 经后端 `jscode2session` 换取；不信任 `X-WX-OPENID` 请求头，无 `dev_openid` 兜底。
- 文件读取必须带 URL 时效签名；数据库只存不带签名的稳定地址。
- 日志脱敏：不打印完整 token、手机号、openid、平台密钥；签名与 token 不入访问日志。
- 管理端不提供平台凭证配置界面，也不提供批量自动重试入口。
- 合规底线：任何可能导致监管平台出现错误/虚假数据的缺陷一律按 Blocker 处理（绕过归属/状态校验 = 代签到/代签退）。
- 上线前仍需完成 P0 门禁：幂等书面确认、真实凭证复跑、30 分钟时长口径、三端人工验收、维保到期提醒订阅消息接入（合同收费订阅消息已实现但待真机验证）、4 年留存归档（见摘要 §6）。

## 11. 测试与 CI

| 范围 | 命令 |
|---|---|
| 小程序（根目录） | `npm run lint` |
| 管理端 | `cd admin && npm run lint && npm test && npm run build` |
| 后端 | `mvn -f backend/pom.xml clean test`（先 clean 避免 `target/classes` 旧迁移副本触发 `MigrationIntegrityTest`） |
| 回归脚本 | 12 个 `node scripts/verify-*.js` + `node scripts/generate-permission-mirror.js --check`（CI 共 13 项：dispatch / templates / handover-template / login-flow / report-recovery / config-examples / location-auth / fault-flow / permission-mirror / service-contract / miniapp-routes / package-boundaries / client-routes） |
| 平台联调 | `scripts/*.ps1`（写操作会产生平台真实数据，执行前确认） |

CI（`.github/workflows/backend-build.yml`）三个 job：

- `build`：后端 `mvn clean test`、12 个 `verify-*.js` + 权限镜像 check、根 lint、admin lint/test/build；
- `integration-tests`：真实 MySQL 下跑 `*IntegrationTest`（事务回滚/并发/幂等租约）；
- `dependency-check`：OWASP 依赖漏洞扫描（阈值 High+，NVD 缓存加速）。

### 11.1 人工验收清单（开发/演示）

1. 平台管理员登录 → 「系统就绪」`ready=true`、无阻断项；「文件治理」显示只读报告、无删除入口。
2. 主维保登录 → 区域池看到工单 → 签到（原子认领）→ 指定配合人 → 填完清单 → 签退。
3. 签退后发起客户签署 → 使用单位凭 `X-Share-Token` 签字 → 记录 `CONFIRMED/ARCHIVED`。
4. 管理端导出 PDF；检查审计日志有对应动作。
5. 急修：新建普通/困人单后检查 `deadline`；超时后升级标记/逐人消息。
6. 移交：超期单触发提醒；重复触发 `sent=0`（24 小时防重）。
7. 消息：两个员工分别登录，同一消息已读互不影响。
8. 区域开关：`APP_REGION_REQUIRED=true` 时无区域电梯派单 `422`、无区域工单不出现在员工池；维保人员可挂多个区域，无区域=不限区域。

## 12. 文档索引

| 文档 | 内容 |
|---|---|
| [docs/00-项目摘要.md](docs/00-项目摘要.md) | 系统事实、业务不变量、平台实测证据、部署、上线门禁（docs/ 唯一交付文档） |
| [AGENTS.md](AGENTS.md) | 项目规则（分层/安全红线/编码/提交检查） |

> 文档体系收敛为上述两份 + 本 README；旧 docs/01—16 及测试报告已删除，历史内容可从 git 历史检索。

## 13. 许可证

[MIT](LICENSE)
