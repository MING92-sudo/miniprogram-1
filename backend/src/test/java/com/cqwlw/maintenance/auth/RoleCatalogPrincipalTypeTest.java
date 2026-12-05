package com.cqwlw.maintenance.auth;

import com.cqwlw.maintenance.auth.RoleCatalog.PrincipalType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RoleCatalogPrincipalTypeTest {

    @Test
    void principalTypeOfClassifiesCustomerAndEmployee() {
        assertEquals(PrincipalType.CUSTOMER, RoleCatalog.principalTypeOf("CLIENT_ADMIN"));
        assertEquals(PrincipalType.CUSTOMER, RoleCatalog.principalTypeOf("CLIENT_SIGNER"));
        assertNull(RoleCatalog.principalTypeOf("UNIT_ADMIN")); // 旧码已退役
        assertEquals(PrincipalType.EMPLOYEE, RoleCatalog.principalTypeOf("MAINT_TECH"));
        assertEquals(PrincipalType.EMPLOYEE, RoleCatalog.principalTypeOf("PLATFORM_ADMIN"));
        assertNull(RoleCatalog.principalTypeOf("HACKER"));
        assertNull(RoleCatalog.principalTypeOf(null));
    }

    @Test
    void customerDepartmentProjectsNull() {
        assertNull(RoleCatalog.departmentOf("CLIENT_ADMIN"));
        assertNull(RoleCatalog.departmentOf("UNIT_ADMIN")); // 旧码已退役
        assertEquals("MAINT", RoleCatalog.departmentOf("MAINT_TECH"));
    }

    @Test
    void customerNotAssignableAndNoAdminConsole() {
        assertTrue(RoleCatalog.assignableRoles().stream().noneMatch(r -> r.code().startsWith("CLIENT")));
        assertFalse(RoleCatalog.canUseAdminConsole("CLIENT_ADMIN")); // 保持 false
    }
}
