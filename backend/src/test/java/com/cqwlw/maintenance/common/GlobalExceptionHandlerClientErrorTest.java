package com.cqwlw.maintenance.common;

import com.cqwlw.maintenance.auth.AuditInterceptor;
import com.cqwlw.maintenance.service.AuditLogService;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.multipart.MultipartException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 客户端错误映射回归（E2E 发现）：缺查询参数与非 multipart 上传原本落到兜底 handler，返回 500「服务内部错误」，把「调用方漏参」伪装成服务端故障。 */
class GlobalExceptionHandlerClientErrorTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler(mock(AuditLogService.class));

    private HttpServletRequest request() {
        HttpServletRequest req = mock(HttpServletRequest.class);
        when(req.getMethod()).thenReturn("POST");
        when(req.getRequestURI()).thenReturn("/admin/x");
        return req;
    }

    @Test
    void missingQueryParamIs400Not500() {
        HttpServletRequest req = request();
        ApiResponse<Void> resp = handler.handleMissingParam(
                new MissingServletRequestParameterException("planId", "String"), req);
        assertEquals(400, resp.getCode());
        assertEquals("缺少必填参数：planId", resp.getMessage());
        verify(req).setAttribute(AuditInterceptor.ATTR_RESULT_CODE, 400);
    }

    @Test
    void nonMultipartUploadIs415Not500() {
        HttpServletRequest req = request();
        ApiResponse<Void> resp = handler.handleNotMultipart(
                new MultipartException("Current request is not a multipart request"), req);
        assertEquals(415, resp.getCode());
        verify(req).setAttribute(AuditInterceptor.ATTR_RESULT_CODE, 415);
    }

    @Test
    void unsupportedMediaTypeIs415() {
        HttpServletRequest req = request();
        ApiResponse<Void> resp = handler.handleMediaType(
                new HttpMediaTypeNotSupportedException("text/plain"), req);
        assertEquals(415, resp.getCode());
        verify(req).setAttribute(AuditInterceptor.ATTR_RESULT_CODE, 415);
    }
}
