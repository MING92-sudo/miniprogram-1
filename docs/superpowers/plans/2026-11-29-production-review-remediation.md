# 生产审核缺陷修复计划

> **For agentic workers:** 按批次逐任务实施，每个任务独立提交、独立可回滚。Steps 用 checkbox（`- [ ]`）跟踪。

**Goal:** 消除 2026-11-29 全栈生产审核发现的高/中危缺陷，并落地低危卫生项；不改变任何业务不变量（见 `docs/00-项目摘要.md` §3）。

**Architecture:** 后端改动集中在 `auth/`（审计、限流）、`config/`（IP 透传、COS 默认值）、`service/`（提醒去重、幂等清理、用户事务）、`controller/`（下线旧端点、健康检查）。数据库只追加 Flyway V74+。小程序仅改 `utils/request.js` 调用方与 `config/index.js`。

**Tech Stack:** Java 17、Spring Boot 3.3.4、MyBatis-Plus、MySQL 8、Flyway、JUnit 5、Mockito；微信小程序 CommonJS；Vue 3。

**Spec:** 本文件即方案；审核原始结论见工作区记忆 `.workbuddy/memory/2026-11-29.md`。

## Global Constraints

- 不修改已执行过的 Flyway 迁移，只追加 V74 起的新版本。
- 不触碰业务不变量：签到围栏、双人动态码、派单基线、工单发号、上报快照、单账号单会话。
- `originalRecordId` 幂等链路不新增任何自动重试、批量重报或定时补偿（AGENTS §3.3）。
- 不操作生产数据库，不调用监管平台写接口；未经用户确认不提交、不推送。
- 每个任务完成后按 AGENTS §6 自检：`mvn test`（后端）、`npm run lint`（小程序）、`npm run lint && npm test && npm run build`（管理端）。
- 涉及云端环境变量的改动，**先过前置门禁 G0（控制台核对变量已配好），再执行 Task 12 去掉默认值，最后发版**。顺序错误会让文件静默落到容器临时盘、重建即丢。

## 已确认事实（影响修法，实施前勿重复调查）

- 监管平台 token 允许并发，仅受有效期约束；实测报文 `code` 为数字 200、`expires_in` 为数字 3599。现有 `PlatformTokenService` 解析与 TTL（`expires_in - 60`）正确，**无需改造**。
- 小程序 `services/`、`pkg-*/`、`pages/` 与管理端 `admin/src` 均无任何代码调用 `/unit/login`、`/unit/login-by-wechat`、`/unit/bind-wechat`、`/unit/accounts`、`/unit/account/password`。
- `op_log.path` 为 `VARCHAR(128) NOT NULL`，`AuditInterceptor` 当前写入未截断 URI。
- `AppFile` 无上传者字段；`idempotency_key.created_at` 无索引。
- 最新迁移为 V73。
- 云托管 `container.config.json`：`minNum=0, maxNum=5`，定时任务与限流器均面临多副本场景。
- 当前 `application.yml:84` 的 `cos-bucket` 默认值为生产桶 `7072-prod-d3gg6nba2f3160af9-1498557567`；本地 `.env` 仅设了 `COS_REGION`/`COS_AUTH_URL`，`COS_BUCKET` 与静态密钥均为空。删除默认值后，若生产控制台未配 `COS_BUCKET`，`cosConfigured()` 返回 false，文件存储静默降级为本地临时盘。

## Review Focus

- 审计：成功/失败判定必须基于真实业务码；超长 URI 不得静默丢审计；角色变更必须有可追责记录。
- 多副本：同一记录的提醒只能推送一次；幂等清理不能锁表；「需人工核对」的幂等行必须保留。
- 安全：信任代理头的前提是服务只能经网关访问；下线旧端点前再次全局 grep 调用方。
- 兼容：审计路径扩展后不得拦截或改变任何现有响应；健康检查改造不得触发缩容雪崩。

---

## 前置门禁 G0（任何批次发版前先做）：确认 COS 生产配置

**Files:** 无代码改动；仅云托管控制台核对 + 启动日志/接口核验。

**为什么必须最先做:** 当前 `application.yml:84` 的 `cos-bucket` 写死了生产桶默认值。生产环境即使控制台一个 COS 变量都没配，应用仍能"看起来正常"地走 COS——因为用的是默认值。所以**不能**拿"现在上传正常"当作控制台已配好的证据。一旦默认值被删除而控制台未配，`cosConfigured()` 返回 false，文件存储静默切到容器本地临时盘，容器重建即丢文件。

**门禁通过标准（2026-11-29 修正）:** 唯一阻塞项是 `COS_BUCKET` 非空且值为生产实际桶——只要它在控制台配好，删掉 `application.yml` 的默认值后 `cosConfigured()` 仍为 true，文件不会降级到临时盘。`COS_REGION` 建议显式配置（用户已配 `ap-shanghai`）。`COS_AUTH_URL` 未配时走默认值（正是内网凭证地址，功能正常）；`APP_PUBLIC_BASE_URL` 未配时文件 URL 走 Host 头拼接（Host 头投毒风险另立低危项，见 Task 14）——这两项都**不影响文件持久化**，不再作为 G0 阻塞条件。

