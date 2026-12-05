package com.cqwlw.maintenance.auth;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.cqwlw.maintenance.common.ApiResponse;
import com.cqwlw.maintenance.common.Ids;
import com.cqwlw.maintenance.common.BizException;
import com.cqwlw.maintenance.config.AppProperties;
import com.cqwlw.maintenance.entity.ClientAccount;
import com.cqwlw.maintenance.entity.Employee;
import com.cqwlw.maintenance.mapper.EmployeeMapper;
import com.cqwlw.maintenance.service.ClientLoginService;
import com.cqwlw.maintenance.service.WxAuthService;
import io.jsonwebtoken.Claims;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** openid 只能由后端 jscode2session 获取，禁止客户端请求头兜底。 */
@RestController
public class AuthController {

    private static final Logger log = LoggerFactory.getLogger(AuthController.class);

    private final EmployeeMapper employeeMapper;
    private final JwtService jwtService;
    private final WxAuthService wxAuthService;
    /** 统一登录的客户分支（client_account：口令/微信/多单位选择） */
    private final ClientLoginService clientLoginService;
    private final UserRoleService userRoleService;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    /** 客户账号目录（setter 注入：保持既有构造器签名，不波及已有测试） */
    private com.cqwlw.maintenance.mapper.ClientAccountMapper clientAccountMapper;
    /** 客户账号自助能力（改密/绑微信）：白名单端点接待客户主体时委托给它 */
    private com.cqwlw.maintenance.service.ClientAccountService clientAccountService;
    /** 权限判定源（setter 注入：保持既有构造器签名，不波及已有测试） */
    private PermissionService permissionService;
    /** 权限目录（管理端登录白名单读 sys_role.admin_console）；测试未注入时回退静态目录。 */
    private PermissionCatalogService permissionCatalog;
    /** 登录/重置密码限流（setter 注入，保持既有构造器签名；默认实例与 yml 默认值一致） */
    private LoginRateLimiter loginRateLimiter = new LoginRateLimiter(60, 5, 600, System::currentTimeMillis);
    /** 仅用于决定是否信任 X-Forwarded-For；缺省 false（直连公网时防止伪造绕过限流）。 */
    private AppProperties appProperties;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setAppProperties(AppProperties appProperties) {
        this.appProperties = appProperties;
    }

