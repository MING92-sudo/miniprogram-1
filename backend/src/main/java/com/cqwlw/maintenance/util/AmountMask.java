package com.cqwlw.maintenance.util;

import com.cqwlw.maintenance.auth.RoleCatalog;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** 合同/收费金额统一脱敏：服务端裁剪，前端不接收明文。 */
public final class AmountMask {

    private static final Set<String> FULL_AMOUNT = Set.of("MAINT_MGR", "PLATFORM_ADMIN", "SYS_ADMIN");
    private static final String MASK_TEXT = "¥ ***万（仅期与台量）";

    private AmountMask() {
    }

    public static boolean full(Set<String> roles) {
        if (roles == null) {
            return false;
        }
        for (String raw : roles) {
            String role = RoleCatalog.canonical(raw);
            if (role != null && FULL_AMOUNT.contains(role)) {
                return true;
            }
        }
        return false;
    }

    public static void mask(Map<String, Object> row, boolean full, String... keys) {
        for (String key : keys) {
            if (full) {
                row.put(key + "Masked", false);
                row.remove(key + "Text");
            } else {
                row.put(key, null);
                row.put(key + "Masked", true);
                row.put(key + "Text", MASK_TEXT);
            }
        }
    }

    public static void maskList(List<Map<String, Object>> rows, boolean full, String... keys) {
        if (rows == null) {
            return;
        }
        for (Map<String, Object> row : rows) {
            mask(row, full, keys);
        }
    }
}