- [x] **Step 1（人工，控制台）核对变量清单** — 2026-11-29 用户确认：云托管服务环境变量中**只配置了 `COS_BUCKET` 和 `COS_REGION` 两项**，其余三项未配。这一事实与 `/files/sts` 实测结果完全吻合（见 Step 3）。

进入云托管 `springboot-l1ws` 服务的环境变量配置页，逐项确认：

| 变量 | 实际状态 | 是否 G0 阻塞项 | 有默认值会掩盖漏配？ |
|---|---|---|---|
| `COS_BUCKET` | 已配置（日志/接口显示 `7072-prod-d3gg6nba2f3160af9-1498557567`） | **是**（唯一阻塞项） | 是（`application.yml:84` 写死生产桶） |
| `COS_REGION` | 已配置（`ap-shanghai`） | 否（建议配，默认同值） | 是（默认 `ap-shanghai`） |
| `COS_AUTH_URL` | 未配，走默认值 | 否 | 是（默认 `http://api.weixin.qq.com/_/cos/getauth`，恰为内网凭证地址，功能正常） |
| `APP_PUBLIC_BASE_URL` | 未配，走 Host 头拼接 | 否（低危项，见 Task 14） | 是（默认空） |
| `COS_SECRET_ID` / `COS_SECRET_KEY` | 未配（托管桶场景正确） | 否 | 否（默认空） |

> 记录时只写 bucket/region/域名/是否存在，不要把凭证值写入方案或工作日志。

> **⚠️ 勿与 `REG_API_BASE_URL` 混淆：** 后者是监管平台上报地址（`https://tzsb.scjgj.cq.gov.cn:1443/api/wlw/maintenance/`，出站，供 `PlatformClient` 使用）；`APP_PUBLIC_BASE_URL` 是本系统对外文件 URL 的域名（入站，供 `FileStorageService.resolveBase()` 使用），目标值为小程序 prod `apiBaseUrl`。两者方向相反，混填会让文件 URL 指向监管域名、图片/pdf 全部打不开。

- [x] **Step 2（生效性核验，不改动代码）确认当前生效的配置来源** — 启动日志核验已通过（2026-11-28 19:48，实例 `springboot-l1ws-232`）：

  > `2026-11-28T11:48:09.418Z INFO 1 --- [maintenance-backend] [main] c.c.m.service.FileStorageService : 文件存储: 腾讯云 COS（bucket=7072-prod-d3gg6nba2f3160af9-1498557567, region=ap-shanghai，云托管内网临时凭证）`

  COS 模式已生效，bucket/region 与预期一致。**证据边界：** `cos-bucket` / `cos-region` / `cos-auth-url` 的默认值恰好等于预期值，因此日志**无法**区分「环境变量生效」与「用了代码默认值」——这一项由 Step 1 控制台核对覆盖，不能靠日志替代。

  `POST /files/sts` 核验（**已完成，实测数据见 Step 3**）：需管理端 token，body 可为 `{}`。断言 `data.mode == "COS"` 且 `data.bucket` 与预期一致；另用哨兵 `X-Forwarded-Host` 判断 `APP_PUBLIC_BASE_URL` 是否生效（详见 Step 3）。

