package com.cqwlw.maintenance.auth;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PublicPathsTest {

    @Test
    void staticAssetsArePublic() {
        assertTrue(PublicPaths.isPublic("/"));
        assertTrue(PublicPaths.isPublic("/index.html"));
        assertTrue(PublicPaths.isPublic("/logo.png"));
        assertTrue(PublicPaths.isPublic("/favicon.ico"));
        assertTrue(PublicPaths.isPublic("/assets/index-abc123.js"));
    }

    @Test
    void apiEndpointsAreNotPublicByDefault() {
        assertFalse(PublicPaths.isPublic("/admin/stats"));
        assertFalse(PublicPaths.isPublic("/work-orders"));
        assertFalse(PublicPaths.isPublic("/auth/me"));
    }
}
