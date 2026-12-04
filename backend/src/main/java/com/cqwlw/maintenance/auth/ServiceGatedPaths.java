package com.cqwlw.maintenance.auth;

import org.springframework.util.AntPathMatcher;

import java.util.LinkedHashMap;
import java.util.Map;

/** 已登录但由服务层做归属/状态校验的端点；每条必须写明原因，且不得包含管理端端点。 */
public final class ServiceGatedPaths {

    private static final AntPathMatcher MATCHER = new AntPathMatcher();
    private static final Map<String, String> PATTERNS = new LinkedHashMap<>();

    static {
        reason("/records/**", "小程序记录详情，服务层按工单归属校验");
        reason("/faults/**", "现场急修单，服务层按归属/状态校验");
        reason("/rescues/**", "急修救援，服务层按归属校验");
        reason("/drills/**", "演练记录，服务层按组织/归属校验");
        reason("/inspects/**", "检查记录，服务层按组织/归属校验");
        reason("/messages/**", "站内消息，服务层按接收人校验");
        reason("/knowledge/**", "知识库登录后只读");
        reason("/elevators/**", "小程序/使用单位共用读接口与现场更正，服务层归属校验（1403）");
        reason("/unit/**", "使用单位门户，AuthInterceptor 客户主体收敛 + 服务层单位锚点");
        reason("/auth/**", "登录/会话自助接口，AuthInterceptor 校验当前主体");
        reason("/files/**", "文件上传/读取，时效签名与服务层权限校验");
        reason("/location/**", "定位逆解析，登录后只读");
        reason("/maintenance-calendar/**", "维保日历，登录后只读");
        reason("/work-orders/**", "小程序工单签字/复核，服务层归属与状态校验");
        reason("/menu/**", "小程序工作台菜单，按当前角色投影");
        reason("/me/**", "小程序个人菜单，按当前角色投影");
        reason("/home/**", "小程序首页汇总，按当前角色与数据范围投影");
        reason("/handovers/*/sign", "移交单节点签字，服务层按节点授权角色校验");
    }

    private ServiceGatedPaths() {
    }

    private static void reason(String pattern, String why) {
        PATTERNS.put(pattern, why);
    }

    public static String reason(String path) {
        for (Map.Entry<String, String> entry : PATTERNS.entrySet()) {
            if (MATCHER.match(entry.getKey(), path)) {
                return entry.getValue();
            }
        }
        return null;
    }
}