- [x] **Step 3（留证，已完成）** 控制台变量清单（用户确认）与 `/files/sts` 实测响应均已贴入下方。**G0 已通过，Task 12 Step 3（删除默认值）解锁。**

  **留证模板（复制填写，凭证值不要写入）：**

  | 变量 | 是否存在 | 值（非凭证） | 核对人 / 时间 |
  |---|---|---|---|
  | `COS_BUCKET` | ☑ 是 | `7072-prod-d3gg6nba2f3160af9-1498557567`（日志/接口实测） | 用户确认 2026-11-29 |
  | `COS_REGION` | ☑ 是 | `ap-shanghai`（日志/接口实测） | 用户确认 2026-11-29 |
  | `COS_AUTH_URL` | ☐ 否 | 走默认值 `http://api.weixin.qq.com/_/cos/getauth`（接口实测） | — |
  | `APP_PUBLIC_BASE_URL` | ☐ 否 | 未配，`uploadUrl` 走 Host 头（哨兵实测）→ Task 14 | — |
  | `COS_SECRET_ID` / `COS_SECRET_KEY` | ☑ 均空 | —（托管桶场景正确） | 用户确认 2026-11-29 |

  **`/files/sts` 生产实测（2026-11-29 16:09，管理端 ADMIN token）：**

  - 正常请求：`mode=COS`、`bucket=7072-prod-d3gg6nba2f3160af9-1498557567`、`region=ap-shanghai`、`authUrl=http://api.weixin.qq.com/_/cos/getauth`、`uploadUrl=https://springboot-l1ws-321794-10-1498557567.sh.run.tcloudbase.com/files/upload`
  - 哨兵请求（注入 `X-Forwarded-Host: sentinel-probe.invalid`）：`bucket/region/authUrl/allowPrefix` 均不变，但 `uploadUrl` 变为 `https://sentinel-probe.invalid/files/upload`。

  **判定（修正）：** `APP_PUBLIC_BASE_URL` 确实未配，与用户陈述一致（用户明确只配了 `COS_BUCKET` / `COS_REGION` 两项）。`resolveBase()` 在 `publicBaseUrl` 为空时回退到请求 Host 头，故 `uploadUrl` 随哨兵 Host 变化——这是**预期行为**，不是配置事故。`authUrl` 返回默认值 `http://api.weixin.qq.com/_/cos/getauth`，恰为云托管内网凭证地址，托管桶场景功能正常。

  **结论：G0 通过。** `COS_BUCKET`（唯一阻塞项）已配且值为生产桶，`COS_REGION` 已配，`cosConfigured()` 返回 true，**Task 12 Step 3（删生产桶默认值）解锁**。
  - `APP_PUBLIC_BASE_URL` 未配导致的 Host 头投毒风险不阻塞本任务，已登记为低危项（Task 14）：建议配成小程序 prod `apiBaseUrl`，配后复测 `uploadUrl` 不再随 `X-Forwarded-Host` 变化即关闭该项。
  - `COS_AUTH_URL` 未配可保持现状；若未来云托管内网凭证地址变更，需同步更新该默认值。

- [ ] **Step 4（未通过时的处理）** 若 `COS_BUCKET` 未配：先在控制台补齐并重启实例，回到 Step 2 重新核验；**不要**先删默认值来"倒逼"发现问题——那段时间里上传的文件会落临时盘且无法找回。

**回滚:** G0 本身不改代码，无回滚。若后续 Task 12 发布后日志出现 `文件存储: 本地磁盘`，立即把 `cos-bucket` 默认值加回并发版（或补配环境变量），并核对降级期间产生的文件是否需要补传。

---

## 批次 P0（本周）：审计可信 + 旧入口下线 + 限流修正

### Task 1: 审计结果码真实化 + URI 截断

**Files:**
- Modify: `backend/src/main/java/com/cqwlw/maintenance/auth/AuditInterceptor.java`
- Modify: `backend/src/main/java/com/cqwlw/maintenance/common/GlobalExceptionHandler.java`
- Test: `backend/src/test/java/com/cqwlw/maintenance/AuditInterceptorTest.java`

**根因:** `afterCompletion(request, response, handler, ex)` 的 `ex` 在 `@ExceptionHandler` 兜底后恒为 null（Spring `processDispatchResult` 以 `triggerAfterCompletion(request, response, null)` 调用）。

- [x] **Step 1: 写失败测试**

用 MockMvc 对 `/admin/**` 任一写端点发触发 `BizException(422)` 的请求，捕获 `OpLogMapper.insert` 的实参，断言 `result == "FAILED"`；再发 260 字符路径，断言 `path.length() <= 128` 且 `insert` 被调用。

- [x] **Step 2: 验证旧实现失败**

Run: `mvn -f backend/pom.xml "-Dtest=AuditInterceptorTest" test` — Expected: 两例 FAIL。

- [x] **Step 3: 实现**

`GlobalExceptionHandler` 每个处理方法在返回前写 request attribute（新增常量 `AuditInterceptor.ATTR_RESULT_CODE`）：`handleBiz` 写 `e.getCode()`，其余 4xx 处理器写 400/404/405/415，`handleUnknown` 写 500。
`AuditInterceptor.afterCompletion` 改为：

```java
Object code = request.getAttribute(ATTR_RESULT_CODE);
boolean failed = code != null || ex != null || response.getStatus() >= 400;
log.result = failed ? "FAILED" : "SUCCESS";
log.path = uri.length() > 128 ? uri.substring(0, 128) : uri;
```

- [x] **Step 4: 验证** Run 同上，Expected: PASS；再跑全量 `mvn -f backend/pom.xml test`。

**风险/回滚:** 仅影响审计写入；回滚即还原两个文件。

### Task 2: 补齐审计覆盖范围

**Files:**
- Modify: `backend/src/main/java/com/cqwlw/maintenance/config/WebConfig.java`
- Modify: `backend/src/main/java/com/cqwlw/maintenance/controller/UserController.java`
- Test: `backend/src/test/java/com/cqwlw/maintenance/UserControllerAuditTest.java`（新建）

- [x] **Step 1: 写失败测试**

对 `POST /users`、`POST /users/{id}/roles`、`POST /unit/accounts`、`PUT /settings/x` 以 ADMIN 身份发请求，断言 OpLog 被写入；对 `POST /users/{id}/roles` 断言 `SysAuditLog` 新增一条含目标用户与角色列表的记录。

