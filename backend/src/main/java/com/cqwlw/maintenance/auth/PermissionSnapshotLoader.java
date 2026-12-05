package com.cqwlw.maintenance.auth;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** Flyway 完成后加载权限快照；加载失败即启动失败。 */
@Component
public class PermissionSnapshotLoader implements ApplicationRunner {

    private final PermissionCatalogService catalog;

    public PermissionSnapshotLoader(PermissionCatalogService catalog) {
        this.catalog = catalog;
    }

    @Override
    public void run(ApplicationArguments args) {
        catalog.load();
    }
}
