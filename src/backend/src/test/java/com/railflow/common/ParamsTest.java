package com.railflow.common;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ParamsTest {
    @Test
    void missingAndMalformedValuesKeepDistinctMessages() {
        invalid("缺少参数 q", () -> Params.requireText(null, "q", 2));
        invalid("参数 q 超长", () -> Params.requireText(" abc ", "q", 2));
        invalid("缺少参数 d", () -> Params.requireIsoDate("  ", "d"));
        invalid("参数 d 不是 ISO 日期", () -> Params.requireIsoDate("2026-02-29", "d"));
        invalid("缺少参数 n", () -> Params.requiredPositiveInt("\t", "n"));
        invalid("参数 n 必须为正整数", () -> Params.requiredPositiveInt("0", "n"));
        invalid("参数 n 不是整数", () -> Params.requiredPositiveInt("2147483648", "n"));
        invalid("参数 n 不是整数", () -> Params.optionalInt("x", "n", 2, 1, 3));
        invalid("参数 n 超出范围 1-3", () -> Params.optionalInt("4", "n", 2, 1, 3));
    }

    @Test
    void preservesTrimmingDefaultsAndInclusiveLimits() {
        assertEquals("ab", Params.requireText(" ab ", "q", 2));
        assertEquals(LocalDate.of(2024, 2, 29), Params.requireIsoDate(" 2024-02-29 ", "d"));
        assertEquals(1, Params.requiredPositiveInt(" +1 ", "n"));
        assertEquals(2, Params.optionalInt(" ", "n", 2, 1, 3));
        assertEquals(3, Params.optionalInt(" 3 ", "n", 2, 1, 3));
    }

    private static void invalid(String message, Executable call) {
        ApiException error = assertThrows(ApiException.class, call);
        assertEquals(ErrorCode.VALIDATION_FAILED, error.code());
        assertEquals(message, error.getMessage());
    }
}