- [x] **Step 2: 验证旧实现失败** Run 新测试，Expected: FAIL。

- [x] **Step 3: 扩展拦截器路径**

`AuditInterceptor` 的 `addPathPatterns` 追加：`/users/**`, `/org/**`, `/projects/**`, `/invites/**`, `/grants/**`, `/elevator-changes/**`, `/settings/**`, `/export-approvals/**`, `/regions/**`, `/contracts/**`, `/handovers/**`, `/unit/accounts`。
不改 `AdminRoleInterceptor` 与 `AuthInterceptor` 的路径，鉴权边界保持不变。

- [x] **Step 4: 角色变更写业务审计**

在 `UserController` 注入 `AuditLogService`，`create`、`disable`、`resign`、`assignRoles` 成功后调用 `appendAudit(actor, action, targetId, "SUCCESS", detail)`，`detail` 记录变更前后的角色列表（**不记录口令/初始口令**）。落库失败只告警不影响主流程（沿用 `AuditLogService` 契约）。

- [x] **Step 5: 验证** Run 新测试 + 全量 `mvn test`。

**风险:** `/handovers/**` 与 `/users/**` 的 GET 不记（拦截器已按方法过滤），对现有响应零影响。

### Task 3: 下线旧使用单位门户入口

**Files:**
- Modify: `backend/src/main/java/com/cqwlw/maintenance/controller/UnitAccountController.java`
- Modify: `backend/src/main/java/com/cqwlw/maintenance/config/WebConfig.java`
- Modify: `backend/src/main/java/com/cqwlw/maintenance/service/UnitAccountService.java`
- Test: 相关 `UnitAccount*Test`、`AuthControllerLogoutTest`

- [x] **Step 1: 再次确认零调用方**

Run: `grep -rn "unit/login\|unit/bind-wechat\|unit/accounts\|unit/login-by-wechat" services pkg-* pages components utils app.js admin/src mock` — Expected: 仅 mock/测试夹具，无生产调用。

- [x] **Step 2: 删除端点**

删除 `UnitAccountController` 中 `createAccount`、`login`、`loginByWechat`、`bindWechat`、`changePassword` 五个映射及控制器本身；`WebConfig` 排除列表移除 `/unit/login`、`/unit/bind-wechat`、`/unit/login-by-wechat`。
`UnitAccountService` 保留 `changePassword` 之外的 `@Deprecated` 方法一并删除；`JwtService.issueUnit` 若无其他调用方同步删除，**但 `AuthInterceptor` 对 `ut=1` 令牌的分流分支必须保留**（存量旧令牌需自然过期并只能访问 `/unit/`）。

- [x] **Step 3: 验证** Run: `mvn -f backend/pom.xml test`；手动 `POST /unit/login` 期望 404。

**风险:** 存量仍持 `ut=1` 门户令牌的用户在令牌到期前仍可访问 `/unit/*`（到期即失效，prod profile 24h）。如需立即失效，另立任务。

### Task 4: 登录限流按真实 IP 分桶 + 有界内存

**Files（实际）:**
- Modify: `backend/src/main/java/com/cqwlw/maintenance/auth/LoginRateLimiter.java`
- Modify: `backend/src/main/java/com/cqwlw/maintenance/auth/AuthController.java`
- Create: `backend/src/main/java/com/cqwlw/maintenance/auth/ClientIp.java`
- Test: `LoginRateLimiterTest.java`（改）、`ClientIpTest.java`（新）、`ResetPasswordByWechatTest.java`（改）

> **实现偏离原方案（2026-11-29）：** 原 Step 1/2 计划用 `server.forward-headers-strategy: framework` 全局采信 XFF。评估后**否决**——该策略同时让 `getServerName()` 采信 `X-Forwarded-Host`，会放大 Task 14 登记的「文件 URL Host 头投毒」风险。改为**局部方案**：新增 `ClientIp.of(request)` 工具，仅读取 `X-Forwarded-For` 第一段用于限流分桶，不改 Spring 全局请求语义；`application-prod.yml` 不变。

- [x] **Step 1（原计划：生产 IP 事实确认）→ 改为：确认局部方案前提**

前提：服务只经云托管网关暴露、容器不直接暴露公网，否则攻击者可伪造 XFF 绕过限流。云托管架构满足此前提；**发布后仍需实测一次**：从公网两个不同来源调登录，确认限流按来源 IP 而非网关 IP 分桶。

- [x] **Step 2（原计划：全局代理头配置）→ 改为：新增 ClientIp 工具 + 在 AuthController 两处限流调用点使用**

`ClientIp.of(request)`：取 `X-Forwarded-For` 第一段，为空则回退 `getRemoteAddr()`。`AuthController.login` 与 `resetPasswordByWechat` 的 `ip` 均改用此工具。单测 `ClientIpTest` 覆盖多跳 XFF / 无头 / 空白头。

- [x] **Step 3: 写失败测试**

