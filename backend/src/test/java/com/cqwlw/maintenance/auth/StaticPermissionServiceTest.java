package com.cqwlw.maintenance.auth;

import com.cqwlw.maintenance.common.BizException;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class StaticPermissionServiceTest {

    private final StaticPermissionService service = new StaticPermissionService();

    @Test
    void yRoleWrites() {
        service.require(Set.of("PLATFORM_ADMIN"), "handover:create", true);
    }

    @Test
    void cRoleReadsButCannotWrite() {
        service.require(Set.of("INST_CLERK"), "handover:view", false);
        assertThrows(BizException.class,
                () -> service.require(Set.of("INST_CLERK"), "handover:view", true));
    }

    @Test
    void denyThrows() {
        assertThrows(BizException.class,
                () -> service.require(Set.of("MAINT_TECH"), "handover:create", false));
    }

    @Test
    void multiRoleUnion() {
        service.require(Set.of("LEADER", "MAINT_MGR"), "record:amend", false);
    }

    @Test
    void consoleReadForAnyAdminConsoleRole() {
        service.require(Set.of("INST_MGR"), "console:read", false);
        assertThrows(BizException.class,
                () -> service.require(Set.of("INST_MGR"), "console:write", true));
    }

    @Test
    void consoleReadCannotWrite() {
        assertThrows(BizException.class,
                () -> service.require(Set.of("INST_MGR"), "console:read", true));
    }

    @Test
    void platformAdminConsoleReadIsY() {
        assertEquals(PermissionMatrix.TriState.Y, service.state("PLATFORM_ADMIN", "console:read"));
    }

    @Test
    void unknownCodeFailsLoudly() {
        assertThrows(IllegalArgumentException.class,
                () -> service.require(Set.of("PLATFORM_ADMIN"), "no:such:code", true));
    }
}
