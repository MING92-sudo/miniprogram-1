package com.cqwlw.maintenance.controller;

import com.cqwlw.maintenance.common.BizException;
import com.cqwlw.maintenance.entity.AppFile;
import com.cqwlw.maintenance.mapper.AppFileMapper;
import com.cqwlw.maintenance.service.FileAccessTokenService;
import com.cqwlw.maintenance.service.FileStorageService;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 文件读取必须走流式响应，且不能丢掉原有的签名、类型、缓存与体积门禁。 */
class FileControllerStreamTest {

    private final FileStorageService storage = mock(FileStorageService.class);
    private final AppFileMapper mapper = mock(AppFileMapper.class);
    private final FileAccessTokenService token = mock(FileAccessTokenService.class);
    private FileController controller;

    @BeforeEach
    void setUp() {
        controller = new FileController(storage, mapper, token);
    }

    @Test
    void serveStreamsImageAndPreservesHeaders() throws Exception {
        AppFile f = file("image/jpeg", 3);
        when(token.verify("f1", "sig")).thenReturn(true);
        when(mapper.selectById("f1")).thenReturn(f);
        when(storage.exists(f)).thenReturn(true);
        byte[] data = {1, 2, 3};
        doAnswer(inv -> {
            OutputStream out = inv.getArgument(1);
            out.write(data);
            return null;
        }).when(storage).streamTo(eq(f), any(OutputStream.class));

        ResponseEntity<StreamingResponseBody> resp = controller.serve("f1", "sig");

        assertEquals(200, resp.getStatusCode().value());
        assertEquals("nosniff", resp.getHeaders().getFirst("X-Content-Type-Options"));
        assertEquals("private, max-age=3600", resp.getHeaders().getFirst(HttpHeaders.CACHE_CONTROL));
        assertEquals(MediaType.IMAGE_JPEG, resp.getHeaders().getContentType());
        assertEquals(3, resp.getHeaders().getContentLength());
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        resp.getBody().writeTo(out);
        assertArrayEquals(data, out.toByteArray());
        verify(storage).streamTo(eq(f), any(OutputStream.class));
        verify(storage, never()).readBytes(any());
    }

    @Test
    void serveRejectsOversizeBeforeStreaming() throws Exception {
        AppFile f = file("image/jpeg", 20L * 1024 * 1024 + 1);
        when(token.verify("f1", "sig")).thenReturn(true);
        when(mapper.selectById("f1")).thenReturn(f);
        when(storage.exists(f)).thenReturn(true);

        BizException e = assertThrows(BizException.class, () -> controller.serve("f1", "sig"));

        assertEquals(422, e.getCode());
        verify(storage, never()).streamTo(eq(f), any(OutputStream.class));
    }

    @Test
    void serveRejectsMissingFileBeforeStreaming() throws Exception {
        AppFile f = file("image/jpeg", 3);
        when(token.verify("f1", "sig")).thenReturn(true);
        when(mapper.selectById("f1")).thenReturn(f);
        when(storage.exists(f)).thenReturn(false);

        BizException e = assertThrows(BizException.class, () -> controller.serve("f1", "sig"));

        assertEquals(1404, e.getCode());
        verify(storage, never()).streamTo(eq(f), any(OutputStream.class));
    }

    @Test
    void serveFallsBackToOctetStreamForNonWhitelistedType() throws Exception {
        AppFile f = file("text/html", 3);
        when(token.verify("f1", "sig")).thenReturn(true);
        when(mapper.selectById("f1")).thenReturn(f);
        when(storage.exists(f)).thenReturn(true);

        ResponseEntity<StreamingResponseBody> resp = controller.serve("f1", "sig");

        assertEquals(MediaType.APPLICATION_OCTET_STREAM, resp.getHeaders().getContentType());
    }

    @Test
    void stsInvalidMaxAgeIs422Not500() {
        BizException e = assertThrows(BizException.class,
                () -> controller.sts(Map.of("maxAge", "abc"), mock(HttpServletRequest.class)));

        assertEquals(422, e.getCode());
        assertEquals("maxAge 须为整数", e.getMessage());
    }

    @Test
    void stsValidMaxAgeStillWorks() {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getScheme()).thenReturn("http");
        when(request.getServerName()).thenReturn("localhost");
        when(request.getServerPort()).thenReturn(8080);
        when(storage.stsDirective(eq(""), eq(1800), eq("http://localhost:8080")))
                .thenReturn(Map.of("mode", "LOCAL"));

        assertEquals(0, controller.sts(Map.of("maxAge", 1800), request).getCode());
    }

    private AppFile file(String contentType, long size) {
        AppFile f = new AppFile();
        f.id = "f1";
        f.objectKey = "2026/f1.jpg";
        f.contentType = contentType;
        f.sizeBytes = size;
        return f;
    }
}