`statesMapIsBounded`（5000 个 identity，断言 states ≤ 上限）、`purgeExpiredRemovesStaleStates`（超过 window+lock 后清理）— 先验证旧实现 FAIL。

- [x] **Step 4: 实现**

`State` 增加 `lastTouchedMillis`；`@Scheduled(fixedDelay = 60_000) purgeExpired()` 清理 `now - lastTouched > windowMillis + lockMillis` 的条目；`state()` 在 size 达硬上限（默认 50_000）时先 purge 再 `evictOldest()` 淘汰最旧条目。

- [x] **Step 5: 重置密码场景分桶修正**

`resetPasswordByWechat` 提前 `openidFromCode`，以 openid 作 identity 做 `checkOrThrow`/`onSuccess`/`onFailure`；IP 仅作为 key 的一部分。单测 `rateLimitBucketsByOpenidNotSharedIp` 验证同一 IP 不同 openid 互不影响。

- [x] **Step 6: 验证** 定向测试全绿；全量 `mvn test` 1210 tests / 0 failures / 0 errors / 30 skipped。

**dev/prod:** 局部方案不区分环境，dev 无 XFF 头时自动回退 `getRemoteAddr()`，行为不变。

---

## 批次 P1（下个迭代）：多副本与数据增长

### Task 5: 签字提醒多副本只推一次

**Files:**
- Modify: `backend/src/main/java/com/cqwlw/maintenance/service/SignReminderService.java`
- Test: `backend/src/test/java/com/cqwlw/maintenance/SignReminderServiceTest.java`

- [x] **Step 1: 写失败测试**

新增 `nearDueStampCarriesDedupPredicateInUpdateWhere` / `overdueStampCarriesDedupPredicateInUpdateWhere`：捕获 UPDATE 的 Wrapper，断言 WHERE 含 `sign_reminded_at IS NULL`（临期）/ `IS NULL OR < deadline`（超期）。旧实现 FAIL。

- [x] **Step 2: 实现（去重谓词进入 UPDATE 的 WHERE）**

```java
LambdaUpdateWrapper<MaintainRecord> w = new LambdaUpdateWrapper<MaintainRecord>()
        .eq(MaintainRecord::getId, r.id)
        .eq(MaintainRecord::getLifecycleStatus, "PENDING_CLIENT_SIGNATURE")
        .eq(MaintainRecord::getConfirmStatus, "PENDING");
if (overdue) {
    // 超期档：从未提醒，或上次提醒在截止之前
    w.and(x -> x.isNull(MaintainRecord::getSignRemindedAt)
            .or().lt(MaintainRecord::getSignRemindedAt, deadline));
} else {
    w.isNull(MaintainRecord::getSignRemindedAt);
}
w.set(MaintainRecord::getSignRemindedAt, now);
int stamped = recordMapper.update(null, w);
```

副本 B 在行锁上等副本 A 提交后重新评估 WHERE，不满足即 `stamped == 0`，不插消息。

- [x] **Step 3: 验证** Run 新测试 + `mvn test`，全量 1215 tests / 0 failures / 0 errors / 30 skipped。

- [x] **同类问题已修:** `GrantService.revokeExpired` 原用 `updateById` 全字段更新 + 无条件写审计，多副本会重复写「到期自动回收」审计行。改为 `UPDATE ... WHERE id=? AND status=ACTIVE/PENDING` 条件更新，`affected == 0` 则跳过 bumpScopeVersion 与审计。新增 `GrantServiceRevokeTest`（3 例），并更新既有 `GrantServiceTest` 的 mock（updateById → update）。

### Task 6: 幂等表定期清理

**Files:**
- Create: `backend/src/main/resources/db/migration/V74__idempotency_created_idx.sql`
- Modify: `backend/src/main/java/com/cqwlw/maintenance/mapper/IdempotencyKeyMapper.java`
- Modify: `backend/src/main/java/com/cqwlw/maintenance/service/IdempotencyService.java`
- Test: `backend/src/test/java/com/cqwlw/maintenance/IdempotencySecretMigrationIntegrationTest.java`（或新建 `IdempotencyPurgeIntegrationTest`）

- [x] **Step 1: 迁移**

新建 `V74__idempotency_created_idx.sql`：`CREATE INDEX idx_idem_created ON idempotency_key (created_at);`（仅加索引，不改数据）。

- [x] **Step 2: 清理任务**

Mapper 新增 `purgeCompletedBefore(cutoff, limit)`：`DELETE ... WHERE created_at < #{cutoff} AND response_json IS NOT NULL ORDER BY created_at LIMIT #{limit}`（**用 `ORDER BY created_at` 保证确定性批次，避免无索引排序歧义**）。
`IdempotencyService.purgeExpired()`：`@Scheduled(cron = "0 17 3 * * ?", zone = "Asia/Shanghai")`，保留 7 天、每批 5000 循环至影响行 < 5000，单批异常只 warn 并停止本轮。
**必须保留:** `response_json IS NULL` 的行（在途、停滞、需人工核对终态）由 SQL 谓词保证不删。

