package com.cqwlw.maintenance.auth;

import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class PermissionSnapshotLoaderTest {

    @Test
    void loadsSnapshotOnStartup() {
        PermissionCatalogService catalog = mock(PermissionCatalogService.class);
        new PermissionSnapshotLoader(catalog).run(null);
        verify(catalog).load();
    }
}
