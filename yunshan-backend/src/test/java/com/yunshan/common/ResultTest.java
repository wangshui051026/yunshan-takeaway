package com.yunshan.common;

import com.yunshan.common.result.ErrorCode;
import com.yunshan.common.result.Result;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 统一响应契约测试：三端所有接口都依赖 Result，结构一旦改动必须在这里体现。
 */
class ResultTest {

    @Test
    @DisplayName("成功响应：code=200，时间戳必填")
    void okShouldCarrySuccessCodeAndTimestamp() {
        Result<String> result = Result.ok("hello");
        assertEquals(ErrorCode.SUCCESS.getCode(), result.getCode());
        assertEquals("hello", result.getData());
        assertTrue(result.isSuccess());
        assertTrue(result.getTimestamp() > 0);
    }

    @Test
    @DisplayName("无数据的成功响应：data 为 null 但仍是成功")
    void okWithoutDataShouldStillBeSuccess() {
        Result<Void> result = Result.ok();
        assertTrue(result.isSuccess());
        assertNull(result.getData());
    }

    @Test
    @DisplayName("失败响应：错误码与消息透传，data 为 null")
    void failShouldCarryErrorCode() {
        Result<Object> result = Result.fail(ErrorCode.FORBIDDEN);
        assertEquals(403, result.getCode());
        assertFalse(result.isSuccess());
        assertNull(result.getData());
        assertNotNull(result.getMsg());
    }

    @Test
    @DisplayName("错误码覆盖 200/400/401/403/404/500/600 七类")
    void errorCodeShouldCoverAllPlannedCodes() {
        int[] expected = {200, 400, 401, 403, 404, 500, 600};
        assertEquals(expected.length, ErrorCode.values().length);
        for (int code : expected) {
            boolean found = false;
            for (ErrorCode errorCode : ErrorCode.values()) {
                if (errorCode.getCode() == code) {
                    found = true;
                    break;
                }
            }
            assertTrue(found, "缺少错误码: " + code);
        }
    }
}