- [x] **Step 3: 测试**

单测 `IdempotencyPurgeTest`（3 例：7 天 cutoff + 批量循环、无过期行只查一次、单批失败不冒泡）先失败后通过。
集成测试 `IdempotencyPurgeIntegrationTest`（环境变量门槛，本地跳过）植入 8 天已完成 / 8 天需核对 / 1 天已完成三行，断言只删前者。

- [x] **Step 4: 验证** 全量 1219 tests / 0 failures / 0 errors / 31 skipped（集成测试因无 MySQL 环境变量被跳过，需在 CI/有 MySQL 环境跑 `-Dtest=IdempotencyPurgeIntegrationTest`）。

**回滚:** 注销定时任务即可；索引无害可保留。

### Task 7: 小程序写操作使用稳定幂等键

**Files:**
- Modify: `utils/request.js`
- Modify: `services/fault.js`、`services/handover.js`、`services/unit.js`（及各创建类调用页面）
- Test: `scripts/verify-fault-flow.js`、`scripts/verify-report-recovery.js`

- [x] **Step 1: 识别「创建类」接口**

确认两个高频创建页面：`pages/order/report/index.js`（员工 `POST /faults` / 客户 `POST /unit/faults`）、`pkg-handover/pages/create/index.js`（`POST /handovers`）。状态机类（checkin/checkout/checkitem）已有后端状态校验，且 checkout 已有自己的稳定键，沿用现状。

- [x] **Step 2: 页面级键**

新增 `utils/idem-key.js`（`acquire(page, field)` 生成一次并复用、`release(page, field)` 成功后清空）。两个创建页在 `data` 持有 `faultIdemKey` / `handoverIdemKey`，提交时 `acquire` 并显式传 `{ idempotencyKey }`，成功后 `release`、失败保留（重试复用）。`services/fault.js`、`services/unit.js`、`services/handover.js` 的创建函数加 `options` 透传。`request.js` 默认随机键兜底不变。

- [x] **Step 3: 验证**

新增 `scripts/verify-stable-idem.js`（6 项：生成一次/重试复用/成功后新键/字段隔离/两页透传），全绿；`verify-fault-flow` / `verify-report-recovery` / `verify-review-fixes` / `verify-miniapp-routes` / `verify-package-boundaries` 回归全绿；`npm run lint` 全绿。**真机待验证：** 报修页快速双击提交，确认后端只产生一条故障单。

---

## 批次 P2（版本升级窗口）

> **2026-11-29 执行范围：** 用户决定先做 Task 9 / Task 10，Task 8（Spring Boot 升级）等用户确认后再动。

### Task 8: Spring Boot 升级

**Files:** `backend/pom.xml`

> **2026-11-29 执行记录（CVE 修复批次已完成）：** 用户先做 P0/P1 止血，后确认升级。四步均已落地，详见 `docs/superpowers/2026-11-29-dependency-cve-audit.md` 第九节。

- [x] **Step 1: 选型** 确认 3.5.x 为最后受 OSS 支持的 3.x 线（3.5.16 于 2026-06 EOL），选定 3.5.16，不跨大版本。
- [x] **Step 2: 过渡止血** `<tomcat.version>` 覆盖到 10.1.62（清单建议的 10.1.58 未发布），全量测试通过。
- [x] **Step 3: 升级并全量验证** parent 3.3.4 → 3.5.16，`mvn test` 全绿 1194 tests / 0 failures / 31 skipped；真机走查仍待发布后人工执行。
- [x] **Step 4: CI 加门禁** workflow 新增 `dependency-check` job（OWASP 12.2.2，CVSS ≥ 7 阻断，NVD 缓存 + API key secret，报告 artifact）。

### Task 9: 文件读取流式化 + 上传入口加固

**Files（实际）:**
- Modify: `backend/src/main/java/com/cqwlw/maintenance/controller/FileController.java`
- Modify: `backend/src/main/java/com/cqwlw/maintenance/service/FileStorageService.java`
- Test: `controller/FileControllerStreamTest.java`（新）、`FileStorageStreamTest.java`（新）

- [x] **Step 1: 流式返回**

`serve` 改为 `ResponseEntity<StreamingResponseBody>`：本地缓存命中走 `Files.newInputStream`；COS 未命中边读 `getObjectContent()` 边写响应与本地缓存（唯一 `.part` 临时文件，失败即清理）。保留 `Content-Length`（取 DB `sizeBytes`）、`nosniff`、`Cache-Control`、20MB 上限，并在流内二次兜底。`readBytes()` 保留给 PDF 导出，不删除。
- [x] **Step 2: `/files/sts` 入参防御**

