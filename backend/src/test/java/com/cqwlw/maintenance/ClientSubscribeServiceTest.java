package com.cqwlw.maintenance;

import com.cqwlw.maintenance.common.BizException;
import com.cqwlw.maintenance.config.AppProperties;
import com.cqwlw.maintenance.entity.ClientAccount;
import com.cqwlw.maintenance.entity.ClientSubscribeAuthorization;
import com.cqwlw.maintenance.mapper.ClientAccountMapper;
import com.cqwlw.maintenance.mapper.ClientSubscribeAuthorizationMapper;
import com.cqwlw.maintenance.service.ClientSubscribeService;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ClientSubscribeServiceTest {

    private final AppProperties props = mock(AppProperties.class);
    private final ClientAccountMapper accountMapper = mock(ClientAccountMapper.class);
    private final ClientSubscribeAuthorizationMapper authMapper = mock(ClientSubscribeAuthorizationMapper.class);
    private final ClientSubscribeService service = new ClientSubscribeService(props, accountMapper, authMapper);

    private void configured() {
        when(props.wxSubscribeConfigured()).thenReturn(true);
        when(props.getWxSubscribeBillingTemplateId()).thenReturn("tpl_1");
    }

    private ClientAccount account() {
        ClientAccount account = new ClientAccount();
        account.id = "ca_1";
        account.useUnitId = "uu_1";
        account.status = ClientAccount.STATUS_ACTIVE;
        account.enabled = 1;
        return account;
    }

    private ClientSubscribeAuthorization auth(int remaining) {
        ClientSubscribeAuthorization auth = new ClientSubscribeAuthorization();
        auth.id = "csa_1";
        auth.clientAccountId = "ca_1";
        auth.useUnitId = "uu_1";
        auth.templateKey = ClientSubscribeAuthorization.TEMPLATE_BILLING;
        auth.remainingCount = remaining;
        auth.status = ClientSubscribeAuthorization.STATUS_ACTIVE;
        return auth;
    }

    @Test
    void acceptCreatesAuthorization() {
        configured();
        when(accountMapper.selectById("ca_1")).thenReturn(account());
        when(authMapper.selectOne(any())).thenReturn(null);

        Map<String, Object> out = service.authorize("ca_1", "accept");

        assertEquals(true, out.get("subscribed"));
        assertEquals(1, out.get("remaining"));
        verify(authMapper).insert(any(ClientSubscribeAuthorization.class));
    }

    @Test
    void acceptAccumulatesExistingQuota() {
        configured();
        when(accountMapper.selectById("ca_1")).thenReturn(account());
        ClientSubscribeAuthorization existing = auth(2);
        when(authMapper.selectOne(any())).thenReturn(existing);

        Map<String, Object> out = service.authorize("ca_1", "accept");

        assertEquals(3, out.get("remaining"));
        verify(authMapper).updateById(existing);
    }

    @Test
    void rejectKeepsExistingQuota() {
        configured();
        when(accountMapper.selectById("ca_1")).thenReturn(account());
        when(authMapper.selectOne(any())).thenReturn(auth(2));

        Map<String, Object> out = service.authorize("ca_1", "reject");

        assertEquals(true, out.get("subscribed"));
        assertEquals(2, out.get("remaining"));
        verify(authMapper, never()).updateById(any(ClientSubscribeAuthorization.class));
    }

    @Test
    void banClearsQuota() {
        configured();
        when(accountMapper.selectById("ca_1")).thenReturn(account());
        ClientSubscribeAuthorization existing = auth(2);
        when(authMapper.selectOne(any())).thenReturn(existing);

        Map<String, Object> out = service.authorize("ca_1", "ban");

        assertEquals(false, out.get("subscribed"));
        assertEquals(0, out.get("remaining"));
        assertEquals(ClientSubscribeAuthorization.STATUS_DENIED, existing.status);
    }

    @Test
    void rejectsUnknownResult() {
        BizException e = assertThrows(BizException.class, () -> service.authorize("ca_1", "maybe"));
        assertEquals(422, e.getCode());
    }

    @Test
    void rejectsNonClientAccount() {
        configured();
        when(accountMapper.selectById("emp_1")).thenReturn(null);

        BizException e = assertThrows(BizException.class, () -> service.authorize("emp_1", "accept"));
        assertEquals(403, e.getCode());
    }

    @Test
    void settingDisabledWhenNotConfigured() {
        when(props.wxSubscribeConfigured()).thenReturn(false);
        when(accountMapper.selectById("ca_1")).thenReturn(account());
        when(authMapper.selectOne(any())).thenReturn(null);

        Map<String, Object> out = service.setting("ca_1");

        assertFalse((Boolean) out.get("enabled"));
        assertFalse((Boolean) out.get("subscribed"));
        assertTrue(out.get("templateId").toString().isEmpty());
    }

    @Test
    void settingRejectsNonClientAccount() {
        when(accountMapper.selectById("emp_1")).thenReturn(null);

        BizException e = assertThrows(BizException.class, () -> service.setting("emp_1"));
        assertEquals(403, e.getCode());
    }
}
