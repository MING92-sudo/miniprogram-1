package com.cqwlw.maintenance.auth;

import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class PermissionSnapshotLoaderTest {

    @Test
    void loadsInDbMode() {
        PermissionCatalogService catalog = mock(PermissionCatalogService.class);
        new PermissionSnapshotLoader(catalog, "db").run(null);
        verify(catalog).load();
    }

    @Test
    void doesNotLoadInStaticMode() {
        PermissionCatalogService catalog = mock(PermissionCatalogService.class);
        new PermissionSnapshotLoader(catalog, "static").run(null);
        verifyNoInteractions(catalog);
    }
}