`maxAge` 解析包 `try/catch(NumberFormatException)`，非法值抛 `BizException(422, "maxAge 须为整数")`。
- [x] **Step 3: 单测验证** 新增 10 例：流式响应与头信息、超 20MB 拒绝、文件缺失拒绝、非白名单类型降级 octet-stream、非法/合法 maxAge；本地流、COS 回写缓存、缓存失败清理、无 COS 且无本地文件。（全量 1194 tests / 0 failures / 31 skipped）
- [ ] **Step 3b: 真机验证（待发布后）** 小程序与管理端图片、PDF 预览正常。

**后续（需迁移）:** 上传配额。`V75` 为 `file_record` 增加 `uploader_id`、`principal_type` 列并回填；`/files/upload` 与 `signature-upload` 按上传者做日配额（建议员工 500 张/日、分享 token 单记录 ≤ 10 张）。此项独立立项。

### Task 10: 健康检查分层

**Files（实际）:**
- Modify: `backend/src/main/java/com/cqwlw/maintenance/controller/HealthController.java`（注入 `JdbcTemplate`）
- Modify: `backend/src/main/java/com/cqwlw/maintenance/config/WebConfig.java`（`/health/ready` 加入 auth 排除）
- Test: `controller/HealthControllerTest.java`（新）、`auth/HealthReadyAuthExemptionTest.java`（新）

- [x] **Step 1:** `/health` 保持浅探活（不查 DB），新增 `GET /health/ready` 执行 `SELECT 1`（`PreparedStatement.setQueryTimeout(2)`），失败返回 HTTP 503 + `ApiResponse.error(503, ...)`；`/health/ready` 已加入 AuthInterceptor 排除列表，允许监控匿名访问。
- [ ] **Step 2: 控制台（人工，待用户执行）** 云托管探活保持指向 `/health`；`/health/ready` 接入告警而非探活，避免 DB 抖动触发全量缩容。
- [x] **Step 3: 单测验证** `/health` 不触发任何 JDBC 交互；`/health/ready` DB 正常返 200、DB 异常返 503 且 body.code=503；断言查询超时为 2s；`/health/ready` 在鉴权排除列表中。
- [ ] **Step 3b: 本地真实验证（待执行）** 停掉 MySQL 后 `/health` 仍 UP、`/health/ready` 返回 503（单测已覆盖 503 分支，但未做停库实测）。

---

## 批次 P3（低危卫生，可穿插进行）

### Task 11: 用户管理写操作事务化

- [x] **2026-11-29 完成：** `UserController.create`、`assignRoles`、`resign` 加 `@Transactional(rollbackFor = Exception.class)`（控制器是 Spring Bean，经 DispatcherServlet 调用走代理，注解生效）。
- [x] 测试 `UserControllerTransactionalTest`（3 例，反射断言三方法均声明 rollbackFor=Exception.class、REQUIRED 传播）；全量通过后合入。真实回滚行为需带 MySQL 的集成测试覆盖（当前环境门槛跳过）。

### Task 12: COS 默认值与仓库卫生

**前置:** 前置门禁 G0 已通过（2026-11-29，见上文）。Step 3 现可执行；发布后 Step 4 核验不可跳过。

- [x] **Step 1（2026-11-29 完成）:** `git rm --cached backend/cloudbaserc.json`（envId 已在历史中，仅停止跟踪，磁盘文件保留；`.gitignore:27` 已有 `cloudbaserc.json` 规则，停止跟踪后自动生效）。
- [x] **Step 2（2026-11-29 完成）:** 小程序 `config/index.js` 的 `API_BASE_URL.dev` 改为 `http://127.0.0.1:8080`，移除内网 IP。
- [x] **Step 3（受 G0 门禁）— 2026-11-29 已完成:** `application.yml:84` 已改为 `cos-bucket: ${COS_BUCKET:}`；`cos-region` 默认 `ap-shanghai` 保留。`mvn test` 全绿（1199 tests, 0 failures/errors, 30 skipped）。**待发布 + Step 4 核验。**
- [ ] **Step 4: 发布后立即核验（不可跳过）**
  - 看启动日志仍是 `文件存储: 腾讯云 COS（bucket=..., region=...）`，**不能出现** `文件存储: 本地磁盘`。
  - 调 `POST /files/sts` 断言 `data.mode == "COS"`，上传一张测试图片后重启容器再读取，确认文件未丢（这一步直接验证"持久化源是 COS 而非临时盘"）。
- [x] **Step 5（2026-11-29 完成）:** `mvn -f backend/pom.xml test`（1198/0/0/31）、小程序 `npm run lint`、管理端 `npm run lint && npm test && npm run build`（272 tests）全绿。

**顺序风险:** Step 3 若先于 G0 完成就发版，生产 `cosConfigured()` 会返回 false，文件落到临时盘、容器重建即丢。G0 已把这个顺序固化成门禁，实施时不得跳过。

### Task 13: 改密后吊销旧会话

