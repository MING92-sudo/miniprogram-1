package com.cqwlw.maintenance;

import com.cqwlw.maintenance.config.AppProperties;
import com.cqwlw.maintenance.entity.ClientAccount;
import com.cqwlw.maintenance.entity.ClientSubscribeAuthorization;
import com.cqwlw.maintenance.entity.NotifyRecord;
import com.cqwlw.maintenance.mapper.BizProjectMapper;
import com.cqwlw.maintenance.mapper.ClientAccountMapper;
import com.cqwlw.maintenance.mapper.ClientSubscribeAuthorizationMapper;
import com.cqwlw.maintenance.mapper.MaintenanceContractMapper;
import com.cqwlw.maintenance.mapper.NotifyRecordMapper;
import com.cqwlw.maintenance.mapper.UseUnitMapper;
import com.cqwlw.maintenance.service.BillingSubscribePushService;
import com.cqwlw.maintenance.service.WxSubscribeMessageClient;
import com.cqwlw.maintenance.util.TimeUtil;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BillingSubscribePushServiceTest {

    private final AppProperties props = mock(AppProperties.class);
    private final ClientAccountMapper accountMapper = mock(ClientAccountMapper.class);
    private final ClientSubscribeAuthorizationMapper authMapper = mock(ClientSubscribeAuthorizationMapper.class);
    private final NotifyRecordMapper notifyMapper = mock(NotifyRecordMapper.class);
    private final WxSubscribeMessageClient wxClient = mock(WxSubscribeMessageClient.class);
    private final BillingSubscribePushService service = new BillingSubscribePushService(
            props, accountMapper, authMapper, notifyMapper, wxClient,
            mock(MaintenanceContractMapper.class), mock(BizProjectMapper.class), mock(UseUnitMapper.class));

    private void configured() {
        when(props.wxSubscribeConfigured()).thenReturn(true);
        when(props.getWxSubscribeBillingTemplateId()).thenReturn("tpl_1");
        when(props.getWxSubscribeBillingPage()).thenReturn("pkg-client/pages/todo/index");
        when(props.getWxSubscribeMiniprogramState()).thenReturn("formal");
    }

    private ClientAccount account(String id, String openid) {
        ClientAccount account = new ClientAccount();
        account.id = id;
        account.useUnitId = "uu_1";
        account.status = ClientAccount.STATUS_ACTIVE;
        account.enabled = 1;
        account.openid = openid;
        return account;
    }

    private ClientSubscribeAuthorization auth(String accountId, int remaining) {
        ClientSubscribeAuthorization auth = new ClientSubscribeAuthorization();
        auth.id = "csa_" + accountId;
        auth.clientAccountId = accountId;
        auth.useUnitId = "uu_1";
        auth.templateKey = ClientSubscribeAuthorization.TEMPLATE_BILLING;
        auth.remainingCount = remaining;
        auth.status = ClientSubscribeAuthorization.STATUS_ACTIVE;
        return auth;
    }

    private LocalDateTime now() {
        return TimeUtil.now();
    }

    @Test
    void sendsToAuthorizedAccountAndConsumesQuota() {
        configured();
        when(accountMapper.selectList(any())).thenReturn(List.of(account("ca_1", "openid_1")));
        ClientSubscribeAuthorization auth = auth("ca_1", 2);
        when(authMapper.selectOne(any())).thenReturn(auth);
        when(wxClient.send(eq("openid_1"), any()))
                .thenReturn(new WxSubscribeMessageClient.SendResult("SENT", null));

        int sent = service.pushForReminder("ct_1", "bp_1", "uu_1", "合同缴费提醒", "内容", "100.00元", now());

        assertEquals(1, sent);
        // 同一对象后续被改为 SENT，insert 只验证幂等键
        verify(notifyMapper).insert(argThat((NotifyRecord r) ->
                r.bizKey.startsWith("SUB|ct_1|bp_1|ca_1|")));
        verify(notifyMapper).updateById(argThat((NotifyRecord r) -> "SENT".equals(r.status)));
        assertEquals(1, auth.remainingCount);
        assertEquals(ClientSubscribeAuthorization.STATUS_ACTIVE, auth.status);
    }

    @Test
    void skipsWhenNoAuthorization() {
        configured();
        when(accountMapper.selectList(any())).thenReturn(List.of(account("ca_1", "openid_1")));
        when(authMapper.selectOne(any())).thenReturn(null);

        int sent = service.pushForReminder("ct_1", "bp_1", "uu_1", "t", "c", "100.00元", now());

        assertEquals(0, sent);
        verify(wxClient, never()).send(any(), any());
        verify(notifyMapper).insert(argThat((NotifyRecord r) -> "SKIPPED".equals(r.status)
                && "未授权或授权已用完".equals(r.errorMessage)));
    }

    @Test
    void recordsSkippedForAccountWithoutOpenid() {
        configured();
        when(accountMapper.selectList(any())).thenReturn(List.of(account("ca_1", null)));

        int sent = service.pushForReminder("ct_1", "bp_1", "uu_1", "t", "c", "100.00元", now());

        assertEquals(0, sent);
        verify(wxClient, never()).send(any(), any());
        verify(notifyMapper).insert(argThat((NotifyRecord r) -> "SKIPPED".equals(r.status)
                && "账号未绑定微信".equals(r.errorMessage)
                && r.bizKey.startsWith("SKIP|")));
    }

    @Test
    void skippedKeyDoesNotBlockLaterSend() {
        configured();
        when(accountMapper.selectList(any())).thenReturn(List.of(account("ca_1", "openid_1")));
        ClientSubscribeAuthorization auth = auth("ca_1", 1);
        when(authMapper.selectOne(any())).thenReturn(null, auth);
        when(wxClient.send(eq("openid_1"), any()))
                .thenReturn(new WxSubscribeMessageClient.SendResult("SENT", null));

        int first = service.pushForReminder("ct_1", "bp_1", "uu_1", "t", "c", "100元", now());
        int second = service.pushForReminder("ct_1", "bp_1", "uu_1", "t", "c", "100元", now());

        assertEquals(0, first);
        assertEquals(1, second);
        org.mockito.ArgumentCaptor<NotifyRecord> captor =
                org.mockito.ArgumentCaptor.forClass(NotifyRecord.class);
        verify(notifyMapper, org.mockito.Mockito.times(2)).insert(captor.capture());
        org.junit.jupiter.api.Assertions.assertTrue(
                captor.getAllValues().get(0).bizKey.startsWith("SKIP|"));
        org.junit.jupiter.api.Assertions.assertTrue(
                captor.getAllValues().get(1).bizKey.startsWith("SUB|"));
    }

    @Test
    void duplicateBizKeyDoesNotSendAgain() {
        configured();
        when(accountMapper.selectList(any())).thenReturn(List.of(account("ca_1", "openid_1")));
        when(authMapper.selectOne(any())).thenReturn(auth("ca_1", 2));
        when(notifyMapper.insert(any(NotifyRecord.class))).thenThrow(new DuplicateKeyException("dup"));

        int sent = service.pushForReminder("ct_1", "bp_1", "uu_1", "t", "c", "100.00元", now());

        assertEquals(0, sent);
        verify(wxClient, never()).send(any(), any());
    }

    @Test
    void oneAccountFailureDoesNotBlockTheNext() {
        configured();
        when(accountMapper.selectList(any())).thenReturn(List.of(
                account("ca_1", "openid_1"), account("ca_2", "openid_2")));
        when(authMapper.selectOne(any())).thenReturn(auth("ca_1", 1), auth("ca_2", 1));
        when(wxClient.send(eq("openid_1"), any())).thenThrow(new RuntimeException("boom"));
        when(wxClient.send(eq("openid_2"), any()))
                .thenReturn(new WxSubscribeMessageClient.SendResult("SENT", null));

        int sent = service.pushForReminder("ct_1", "bp_1", "uu_1", "t", "c", "100.00元", now());

        assertEquals(1, sent);
        verify(notifyMapper).updateById(argThat((NotifyRecord r) -> "FAILED".equals(r.status)));
        verify(notifyMapper).updateById(argThat((NotifyRecord r) -> "SENT".equals(r.status)));
    }
}

