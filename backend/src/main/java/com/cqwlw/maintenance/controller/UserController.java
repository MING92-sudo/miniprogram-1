package com.cqwlw.maintenance.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.cqwlw.maintenance.auth.AuthInterceptor;
import com.cqwlw.maintenance.auth.MultiRoleGate;
import com.cqwlw.maintenance.auth.PermissionMatrix;
import com.cqwlw.maintenance.auth.RequirePerm;
import com.cqwlw.maintenance.auth.RoleCatalog;
import com.cqwlw.maintenance.common.ApiResponse;
import com.cqwlw.maintenance.common.BizException;
import com.cqwlw.maintenance.common.Ids;
import com.cqwlw.maintenance.entity.AppFile;
import com.cqwlw.maintenance.entity.Employee;
import com.cqwlw.maintenance.entity.Region;
import com.cqwlw.maintenance.entity.SysAuditLog;
import com.cqwlw.maintenance.entity.SysUserRole;
import com.cqwlw.maintenance.entity.WorkOrder;
import com.cqwlw.maintenance.mapper.AppFileMapper;
import com.cqwlw.maintenance.mapper.EmployeeMapper;
import com.cqwlw.maintenance.mapper.RegionMapper;
import com.cqwlw.maintenance.mapper.SysUserRoleMapper;
import com.cqwlw.maintenance.mapper.WorkOrderMapper;
import com.cqwlw.maintenance.service.AuditLogService;
import com.cqwlw.maintenance.service.FileStorageService;
import com.cqwlw.maintenance.service.UserLifecycleService;
import com.cqwlw.maintenance.util.TimeUtil;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 停用吊销 token（bumpScopeVersion）。 */
@RestController
public class UserController {

    private final EmployeeMapper employeeMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final BCryptPasswordEncoder enc = new BCryptPasswordEncoder();
    private UserLifecycleService userLifecycleService;
    private RegionMapper regionMapper;
    private WorkOrderMapper workOrderMapper;
    private AuditLogService auditLogService;
    private FileStorageService fileStorageService;
    private AppFileMapper appFileMapper;

    public UserController(EmployeeMapper employeeMapper, SysUserRoleMapper userRoleMapper) {
        this.employeeMapper = employeeMapper;
        this.userRoleMapper = userRoleMapper;
    }

    @Autowired
    public void setUserLifecycleService(UserLifecycleService userLifecycleService) {
        this.userLifecycleService = userLifecycleService;
    }

    /** setter 注入保持既有构造器签名（单测不传时为 null，对应字段留空/0） */
    @Autowired(required = false)
    public void setRegionMapper(RegionMapper regionMapper) {
        this.regionMapper = regionMapper;
    }

    private com.cqwlw.maintenance.service.EmployeeRegionService employeeRegionService;

    @Autowired(required = false)
    public void setEmployeeRegionService(
            com.cqwlw.maintenance.service.EmployeeRegionService employeeRegionService) {
        this.employeeRegionService = employeeRegionService;
    }

    @Autowired(required = false)
    public void setWorkOrderMapper(WorkOrderMapper workOrderMapper) {
        this.workOrderMapper = workOrderMapper;
    }

    /** setter 注入保持既有构造器签名（单测不传时审计为 null，跳过写入不影响主流程）。 */
    @Autowired(required = false)
    public void setAuditLogService(AuditLogService auditLogService) {
        this.auditLogService = auditLogService;
    }

    @Autowired(required = false)
    public void setFileStorageService(FileStorageService fileStorageService) {
        this.fileStorageService = fileStorageService;
    }

    @Autowired(required = false)
    public void setAppFileMapper(AppFileMapper appFileMapper) {
        this.appFileMapper = appFileMapper;
    }

    private static String actor(HttpServletRequest req) {
        return String.valueOf(req.getAttribute(AuthInterceptor.ATTR_EMP_ID));
    }