- [x] **2026-11-29 完成（后端）：** `AuthController.changePassword` 加 `@Transactional`，员工分支更新口令后调用 `clearSessions(user.id)`（显式清两端 session）+ `bumpScopeVersion(user.id)`（旧 token 立即失效）。
- [x] **2026-11-29 完成（小程序）：** `pages/profile/password.js` 成功回调统一 `clearAuth()` + `reLaunch` 登录页，删除「员工改密不动会话」旧分支；新增 `scripts/verify-password-session.js`（4 checks）全绿。
- **管理端：** 全局搜索确认无本人自助改密页面（仅 `UsersView.vue` 的管理员重置他人密码），无需改动。
- 客户分支 `ClientAccountService.changePassword` 已「验原口令，新口令 ≥6 位，清会话」，无需改动。

测试：`ChangePasswordSessionTest`（员工改密触发 clearSessions + bump）+ `CustomerPrincipalEndpointsTest`（客户分支不落员工表）。

### Task 14: 其余低优先项（登记，不排期）

- [x] **2026-11-29 完成登记：** 以下五项已写入 `docs/00-项目摘要.md` §6.1，不排期。
- 口令策略：最低 8 位 + 至少两类字符（影响 `UserController.create` 初始口令、`/auth/change-password`、`ClientAccountService.changePassword` 三处与前端提示）。
- `BizException` 的 HTTP 200 口径：保持现状（小程序 `request.js` 依赖 body.code），仅建议对 `GET /files/{id}` 的签名失败改为真实 HTTP 403，便于 `<image>` 与监控识别。
- 管理端登录白名单统一走多角色（`AdminRoles.canUseAdminConsole` 接收角色集）。
- Hikari 连接池：副本扩容时核对 MySQL `max_connections`（默认池 10 × 副本数）。
- `APP_PUBLIC_BASE_URL` 未配（G0 实测确认）：生产文件 URL 由请求 Host 头拼接，存在 Host 头投毒风险。建议配成小程序 prod `apiBaseUrl`（`https://springboot-l1ws-321794-10-1498557567.sh.run.tcloudbase.com`），配后复测 `/files/sts` 的 `uploadUrl` 不再随 `X-Forwarded-Host` 变化即关闭。**勿与 `REG_API_BASE_URL`（监管上报地址，出站）混淆。**

### 独立需求（已关闭，不改）：派单时间

用户 2026-11-29 提出：希望"维保到期前一天早上 8 点自动派单"。现状核实：`DispatchService` 判定窗口已是到期前一天（`now >= dueMs - 1d`），主扫 cron `0 0 9 * * ?`（每日 09:00），另有 `0 */13 * * * ?` 每 13 分钟兜底，工单 `planTime` 为到期当天 09:00。

**决定（2026-11-29）：不改。** 用户确认：既然兜底任务每 13 分钟扫描、判定窗口已是到期前一天，实际派单会在到期前一天就触发，符合预期，无需收敛到 8:00。此项涉及「派单基线」不变量（AGENTS §3 / 00-项目摘要 §3），保持现状不动。

---

## 完成定义

| 批次 | 出口标准 |
|---|---|
| G0 | `COS_BUCKET`（唯一阻塞项）与 `COS_REGION` 已在控制台配置并留证；启动日志与 `POST /files/sts` 均确认生效模式为 COS 且 bucket 正确（2026-11-29 已通过） |
| P0 | Task 1-4 代码完成且 `mvn test` 1210 全绿（2026-11-29）；**发布后待验证**：生产 `op_log` 出现 FAILED 记录、`POST /unit/login` 返回 404、限流按真实客户端 IP 分桶（局部方案 XFF 第一段） |
| P1 | Task 5-7 全绿（2026-11-29）：后端 1219 tests / 0 failures / 31 skipped；`verify-stable-idem` 6 checks + 小程序 lint 全绿。提醒去重谓词已下推 UPDATE WHERE；幂等表保留 7 天（单测覆盖，集成测试待有 MySQL 环境补跑）；创建类页面用稳定幂等键（真机双击待验证） |
| P2 | Task 8-10 全部完成（2026-11-29，后端 1194 tests / 0 failures / 31 skipped）：文件下载走流式响应；`/health/ready` 独立就绪探针；Spring Boot 3.3.4 → 3.5.16 + CI dependency-check 门禁，OSV 复扫 96 CVE → 2（均已抑制，详见 CVE 审计文档第九节）。**待人工：** 真机图片/PDF 预览、云托管告警接线、停库实测、配 NVD_API_KEY secret |
| P3 | Task 11-14 全部完成（2026-11-29）：三个用户写操作事务化（`UserControllerTransactionalTest` 3 例）；cloudbaserc.json 停止跟踪 + dev 地址改回环；改密吊销旧会话（`ChangePasswordSessionTest` + 前端契约 4 checks）；低优先项登记到 `docs/00-项目摘要.md` §6.1。**待人工：** 发布后核验 COS 持久化、真机双击报修幂等 |

每批次完成后更新工作区记忆与 `docs/00-项目摘要.md`（若有新增的长期规则，如「代理头可信前提」「幂等表保留期」）。
