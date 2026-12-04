package com.cqwlw.maintenance.config;

import com.cqwlw.maintenance.auth.AdminRoleInterceptor;
import com.cqwlw.maintenance.auth.AuditInterceptor;
import com.cqwlw.maintenance.auth.AuthInterceptor;
import com.cqwlw.maintenance.auth.LegacyModuleInterceptor;
import com.cqwlw.maintenance.auth.PermissionInterceptor;
import com.cqwlw.maintenance.auth.PublicPaths;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final AuthInterceptor authInterceptor;
    private final PermissionInterceptor permissionInterceptor;
    private final AdminRoleInterceptor adminRoleInterceptor;
    private final AuditInterceptor auditInterceptor;
    private final LegacyModuleInterceptor legacyModuleInterceptor;

    public WebConfig(AuthInterceptor authInterceptor, PermissionInterceptor permissionInterceptor,
                     AdminRoleInterceptor adminRoleInterceptor,
                     AuditInterceptor auditInterceptor, LegacyModuleInterceptor legacyModuleInterceptor) {
        this.authInterceptor = authInterceptor;
        this.permissionInterceptor = permissionInterceptor;
        this.adminRoleInterceptor = adminRoleInterceptor;
        this.auditInterceptor = auditInterceptor;
        this.legacyModuleInterceptor = legacyModuleInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(authInterceptor)
                .addPathPatterns("/**")
                // select-unit 不在此列：必须经 AuthInterceptor 校验短时 sel 令牌
                .excludePathPatterns(PublicPaths.patterns());
        // 注解权限判定在鉴权之后、粗粒度门禁之前，避免细粒度结果被 console:* 提前覆盖
        registry.addInterceptor(permissionInterceptor)
                .addPathPatterns("/**");
        // 顺序在鉴权之后：依赖 AuthInterceptor 写入的 role attribute
        registry.addInterceptor(adminRoleInterceptor)
                .addPathPatterns(
                        "/admin/**", "/reg/**", "/platform/**",
                        "/company/**", "/use-units/**", "/employees/**", "/elevators/**");
        // 审计：管理端写操作留痕（afterCompletion 按方法过滤 GET）。
        // 覆盖全部高敏感写操作：角色/账号变更、系统设置、区域/合同/移交、项目/邀请/授权等。
        // 注意：这里只扩展审计路径，不改变 AuthInterceptor 与 AdminRoleInterceptor 的鉴权边界。
        registry.addInterceptor(auditInterceptor)
                .addPathPatterns(
                        "/admin/**", "/reg/**", "/platform/**",
                        "/company/**", "/use-units/**", "/employees/**", "/elevators/**",
                        "/users/**", "/org/**", "/projects/**", "/invites/**", "/grants/**",
                        "/elevator-changes/**", "/settings/**", "/export-approvals/**",
                        "/regions/**", "/contracts/**", "/handovers/**", "/unit/accounts");
        registry.addInterceptor(legacyModuleInterceptor)
                .addPathPatterns(
                        "/rescues", "/rescues/**",
                        "/drills", "/drills/**",
                        "/inspects", "/inspects/**",
                        "/knowledge", "/knowledge/**");
    }
}
