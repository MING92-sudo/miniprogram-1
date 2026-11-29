package com.cqwlw.maintenance;

import com.cqwlw.maintenance.config.AppProperties;
import com.cqwlw.maintenance.entity.AppFile;
import com.cqwlw.maintenance.service.FileAccessTokenService;
import com.cqwlw.maintenance.service.FileStorageService;
import com.qcloud.cos.COSClient;
import com.qcloud.cos.exception.CosClientException;
import com.qcloud.cos.model.COSObject;
import com.qcloud.cos.model.COSObjectInputStream;
import org.apache.http.client.methods.HttpRequestBase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FileStorageStreamTest {

    private static final byte[] DATA = "streamed-image-bytes".getBytes();

    @TempDir
    Path tempDir;

    @Test
    void streamsLocalFileAndReportsExistence() throws Exception {
        FileStorageService svc = service(props());
        AppFile f = file();
        Files.write(svc.localPath(f), DATA);

        assertTrue(svc.exists(f));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        svc.streamTo(f, out);

        assertArrayEquals(DATA, out.toByteArray());
    }

    @Test
    void cosCacheMissStreamsToResponseAndWritesBackLocalCache() throws Exception {
        AppProperties p = props();
        p.setCosBucket("bucket");
        p.setCosRegion("ap-shanghai");
        FileStorageService svc = service(p);
        AppFile f = file();

        COSClient cos = mock(COSClient.class);
        COSObject obj = mock(COSObject.class);
        when(cos.getObject("bucket", f.objectKey)).thenReturn(obj);
        when(obj.getObjectContent()).thenReturn(new COSObjectInputStream(
                new ByteArrayInputStream(DATA), mock(HttpRequestBase.class)));
        setCosClient(svc, cos);

        assertFalse(svc.exists(f));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        svc.streamTo(f, out);

        assertArrayEquals(DATA, out.toByteArray());
        assertArrayEquals(DATA, Files.readAllBytes(svc.localPath(f)));
        assertTrue(svc.exists(f));
    }

    @Test
    void failedCosStreamLeavesNoPartialCache() throws Exception {
        AppProperties p = props();
        p.setCosBucket("bucket");
        p.setCosRegion("ap-shanghai");
        FileStorageService svc = service(p);
        AppFile f = file();

        COSClient cos = mock(COSClient.class);
        COSObject obj = mock(COSObject.class);
        when(cos.getObject("bucket", f.objectKey)).thenReturn(obj);
        when(obj.getObjectContent()).thenReturn(new COSObjectInputStream(new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("network reset");
            }
        }, mock(HttpRequestBase.class)));
        setCosClient(svc, cos);

        assertThrows(IOException.class, () -> svc.streamTo(f, new ByteArrayOutputStream()));
        assertFalse(Files.exists(svc.localPath(f)));
        try (var paths = Files.list(tempDir)) {
            assertTrue(paths.noneMatch(x -> x.getFileName().toString().endsWith(".part")));
        }
    }

    @Test
    void getObjectFailureLeavesNoTempFile() throws Exception {
        AppProperties p = props();
        p.setCosBucket("bucket");
        p.setCosRegion("ap-shanghai");
        FileStorageService svc = service(p);
        AppFile f = file();

        COSClient cos = mock(COSClient.class);
        // 关键：临时文件已创建、getObject 抛异常时也必须被清理
        when(cos.getObject("bucket", f.objectKey)).thenAnswer(inv -> {
            try (var paths = Files.list(tempDir)) {
                assertTrue(paths.anyMatch(x -> x.getFileName().toString().endsWith(".part")),
                        "getObject 抛错前应已创建 .part 临时文件");
            }
            throw new CosClientException("cos down");
        });
        setCosClient(svc, cos);

        assertThrows(CosClientException.class, () -> svc.streamTo(f, new ByteArrayOutputStream()));
        try (var paths = Files.list(tempDir)) {
            assertTrue(paths.noneMatch(x -> x.getFileName().toString().endsWith(".part")));
        }
    }

    @Test
    void missingLocalFileWithoutCosFailsBeforeReading() {
        FileStorageService svc = service(props());

        assertFalse(svc.exists(file()));
        assertThrows(IOException.class, () -> svc.streamTo(file(), new ByteArrayOutputStream()));
    }

    private AppProperties props() {
        AppProperties p = new AppProperties();
        p.setJwtSecret("unit-test-secret-0123456789abcdef");
        p.setFileStorageDir(tempDir.toString());
        return p;
    }

    private FileStorageService service(AppProperties p) {
        return new FileStorageService(p, null, null, null, new FileAccessTokenService(p));
    }

    private AppFile file() {
        AppFile f = new AppFile();
        f.id = "f1";
        f.objectKey = "2026/f1.jpg";
        f.contentType = "image/jpeg";
        f.sizeBytes = (long) DATA.length;
        return f;
    }

    private void setCosClient(FileStorageService svc, COSClient cos) throws Exception {
        Field field = FileStorageService.class.getDeclaredField("cosClient");
        field.setAccessible(true);
        field.set(svc, cos);
    }
}
