package com.cqwlw.maintenance.auth;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/** 判定事实源选择：db=数据库快照（默认），static=回退静态矩阵。 */
@Configuration
public class PermissionServiceConfig {

    @Bean
    @Primary
    @ConditionalOnProperty(name = "app.rbac.source", havingValue = "static")
    public PermissionService staticPermissionService() {
        return new StaticPermissionService();
    }

    @Bean
    @Primary
    @ConditionalOnProperty(name = "app.rbac.source", havingValue = "db", matchIfMissing = true)
    public PermissionService dbPermissionService(PermissionCatalogService catalog) {
        return catalog;
    }
}
