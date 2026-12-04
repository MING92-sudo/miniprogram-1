package com.cqwlw.maintenance.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** Flyway 完成后加载权限快照；db 模式下加载失败即启动失败。 */
@Component
public class PermissionSnapshotLoader implements ApplicationRunner {

    private final PermissionCatalogService catalog;
    private final boolean dbSource;

    public PermissionSnapshotLoader(PermissionCatalogService catalog,
                                    @Value("${app.rbac.source:db}") String source) {
        if (!"db".equals(source) && !"static".equals(source)) {
            throw new IllegalStateException("APP_RBAC_SOURCE 只能是 db 或 static: " + source);
        }
        this.catalog = catalog;
        this.dbSource = "db".equals(source);
    }

    @Override
    public void run(ApplicationArguments args) {
        if (dbSource) {
            catalog.load();
        }
    }
}
