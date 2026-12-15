package com.graduation.smartwebtest.auth;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PasswordResetCodeTest {

    @Test
    void generatesSixDigitCodes() {
        for (int i = 0; i < 20; i++) {
            assertTrue(PasswordResetCode.generate().matches("\\d{6}"));
        }
    }

    @Test
    void hashesAreSaltedAndOnlyMatchTheOriginalCode() {
        String code = "123456";
        String first = PasswordResetCode.hash(code);
        String second = PasswordResetCode.hash(code);
        assertNotEquals(first, second);
        assertFalse(first.contains(code));
        assertTrue(PasswordResetCode.verify(code, first));
        assertTrue(PasswordResetCode.verify(code, second));
        assertFalse(PasswordResetCode.verify("654321", first));
        assertFalse(PasswordResetCode.verify("123456", "not-a-hash"));
    }
}