    private String clientIp(HttpServletRequest request) {
        return ClientIp.of(request, appProperties != null && appProperties.isTrustForwardedHeaders());
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setLoginRateLimiter(LoginRateLimiter loginRateLimiter) {
        this.loginRateLimiter = loginRateLimiter;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setClientAccountMapper(com.cqwlw.maintenance.mapper.ClientAccountMapper clientAccountMapper) {
        this.clientAccountMapper = clientAccountMapper;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setClientAccountService(com.cqwlw.maintenance.service.ClientAccountService clientAccountService) {
        this.clientAccountService = clientAccountService;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setPermissionService(PermissionService permissionService) {
        this.permissionService = permissionService;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setPermissionCatalog(PermissionCatalogService permissionCatalog) {
        this.permissionCatalog = permissionCatalog;
    }

    /** 客户令牌的 subject 是 client_account.id，不在员工目录里——这条路径不得回落到 employeeMapper，否则会返回 401 让前端清登录态（BUG-1 的成因）。 */
    private com.cqwlw.maintenance.entity.ClientAccount requireClientAccount(HttpServletRequest request) {
        Object id = request.getAttribute(AuthInterceptor.ATTR_EMP_ID);
        com.cqwlw.maintenance.entity.ClientAccount c = id == null || clientAccountMapper == null
                ? null : clientAccountMapper.selectById(String.valueOf(id));
        if (c == null) {
            throw new BizException(401, "登录已过期，请重新登录");
        }
        return c;
    }

    public AuthController(EmployeeMapper employeeMapper, JwtService jwtService, WxAuthService wxAuthService,
                          ClientLoginService clientLoginService,
                          UserRoleService userRoleService) {
        this.employeeMapper = employeeMapper;
        this.jwtService = jwtService;
        this.wxAuthService = wxAuthService;
        this.clientLoginService = clientLoginService;
        this.userRoleService = userRoleService;
    }

    @PostMapping("/auth/login")
    public ApiResponse<Map<String, Object>> login(@RequestBody Map<String, Object> body,
                                                  HttpServletRequest request) {
        String account = body.get("phone") == null ? "" : String.valueOf(body.get("phone")).trim();
        String password = body.get("password") == null ? "" : String.valueOf(body.get("password"));
        if (account.isEmpty() || password.isEmpty()) {
            throw new BizException(422, "请输入账号和密码");
        }
        boolean adminConsole = "admin".equals(String.valueOf(body.get("client")));

        String ip = clientIp(request);
        loginRateLimiter.checkOrThrow("login", ip, account);
        try {
            Map<String, Object> result = doLogin(account, password, adminConsole);
            loginRateLimiter.onSuccess("login", ip, account);
            return ApiResponse.ok(result);
        } catch (BizException e) {
            if (e.getCode() == 401) {
                loginRateLimiter.onFailure("login", ip, account);
            }
            throw e;
        }
    }

    private Map<String, Object> doLogin(String account, String password, boolean adminConsole) {
        Employee user = employeeMapper.selectOne(new LambdaQueryWrapper<Employee>()
                .eq(Employee::getAccount, account).last("LIMIT 1"));
        // 历史残留的客户角色员工行不算内部人员：统一走客户账号校验（旧口令不再有效）
        if (user != null && !isCustomerPrincipal(user)) {
            if (!encoder.matches(password, user.passwordHash)) {
                throw new BizException(401, "账号或密码错误");
            }
            if (Boolean.FALSE.equals(user.enabled)) {
                throw new BizException(403, "账号已停用，请联系系统管理员");
            }
            // 管理端会话白名单：以 sys_role.admin_console 为准（多角色任一允许即可）
            if (adminConsole && !adminConsoleAllowed(user)) {
                throw new BizException(403, "该账号无管理端权限，请使用小程序登录");
            }
            return loginResult(user, null, adminConsole ? "admin" : "mp");
        }

        if (clientLoginService.hasAnyAccount(account)) {
            if (adminConsole) {
                throw new BizException(403, "使用单位客户账号请使用小程序登录");
            }
            return clientLoginService.loginByPassword(account, password);
        }

        if (user != null) {
            // 全客户角色但 client_account 无号：旧门户链已停用，提示去开通，不再签发员工令牌
            throw new BizException(403, "该客户账号未开通，请联系维保单位在使用单位档案中开通客户账号");
        }
        throw new BizException(401, "账号或密码错误");
    }

    /** 事务：先解绑同一 openid 的其他账号、再写当前账号，两写必须同成同败（否则解绑成功、绑定失败会让原账号丢掉微信登录）。 */
    @PostMapping("/auth/bind-wechat")
    @Transactional
    public ApiResponse<Map<String, Object>> bindWeChat(@RequestBody Map<String, Object> body,
                                                       HttpServletRequest request) {
        // 客户主体（白名单放行 /auth/bind-wechat）：委托 client_account 口径，不得查员工表回 401
        if (AuthInterceptor.isCustomerRequest(request)) {
            com.cqwlw.maintenance.entity.ClientAccount account = requireClientAccount(request);
            if (clientAccountService == null) {
                throw new BizException(500, "客户账号服务未就绪");
            }
            String customerOpenid = wxAuthService.openidFromCode(text(body.get("code")));
            clientAccountService.bindWechat(account.id, customerOpenid, account.id);
            return ApiResponse.ok(Map.of("ok", true));
        }
        Employee current = currentUser(request);
        if (current == null) {
            throw new BizException(401, "登录已过期，请重新登录后再绑定微信");
        }
        String openid = wxAuthService.openidFromCode(text(body.get("code")));
        // 一个微信只对应一个账号：显式 SQL 清掉其他持有者（含历史重复行），再由唯一键兜底
        int released = employeeMapper.unbindOpenidExcept(openid, current.id);
        if (released > 0) {
            log.info("openid 已从 {} 个其他账号解绑", released);
        }
        current.openid = openid;
        employeeMapper.updateById(current);
        log.info("微信绑定成功: empId={}", current.id); // 不打印 openid（脱敏，AGENTS §2.4）
        return ApiResponse.ok(Map.of("ok", true));
    }

    /** 微信一键登录（唯一入口）：员工 openid 命中即员工；否则按客户账号 openid 校验。 */
    @PostMapping("/auth/wx-login")
    public ApiResponse<Map<String, Object>> wxLogin(@RequestBody Map<String, Object> body,
                                                    HttpServletRequest request) {
        // 公开端点：先限流再消耗 WX_APPSECRET 的 jscode2session 配额
        String ip = clientIp(request);
        loginRateLimiter.checkOrThrow("wx-login", ip, "");
        try {
            Map<String, Object> result = doWxLogin(body);
            loginRateLimiter.onSuccess("wx-login", ip, "");
            return ApiResponse.ok(result);
        } catch (BizException e) {
            loginRateLimiter.onFailure("wx-login", ip, "");
            throw e;
        }
    }

    /** 兼容既有单测/内部调用的无请求重载（限流仅在有真实请求时启用）。 */
    public ApiResponse<Map<String, Object>> wxLogin(Map<String, Object> body) {
        return ApiResponse.ok(doWxLogin(body));
    }

    private Map<String, Object> doWxLogin(Map<String, Object> body) {
        String openid = wxAuthService.openidFromCode(text(body.get("code")));
        Employee user = employeeMapper.selectOne(new LambdaQueryWrapper<Employee>()
                .eq(Employee::getOpenid, openid).last("LIMIT 1"));
        if (user != null && !isCustomerPrincipal(user)) {
            if (Boolean.FALSE.equals(user.enabled)) {
                throw new BizException(403, "账号已停用，请联系系统管理员");
            }
            return loginResult(user, null, "mp");
        }
        if (clientLoginService.hasAnyAccountByOpenid(openid)) {
            return clientLoginService.loginByOpenid(openid);
        }
        // 422 而非 401：前端 request.js 对 401 会清登录态，一键登录入口若在已登录页面调用会误登出
        throw new BizException(422, "该微信尚未绑定账号，请先用账号密码登录并绑定微信");
    }

    /** 管理端白名单：读 sys_role.admin_console；目录未加载时回退静态目录。 */
    private boolean adminConsoleAllowed(Employee user) {
        java.util.Set<String> roles = userRoleService.canonicalRolesOf(user.id, user.role);
        if (roles.isEmpty()) {
            roles = java.util.Set.of(user.role == null ? "" : user.role);
        }
        for (String role : roles) {
            boolean allowed = permissionCatalog == null
                    ? AdminRoles.canUseAdminConsole(role)
                    : permissionCatalog.canUseAdminConsole(role);
            if (allowed) {
                return true;
            }
        }
        return false;
    }

    /** 生效角色集全为客户角色 → 客户主体（RoleCatalog 口径，与登录响应 principalType 同源） */
    private boolean isCustomerPrincipal(Employee user) {
        return RoleCatalog.isCustomerPrincipal(userRoleService.canonicalRolesOf(user.id, user.role));
    }

    /** 登录用户自助改密（新密码 ≥6 位）。员工分支改密即吊销全部会话并递增 scopeVersion，
     *  旧 token 立即失效；客户分支委托 ClientAccountService（本身已清会话）。 */
    @PostMapping("/auth/change-password")
    @Transactional(rollbackFor = Exception.class)
    public ApiResponse<Map<String, Object>> changePassword(HttpServletRequest request, @RequestBody Map<String, Object> body) {
        String oldPassword = body.get("oldPassword") == null ? "" : String.valueOf(body.get("oldPassword"));
        String newPassword = body.get("newPassword") == null ? "" : String.valueOf(body.get("newPassword"));
        if (AuthInterceptor.isCustomerRequest(request)) {
            com.cqwlw.maintenance.entity.ClientAccount account = requireClientAccount(request);
            if (clientAccountService == null) {
                throw new BizException(500, "客户账号服务未就绪");
            }
            clientAccountService.changePassword(account.id, oldPassword, newPassword);
            return ApiResponse.ok(Map.of("ok", true));
        }
        Employee user = currentUser(request);
        if (user == null) {
            throw new BizException(401, "登录已过期，请重新登录");
        }
        if (!encoder.matches(oldPassword, user.passwordHash)) {
            throw new BizException(422, "原密码不正确");
        }
        if (newPassword.length() < 6) {
            throw new BizException(422, "新密码至少 6 位");
        }
        if (newPassword.equals(oldPassword)) {
            throw new BizException(422, "新密码不能与原密码相同");
        }
        user.passwordHash = encoder.encode(newPassword);
        employeeMapper.updateById(user);
        // 改密即吊销：显式清空两端 session（updateById 会跳过 null），并递增 scopeVersion 让旧 token 立即失效。
        employeeMapper.clearSessions(user.id);
        employeeMapper.bumpScopeVersion(user.id);
        log.info("员工自助改密成功，已吊销旧会话: empId={}", user.id);
        return ApiResponse.ok(Map.of("ok", true));
    }

    /** 忘记密码（登录页入口，免登录）：code 换 openid 匹配账号后重置。
     *  限流按 openid 分桶（云托管网关后所有请求 remoteAddr 相同，按 IP 会全局锁死）。 */
    @PostMapping("/auth/reset-password-by-wechat")
    @Transactional
    public ApiResponse<Map<String, Object>> resetPasswordByWechat(@RequestBody Map<String, Object> body,
                                                                  HttpServletRequest request) {
        String ip = clientIp(request);
        String openid = wxAuthService.openidFromCode(text(body.get("code")));
        loginRateLimiter.checkOrThrow("reset-password", ip, openid == null ? "" : openid);
        try {
            Map<String, Object> result = doResetPasswordByWechat(openid, body);
            loginRateLimiter.onSuccess("reset-password", ip, openid == null ? "" : openid);
            return ApiResponse.ok(result);
        } catch (BizException e) {
            loginRateLimiter.onFailure("reset-password", ip, openid == null ? "" : openid);
            throw e;
        }
    }

    private Map<String, Object> doResetPasswordByWechat(String openid, Map<String, Object> body) {
        String newPassword = text(body.get("newPassword"));
        if (newPassword.length() < 6) {
            throw new BizException(422, "新密码至少 6 位");
        }
        Employee user = employeeMapper.selectOne(new LambdaQueryWrapper<Employee>()
                .eq(Employee::getOpenid, openid).last("LIMIT 1"));
        if (user != null && !isCustomerPrincipal(user)) {
            if (Boolean.FALSE.equals(user.enabled)) {
                throw new BizException(403, "账号已停用，请联系系统管理员");
            }
            user.passwordHash = encoder.encode(newPassword);
            employeeMapper.updateById(user);
            employeeMapper.clearSessions(user.id);
            log.info("微信验证重置密码成功: empId={}", user.id); // 不打印 openid/新密码（脱敏）
            return Map.of("ok", true, "account", user.account == null ? "" : user.account,
                    "principalType", RoleCatalog.PrincipalType.EMPLOYEE.name());
        }
        List<ClientAccount> clients = clientLoginService.activeAccountsByOpenid(openid);
        if (clients.size() > 1) {
            // 多单位活跃账号无法确定重置对象，不得任选其一：引导走「账号密码登录 → 选单位 → 自助改密」既有链路
            throw new BizException(422, "该微信绑定了多个单位的账号，请先用账号密码登录并选择单位后，在「我的」中修改密码");
        }
        if (!clients.isEmpty()) {
            ClientAccount c = clients.get(0);
            clientLoginService.resetPasswordByWechat(c.id, newPassword);
            log.info("微信验证重置客户密码成功: accountId={}", c.id);
            return Map.of("ok", true, "account", c.phone,
                    "principalType", RoleCatalog.PrincipalType.CUSTOMER.name());
        }
        throw new BizException(422, "该微信尚未绑定账号，请联系单位管理员重置密码");
    }

    /** 幂等，不因令牌主体已被删除而失败。 */
    @PostMapping("/auth/logout")
    public ApiResponse<Map<String, Object>> logout(HttpServletRequest request) {
        // 令牌无效/已过期视为无需吊销，仍返回 ok（幂等，前端不必区分）。
        String auth = request.getHeader("Authorization");
        if (auth != null && auth.startsWith("Bearer ")) {
            Claims claims;
            try {
                claims = jwtService.verify(auth.substring(7));
            } catch (RuntimeException invalidToken) {
                // 令牌损坏或已过期：无会话可吊销，仍返回 ok（幂等）
                return ApiResponse.ok(Map.of("ok", true));
            }
            // 吊销动作放在 try 之外：令牌有效但吊销失败必须暴露为错误，否则接口谎报登出成功、旧令牌继续可用——正是本端点修复前的缺陷形态。
            String subject = claims.getSubject();
            if (subject != null && !subject.isBlank()) {
                if ("2".equals(claims.get("ut", String.class))) {
                    clientLoginService.revokeSession(subject);
                } else {
                    Employee e = employeeMapper.selectById(subject);
                    if (e != null) {
                        int nextSv = (e.scopeVersion == null ? 0 : e.scopeVersion) + 1;
                        // updateById 会跳过 null 字段，sid 必须用 UpdateWrapper 显式置空
                        employeeMapper.update(null, new LambdaUpdateWrapper<Employee>()
                                .eq(Employee::getId, subject)
                                .set(Employee::getSessionId, null)
                                .set(Employee::getSessionAdmin, null)
                                .set(Employee::getScopeVersion, nextSv));
                    }
                }
            }
        }
        return ApiResponse.ok(Map.of("ok", true));
    }

    @GetMapping("/auth/me")
    public ApiResponse<Map<String, Object>> me(HttpServletRequest request) {
        if (AuthInterceptor.isCustomerRequest(request)) {
            return ApiResponse.ok(customerInfo(request));
        }
        Employee user = currentUser(request);
        if (user == null) {
            throw new BizException(401, "登录已过期，请重新登录");
        }
        String role = String.valueOf(request.getAttribute(AuthInterceptor.ATTR_ROLE));
        java.util.Set<String> roles = userRoleService.canonicalRolesOf(user.id, role);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("userInfo", userInfo(user));
        out.put("role", role);
        out.put("roles", new java.util.ArrayList<>(roles));
        out.put("permissions", permissionStates(roles));
        out.put("principalType", (RoleCatalog.isCustomerPrincipal(roles)
                ? RoleCatalog.PrincipalType.CUSTOMER
                : RoleCatalog.PrincipalType.EMPLOYEE).name());
        out.put("scope", scopeText(user));
        return ApiResponse.ok(out);
    }

    /** 客户主体本人信息（与 /auth/client/me 同口径，供共用调用方使用） */
    private Map<String, Object> customerInfo(HttpServletRequest request) {
        Map<String, Object> out = new LinkedHashMap<>();
        Map<String, Object> info = new LinkedHashMap<>();
        Object accountId = request.getAttribute(AuthInterceptor.ATTR_EMP_ID);
        String id = accountId == null ? "" : String.valueOf(accountId);
        info.put("id", id);
        if (clientAccountMapper != null && !id.isEmpty()) {
            com.cqwlw.maintenance.entity.ClientAccount account = clientAccountMapper.selectById(id);
            if (account != null) {
                info.put("name", account.name);
                info.put("phone", account.phone);
                info.put("useUnitId", account.useUnitId);
                info.put("status", account.status);
            }
        }
        out.put("userInfo", info);
        String role = request.getAttribute(AuthInterceptor.ATTR_ROLE) == null
                ? "" : String.valueOf(request.getAttribute(AuthInterceptor.ATTR_ROLE));
        java.util.Set<String> roles = RoleCatalog.known(role) ? java.util.Set.of(role) : java.util.Set.of();
        out.put("role", role);
        out.put("roles", new java.util.ArrayList<>(roles));
        out.put("permissions", permissionStates(roles));
        out.put("principalType", RoleCatalog.PrincipalType.CUSTOMER.name());
        return out;
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    /** 多角色并集：任一 Y 即 Y，否则任一 C 即 C，DENY 不输出。 */
    private Map<String, String> permissionStates(java.util.Collection<String> roles) {
        Map<String, String> out = new LinkedHashMap<>();
        PermissionService service = permissionService;
        if (service == null || roles == null || roles.isEmpty()) {
            return out;
        }
        for (String code : service.capabilities()) {
            PermissionMatrix.TriState state = PermissionMatrix.TriState.DENY;
            for (String role : roles) {
                PermissionMatrix.TriState current = service.state(role, code);
                if (current == PermissionMatrix.TriState.Y) {
                    state = current;
                    break;
                }
                if (current == PermissionMatrix.TriState.C) {
                    state = current;
                }
            }
            if (state != PermissionMatrix.TriState.DENY) {
                out.put(code, state.name());
            }
        }
        return out;
    }

    private Map<String, Object> loginResult(Employee user, String openid, String client) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("token", issueSessionToken(user, user.role, openid, client));
        out.put("userInfo", userInfo(user));
        out.put("role", user.role);
        // 旧字段保留兼容
        java.util.Set<String> roles = userRoleService.canonicalRolesOf(user.id, user.role);
        Map<String, String> permissions = permissionStates(roles);
        out.put("roles", new java.util.ArrayList<>(roles));
        out.put("permissions", permissions);
        out.put("principalType", (RoleCatalog.isCustomerPrincipal(roles)
                ? RoleCatalog.PrincipalType.CUSTOMER
                : RoleCatalog.PrincipalType.EMPLOYEE).name());
        // 渲染面 perms=Y∪C（C 级读页可渲染可达，数据范围由 ScopeResolver 谓词强制）；按钮 actions 仍 Y-only
        out.put("perms", new java.util.ArrayList<>(permissions.keySet()));
        out.put("scope", scopeText(user));
        out.put("activeWorkspace", MiniappMenuService.activeWorkspace(roles));
        out.put("home", MiniappMenuService.resolveHome(roles));
        return out;
    }

    /** 部门码：空时按角色回退推导（与 scopeText 同口径，人员档案/范围投影共用） */
    private static String departmentOf(Employee user) {
        String dept = user.department;
        if (dept == null || dept.isEmpty()) {
            String r = user.role == null ? "" : user.role;
            dept = r.startsWith("MAINT") || r.equals("LEADER")
                    ? "MAINT" : r.startsWith("INST") || r.startsWith("INSTALL") ? "INSTALL"
                    : r.startsWith("CLIENT") ? "UNIT" : "PLATFORM";
        }
        return dept;
    }

    /** 范围一句话投影（部门 + 岗位）；数据范围权威仍是 ScopeResolver 读写谓词 */
    private static String scopeText(Employee user) {
        String deptName = switch (departmentOf(user)) {
            case "INSTALL" -> "安装部";
            case "MAINT" -> "维保部";
            case "UNIT" -> "使用单位";
            default -> "平台";
        };
        String job = user.roleText == null || user.roleText.isEmpty() ? user.role : user.roleText;
        return deptName + "·" + job;
    }

    /** 单端登录（按端隔离）：签发覆盖对应端会话，同端互踢、跨端互不干扰 */
    private String issueSessionToken(Employee user, String role, String openid, String client) {
        String sid = Ids.next("sess");
        if ("admin".equals(client)) {
            user.sessionAdmin = sid;
        } else {
            user.sessionId = sid;
        }
        employeeMapper.updateById(user);
        int sv = user.scopeVersion == null ? 0 : user.scopeVersion;
        return jwtService.issue(user.id, role, openid, client, sid, sv);
    }

    private Map<String, Object> userInfo(Employee user) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", user.id);
        m.put("name", user.name);
        m.put("phone", user.phone);
        m.put("account", user.account);
        m.put("role", user.role);
        m.put("roleText", user.roleText);
        m.put("groupName", user.groupName);
        m.put("department", departmentOf(user));
        m.put("jobTitle", user.jobTitle);
        m.put("platformId", user.platformId);
        m.put("certificate", user.certificate);
        m.put("workStartDate", user.workStartDate);
        m.put("workEndDate", user.workEndDate);
        m.put("workStat", user.workStat);
        m.put("syncStatus", user.syncStatus);
        return m;
    }

    private Employee currentUser(HttpServletRequest request) {
        String auth = request.getHeader("Authorization");
        if (auth == null || !auth.startsWith("Bearer ")) {
            return null;
        }
        try {
            Claims claims = jwtService.verify(auth.substring(7).trim());
            return employeeMapper.selectById(claims.getSubject());
        } catch (BizException e) {
            return null;
        }
    }
}
