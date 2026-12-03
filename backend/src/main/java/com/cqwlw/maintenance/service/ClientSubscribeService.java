package com.cqwlw.maintenance.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.cqwlw.maintenance.common.BizException;
import com.cqwlw.maintenance.common.Ids;
import com.cqwlw.maintenance.config.AppProperties;
import com.cqwlw.maintenance.entity.ClientAccount;
import com.cqwlw.maintenance.entity.ClientSubscribeAuthorization;
import com.cqwlw.maintenance.mapper.ClientAccountMapper;
import com.cqwlw.maintenance.mapper.ClientSubscribeAuthorizationMapper;
import com.cqwlw.maintenance.util.TimeUtil;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

/** 客户订阅授权：按账号+模板记录一次性订阅额度，accept 累加，ban/43101 失效。 */
@Service
public class ClientSubscribeService {

    private final AppProperties props;
    private final ClientAccountMapper clientAccountMapper;
    private final ClientSubscribeAuthorizationMapper authMapper;

    public ClientSubscribeService(AppProperties props, ClientAccountMapper clientAccountMapper,
                                  ClientSubscribeAuthorizationMapper authMapper) {
        this.props = props;
        this.clientAccountMapper = clientAccountMapper;
        this.authMapper = authMapper;
    }

    /** 当前账号的订阅设置；未配置模板或微信凭证时 enabled=false。 */
    public Map<String, Object> setting(String clientAccountId) {
        requireAccount(clientAccountId);
        ClientSubscribeAuthorization auth = find(clientAccountId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("enabled", props.wxSubscribeConfigured());
        out.put("templateId", props.getWxSubscribeBillingTemplateId() == null
                ? "" : props.getWxSubscribeBillingTemplateId());
        out.put("subscribed", auth != null && auth.usable());
        out.put("remaining", auth == null || auth.remainingCount == null ? 0 : auth.remainingCount);
        return out;
    }

    /** 记录小程序授权结果，返回最新订阅状态。 */
    public Map<String, Object> authorize(String clientAccountId, String result) {
        if (!"accept".equals(result) && !"reject".equals(result) && !"ban".equals(result)) {
            throw new BizException(422, "授权结果无效");
        }
        if (!props.wxSubscribeConfigured()) {
            throw new BizException(422, "订阅消息未配置");
        }
        ClientAccount account = requireAccount(clientAccountId);
        ClientSubscribeAuthorization auth = find(clientAccountId);
        if ("accept".equals(result)) {
            if (auth == null) {
                auth = newAuth(account);
                auth.remainingCount = 1;
                auth.status = ClientSubscribeAuthorization.STATUS_ACTIVE;
                auth.lastGrantedAt = TimeUtil.now();
                authMapper.insert(auth);
            } else {
                auth.remainingCount = (auth.remainingCount == null ? 0 : auth.remainingCount) + 1;
                auth.status = ClientSubscribeAuthorization.STATUS_ACTIVE;
                auth.lastGrantedAt = TimeUtil.now();
                auth.updatedAt = TimeUtil.now();
                authMapper.updateById(auth);
            }
        } else if ("ban".equals(result)) {
            if (auth == null) {
                auth = newAuth(account);
                auth.remainingCount = 0;
                auth.status = ClientSubscribeAuthorization.STATUS_DENIED;
                authMapper.insert(auth);
            } else {
                auth.remainingCount = 0;
                auth.status = ClientSubscribeAuthorization.STATUS_DENIED;
                auth.updatedAt = TimeUtil.now();
                authMapper.updateById(auth);
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("subscribed", auth != null && auth.usable());
        out.put("remaining", auth == null || auth.remainingCount == null ? 0 : auth.remainingCount);
        return out;
    }

    private ClientAccount requireAccount(String clientAccountId) {
        ClientAccount account = clientAccountMapper.selectById(clientAccountId);
        if (account == null) {
            throw new BizException(403, "仅使用单位账号可操作订阅提醒");
        }
        return account;
    }

    private ClientSubscribeAuthorization find(String clientAccountId) {
        return authMapper.selectOne(new LambdaQueryWrapper<ClientSubscribeAuthorization>()
                .eq(ClientSubscribeAuthorization::getClientAccountId, clientAccountId)
                .eq(ClientSubscribeAuthorization::getTemplateKey,
                        ClientSubscribeAuthorization.TEMPLATE_BILLING)
                .last("LIMIT 1"));
    }

    private ClientSubscribeAuthorization newAuth(ClientAccount account) {
        ClientSubscribeAuthorization auth = new ClientSubscribeAuthorization();
        auth.id = Ids.next("csa");
        auth.clientAccountId = account.id;
        auth.useUnitId = account.useUnitId;
        auth.templateKey = ClientSubscribeAuthorization.TEMPLATE_BILLING;
        auth.createdAt = TimeUtil.now();
        return auth;
    }
}