    /** 高敏感账号操作写业务审计；落库失败只告警不影响主流程（沿用 AuditLogService 契约）。不记录任何口令。 */
    private void audit(String action, HttpServletRequest req, String targetId, String before, String after) {
        if (auditLogService == null) {
            return;
        }
        try {
            SysAuditLog entry = new SysAuditLog();
            entry.actorId = actor(req);
            entry.actorRole = String.valueOf(req.getAttribute(AuthInterceptor.ATTR_ROLE));
            entry.action = action;
            entry.target = targetId;
            entry.beforeSnap = before;
            entry.afterSnap = after;
            entry.result = "SUCCESS";
            entry.ip = req.getRemoteAddr();
            auditLogService.append(entry);
        } catch (RuntimeException ex) {
            org.slf4j.LoggerFactory.getLogger(UserController.class)
                    .warn("账号操作审计落库失败（不影响主流程）: action={}, target={}, err={}",
                            action, targetId, ex.getMessage());
        }
    }

    @RequirePerm(value = PermissionMatrix.USER_VIEW, access = RequirePerm.Access.READ)
    @GetMapping("/users")
    public ApiResponse<List<Map<String, Object>>> list(HttpServletRequest req) {
        List<Employee> employees = employeeMapper.selectList(new LambdaQueryWrapper<Employee>().orderByAsc(Employee::getId));
        if (employeeRegionService != null) {
            employeeRegionService.hydrateAll(employees);
        }
        // 所属区域名与未闭环工单数（在途工单按主/配合人 platformId 归集）一次性批量取，避免逐行查询
        Map<String, String> regionNames = new java.util.HashMap<>();
        if (regionMapper != null) {
            for (Region r : regionMapper.selectList(new LambdaQueryWrapper<>())) {
                regionNames.put(r.id, r.name == null ? "" : r.name);
            }
        }
        Map<String, Integer> openOrdersByPlatformId = new java.util.HashMap<>();
        if (workOrderMapper != null) {
            for (WorkOrder o : workOrderMapper.selectList(new LambdaQueryWrapper<WorkOrder>()
                    .ne(WorkOrder::getStatus, "DONE"))) {
                if (o.workerPlatformId != null && !o.workerPlatformId.isBlank()) {
                    openOrdersByPlatformId.merge(o.workerPlatformId, 1, Integer::sum);
                }
                if (o.assistantPlatformId != null && !o.assistantPlatformId.isBlank()) {
                    openOrdersByPlatformId.merge(o.assistantPlatformId, 1, Integer::sum);
                }
            }
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (Employee e : employees) {
            List<String> roles = rolesOf(e.id);
            Set<String> effective = new LinkedHashSet<>(roles);
            if (e.role != null && !e.role.isBlank()) {
                effective.add(e.role);
            }
            if (RoleCatalog.isCustomerPrincipal(effective)) {
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", e.id);
            row.put("name", e.name);
            row.put("phone", e.phone);
            row.put("account", e.account);
            row.put("roleText", e.roleText);
            row.put("department", e.department);
            row.put("groupName", e.groupName);
            List<String> regionIds = com.cqwlw.maintenance.service.EmployeeRegions.of(e);
            List<String> regionNameList = new ArrayList<>();
            for (String regionId : regionIds) {
                regionNameList.add(regionNames.getOrDefault(regionId, ""));
            }
            row.put("regionIds", regionIds);
            row.put("regionNames", regionNameList);
            row.put("regionText", String.join("、", regionNameList));
            row.put("regionName", String.join("、", regionNameList));
            row.put("openOrders", e.platformId == null ? 0
                    : openOrdersByPlatformId.getOrDefault(e.platformId, 0));
            row.put("status", Boolean.FALSE.equals(e.enabled) ? "DISABLED" : "NORMAL");
            row.put("roles", roles);
            row.put("signatureFileId", e.signatureFileId == null ? "" : e.signatureFileId);
            row.put("signatureUrl", signatureUrl(e.signatureFileId));
            row.put("signatureUploadedAt", e.signatureUploadedAt == null ? "" : TimeUtil.format(e.signatureUploadedAt));
            out.add(row);
        }
        return ApiResponse.ok(out);
    }

    @RequirePerm(value = PermissionMatrix.USER_CREATE, access = RequirePerm.Access.WRITE)
    @PostMapping("/users")
    @Transactional(rollbackFor = Exception.class)
    public ApiResponse<Map<String, Object>> create(@RequestBody Map<String, Object> body, HttpServletRequest req) {
        String name = str(body, "name");
        String phone = str(body, "phone");
        List<String> roles = strList(body, "roles");
        if (name == null || name.isBlank() || phone == null || !phone.matches("^1[3-9]\\d{9}$") || roles.isEmpty()) {
            throw new BizException(422, "姓名/手机号/角色必填且格式正确");
        }
        validateSameDepartment(roles);
        requireInternalRoles(roles);
        requireAssignableRoles(req, roles);
        Employee e = new Employee();
        e.id = Ids.next("emp");
        e.name = name;
        e.phone = phone;
        e.account = phone;
        String rawPwd = Ids.next("pwd");
        e.passwordHash = enc.encode(rawPwd);
        e.role = roles.get(0);
        e.roleText = RoleCatalog.nameOf(roles.get(0));
        e.department = RoleCatalog.canonicalRole(roles.get(0)).department();
        e.enabled = true;
        e.workStat = "normal";
        e.syncStatus = "NOT_SYNCED";
        employeeMapper.insert(e);
        for (String r : roles) {
            insertRole(e.id, r);
        }
        audit("USER_CREATE", req, e.id, "", String.join(",", roles));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", e.id);
        out.put("initialPassword", rawPwd);
        return ApiResponse.ok(out);
    }

    @RequirePerm(value = PermissionMatrix.USER_SIGNATURE, access = RequirePerm.Access.WRITE)
    @PostMapping("/users/{id}/signature")
    public ApiResponse<Map<String, Object>> uploadSignature(@PathVariable String id,
                                                            @RequestBody Map<String, Object> body,
                                                            HttpServletRequest req) {
        Employee e = employeeMapper.selectById(id);
        if (e == null) {
            throw new BizException(404, "账号不存在");
        }
        String fileId = str(body, "fileId");
        if (fileId == null || fileId.isBlank()) {
            throw new BizException(422, "请先上传签名图片并携带 fileId");
        }
        if (fileId.startsWith("http://") || fileId.startsWith("https://")) {
            throw new BizException(422, "签名请先经 /files/upload 上传，仅接受 fileId");
        }
        requireSignatureFile(fileId);
        String url = signatureUrl(fileId);
        if (url.isEmpty()) {
            throw new BizException(422, "签名文件不存在或不可访问，请重新上传");
        }
        String before = nzOrNull(e.signatureFileId);
        e.signatureFileId = fileId;
        e.signatureUploadedAt = TimeUtil.now();
        employeeMapper.updateById(e);
        audit("USER_SIGNATURE_UPLOAD", req, id, before, fileId);
        return ApiResponse.ok(Map.of("ok", true, "signatureFileId", fileId, "signatureUrl", url));
    }

    /** 签名档案仅接受图片且 ≤5MB（/files/upload 白名单另含 PDF，需在此收窄）。 */
    private void requireSignatureFile(String fileId) {
        if (appFileMapper == null) {
            return;
        }
        AppFile f = appFileMapper.selectById(fileId);
        if (f == null) {
            throw new BizException(422, "签名文件不存在，请重新上传");
        }
        String ct = f.contentType == null ? "" : f.contentType;
        if (!ct.startsWith("image/")) {
            throw new BizException(422, "签名文件须为图片（PNG/JPG/WebP）");
        }
        if (f.sizeBytes != null && f.sizeBytes > 5L * 1024 * 1024) {
            throw new BizException(422, "签名图片不得超过 5MB");
        }
    }

    /** fileId → 带时效签名的访问 URL（文件缺失/未配置文件服务返回空串） */
    private String signatureUrl(String fileId) {
        return fileStorageService == null || fileId == null || fileId.isBlank() ? "" : fileStorageService.urlOf(fileId);
    }

    private static String nzOrNull(String v) {
        return v == null ? "" : v;
    }

    @RequirePerm(value = PermissionMatrix.USER_DISABLE, access = RequirePerm.Access.WRITE)
    @PostMapping("/users/{id}/disable")
    public ApiResponse<Map<String, Object>> disable(@PathVariable String id, HttpServletRequest req) {
        Employee e = employeeMapper.selectById(id);
        if (e == null) {
            throw new BizException(404, "账号不存在");
        }
        requireManageableTarget(req, e);
        e.enabled = false;
        employeeMapper.updateById(e);
        employeeMapper.bumpScopeVersion(id);
        audit("USER_DISABLE", req, id, "ENABLED", "DISABLED");
        return ApiResponse.ok(Map.of("ok", true));
    }

    @RequirePerm(value = PermissionMatrix.USER_DISABLE, access = RequirePerm.Access.WRITE)
    @PostMapping("/users/{id}/resign")
    @Transactional(rollbackFor = Exception.class)
    public ApiResponse<Map<String, Object>> resign(@PathVariable String id, @RequestBody Map<String, Object> body,
                                                   HttpServletRequest req) {
        Employee e = employeeMapper.selectById(id);
        if (e == null) {
            throw new BizException(404, "账号不存在");
        }
        requireManageableTarget(req, e);
        Map<String, Object> result = userLifecycleService.resign(actor(req), id, str(body, "heirId"));
        audit("USER_RESIGN", req, id, "ACTIVE", "RESIGNED");
        return ApiResponse.ok(result);
    }

    @RequirePerm(value = PermissionMatrix.ROLE_ASSIGN, access = RequirePerm.Access.WRITE)
    @PostMapping("/users/{id}/roles")
    @Transactional(rollbackFor = Exception.class)
    public ApiResponse<Map<String, Object>> assignRoles(@PathVariable String id, @RequestBody Map<String, Object> body, HttpServletRequest req) {
        List<String> roles = strList(body, "roles");
        if (roles.isEmpty()) {
            throw new BizException(422, "至少一个角色");
        }
        validateSameDepartment(roles);
        requireInternalRoles(roles);
        requireAssignableRoles(req, roles);
        Employee e = employeeMapper.selectById(id);
        if (e == null) {
            throw new BizException(404, "账号不存在");
        }
        userRoleMapper.delete(new LambdaQueryWrapper<SysUserRole>().eq(SysUserRole::getUserId, id));
        for (String r : roles) {
            insertRole(id, r);
        }
        String beforeRoles = String.valueOf(e.role);
        e.role = roles.get(0);
        e.roleText = RoleCatalog.nameOf(roles.get(0));
        e.department = RoleCatalog.canonicalRole(roles.get(0)).department();
        employeeMapper.updateById(e);
        employeeMapper.bumpScopeVersion(id);
        audit("USER_ASSIGN_ROLES", req, id, beforeRoles, String.join(",", roles));
        return ApiResponse.ok(Map.of("ok", true));
    }

    private void requireAssignableRoles(HttpServletRequest req, List<String> roles) {
        Set<String> actorRoles = new LinkedHashSet<>();
        for (String role : MultiRoleGate.roles(req)) {
            String canonical = RoleCatalog.canonical(role);
            if (canonical != null) {
                actorRoles.add(canonical);
            }
        }
        if (actorRoles.contains("PLATFORM_ADMIN")) {
            return;
        }
        for (String code : roles) {
            RoleCatalog.Role target = RoleCatalog.canonicalRole(code);
            boolean allowed = target != null && !"PLATFORM_ADMIN".equals(target.code())
                    && actorRoles.stream().anyMatch(actor -> canAssign(actor, target));
            if (!allowed) {
                throw new BizException(1403, "只能授予本部门且不超出既有授权层级的角色");
            }
        }
    }

    private static boolean canAssign(String actorCode, RoleCatalog.Role target) {
        RoleCatalog.Role actor = RoleCatalog.canonicalRole(actorCode);
        if (actor == null || !java.util.Objects.equals(actor.department(), target.department())) {
            return false;
        }
        if (actor.code().equals(target.code())) {
            return true;
        }
        Set<String> visited = new LinkedHashSet<>();
        String parent = target.parentRole();
        while (parent != null && visited.add(parent)) {
            if (actor.code().equals(parent)) {
                return true;
            }
            RoleCatalog.Role parentRole = RoleCatalog.canonicalRole(parent);
            parent = parentRole == null ? null : parentRole.parentRole();
        }
        return false;
    }

    private void requireManageableTarget(HttpServletRequest req, Employee target) {
        if (target.id.equals(actor(req))) {
            throw new BizException(422, "不能停用本人账号");
        }
        Set<String> actorRoles = new LinkedHashSet<>();
        for (String role : MultiRoleGate.roles(req)) {
            String canonical = RoleCatalog.canonical(role);
            if (canonical != null) {
                actorRoles.add(canonical);
            }
        }
        if (actorRoles.contains("PLATFORM_ADMIN")) {
            return;
        }
        Set<String> targetRoles = new LinkedHashSet<>(rolesOf(target.id));
        targetRoles.add(target.role);
        boolean platformTarget = targetRoles.stream().anyMatch(RoleCatalog::isPlatformRole);
        String targetDepartment = target.department == null || target.department.isBlank()
                ? RoleCatalog.departmentOf(target.role) : target.department;
        boolean sameDepartment = actorRoles.stream()
                .map(RoleCatalog::canonicalRole)
                .filter(java.util.Objects::nonNull)
                .anyMatch(role -> java.util.Objects.equals(role.department(), targetDepartment));
        if (platformTarget || !sameDepartment) {
            throw new BizException(1403, "不能停用平台管理员或跨部门账号");
        }
    }

    private List<String> rolesOf(String userId) {
        List<String> out = new ArrayList<>();
        for (SysUserRole ur : userRoleMapper.selectList(new LambdaQueryWrapper<SysUserRole>().eq(SysUserRole::getUserId, userId))) {
            out.add(ur.roleCode);
        }
        return out;
    }

    private void insertRole(String userId, String role) {
        SysUserRole ur = new SysUserRole();
        ur.id = Ids.next("ur");
        ur.userId = userId;
        ur.userType = "EMPLOYEE";
        ur.roleCode = role;
        ur.createdAt = TimeUtil.now();
        userRoleMapper.insert(ur);
    }

    private static void requireInternalRoles(List<String> roles) {
        for (String r : roles) {
            if (RoleCatalog.principalTypeOf(r) == RoleCatalog.PrincipalType.CUSTOMER) {
                throw new BizException(422,
                        "使用单位客户账号不在人员目录开通，请在「使用单位档案 → 客户账号」中开通");
            }
        }
    }

    private static void validateSameDepartment(List<String> roles) {
        String dept = null;
        boolean first = true;
        for (String r : roles) {
            RoleCatalog.Role cr = RoleCatalog.canonicalRole(r);
            if (cr == null) {
                throw new BizException(422, "未知角色: " + r);
            }
            String d = cr.department(); // P1：客户角色部门为 null（同为外部租户，视为同域）
            if (first) {
                dept = d;
                first = false;
            } else if (!java.util.Objects.equals(dept, d)) {
                throw new BizException(422, "跨部门兼任禁止（R7）");
            }
        }
    }

    private static String str(Map<String, Object> body, String key) {
        Object v = body == null ? null : body.get(key);
        return v == null ? null : String.valueOf(v);
    }

    @SuppressWarnings("unchecked")
    private static List<String> strList(Map<String, Object> body, String key) {
        Object v = body == null ? null : body.get(key);
        if (v instanceof List<?> list) {
            List<String> out = new ArrayList<>();
            for (Object o : list) out.add(String.valueOf(o));
            return out;
        }
        return List.of();
    }
}
