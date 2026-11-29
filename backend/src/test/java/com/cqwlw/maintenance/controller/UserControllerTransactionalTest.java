package com.cqwlw.maintenance.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;

import java.lang.reflect.Method;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 用户管理写操作必须整体事务化：
 * create 的「员工行 + N 个角色行」、assignRoles 的「删旧角色 + 插新角色 + 改员工 + bump」、
 * resign 的「工单/急修迁移 + 停用 + bump」任一步失败都要回滚，避免留半截数据。
 */
class UserControllerTransactionalTest {

    @Test
    void createIsTransactionalRollbackForException() throws Exception {
        Method m = UserController.class.getMethod("create", Map.class, HttpServletRequest.class);
        assertRollbackForException(m);
    }

    @Test
    void assignRolesIsTransactionalRollbackForException() throws Exception {
        Method m = UserController.class.getMethod("assignRoles", String.class, Map.class, HttpServletRequest.class);
        assertRollbackForException(m);
    }

    @Test
    void resignIsTransactionalRollbackForException() throws Exception {
        Method m = UserController.class.getMethod("resign", String.class, Map.class, HttpServletRequest.class);
        assertRollbackForException(m);
    }

    private static void assertRollbackForException(Method m) {
        Transactional tx = m.getAnnotation(Transactional.class);
        assertNotNull(tx, m.getName() + " 缺少 @Transactional");
        assertTrue(tx.rollbackFor().length > 0 && tx.rollbackFor()[0] == Exception.class,
                m.getName() + " 必须声明 rollbackFor = Exception.class");
        assertEquals(org.springframework.transaction.annotation.Propagation.REQUIRED, tx.propagation(),
                m.getName() + " 必须使用默认 REQUIRED 传播以复用外层事务");
    }
}
