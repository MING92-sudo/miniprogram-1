package com.cqwlw.maintenance.util;

import java.util.Set;

/** 必拍检查项：保存与签退时必须有现场照片（不适用 NA 除外）。名称与模板/前端/mock 同口径。 */
public final class MandatoryPhoto {

    private static final Set<String> EXACT = Set.of("轿顶", "驱动主机", "层门门锁电气触点", "底坑环境", "底坑");
    private static final String CABIN_DISPLAY_PREFIX = "轿内显示、指令按钮";

    private MandatoryPhoto() {
    }

    public static boolean isMandatory(Object name) {
        if (name == null) {
            return false;
        }
        String n = String.valueOf(name).trim();
        return EXACT.contains(n) || n.startsWith(CABIN_DISPLAY_PREFIX);
    }
}
