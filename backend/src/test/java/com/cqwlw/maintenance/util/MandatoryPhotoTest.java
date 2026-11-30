package com.cqwlw.maintenance.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MandatoryPhotoTest {

    @Test
    void matchesFiveMandatoryCategories() {
        assertTrue(MandatoryPhoto.isMandatory("轿顶"));
        assertTrue(MandatoryPhoto.isMandatory("驱动主机"));
        assertTrue(MandatoryPhoto.isMandatory("轿内显示、指令按钮、IC卡系统"));
        assertTrue(MandatoryPhoto.isMandatory("轿内显示、指令按钮"));
        assertTrue(MandatoryPhoto.isMandatory("层门门锁电气触点"));
        assertTrue(MandatoryPhoto.isMandatory("底坑环境"));
        assertTrue(MandatoryPhoto.isMandatory("底坑"));
    }

    @Test
    void doesNotMatchSimilarNames() {
        assertFalse(MandatoryPhoto.isMandatory("轿顶检修开关、停止装置"));
        assertFalse(MandatoryPhoto.isMandatory("底坑停止装置"));
        assertFalse(MandatoryPhoto.isMandatory("轿顶、轿厢架、轿门及其附件安装螺栓"));
        assertFalse(MandatoryPhoto.isMandatory("层门门锁自动复位"));
        assertFalse(MandatoryPhoto.isMandatory("驱动主机的固定"));
        assertFalse(MandatoryPhoto.isMandatory(null));
    }
}
