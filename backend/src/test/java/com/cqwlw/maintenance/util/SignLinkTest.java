package com.cqwlw.maintenance.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SignLinkTest {

    @Test
    void absoluteBaseTrimsTrailingSlash() {
        assertEquals("https://m.example.com/sign#/r/ur_1?t=sg1",
                SignLink.of("https://m.example.com///", "ur_1", "sg1"));
    }

    @Test
    void blankBaseFallsBackToRelativePath() {
        assertEquals("/sign#/r/ur_1?t=sg1", SignLink.of("", "ur_1", "sg1"));
        assertEquals("/sign#/r/ur_1?t=sg1", SignLink.of(null, "ur_1", "sg1"));
    }

    @Test
    void missingRecordOrTokenReturnsEmpty() {
        assertEquals("", SignLink.of("https://m.example.com", null, "sg1"));
        assertEquals("", SignLink.of("https://m.example.com", "ur_1", " "));
        assertEquals("", SignLink.of("https://m.example.com", "", "sg1"));
    }
}
