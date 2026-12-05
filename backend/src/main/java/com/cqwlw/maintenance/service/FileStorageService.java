package com.cqwlw.maintenance.service;

import com.cqwlw.maintenance.common.Ids;
import com.cqwlw.maintenance.common.BizException;
import com.cqwlw.maintenance.config.AppProperties;
import com.cqwlw.maintenance.entity.AppFile;
import com.cqwlw.maintenance.mapper.AppFileMapper;
import com.cqwlw.maintenance.util.TimeUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qcloud.cos.COSClient;
import com.qcloud.cos.ClientConfig;
import com.qcloud.cos.auth.BasicCOSCredentials;
import com.qcloud.cos.auth.BasicSessionCredentials;
import com.qcloud.cos.auth.COSCredentials;
import com.qcloud.cos.auth.COSCredentialsProvider;
import com.qcloud.cos.auth.COSStaticCredentialsProvider;
import com.qcloud.cos.exception.CosClientException;
import com.qcloud.cos.http.HttpProtocol;
import com.qcloud.cos.model.COSObject;
import com.qcloud.cos.model.ObjectMetadata;
import com.qcloud.cos.region.Region;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** 云托管托管桶无静态密钥，走云托管内网临时凭证（COS_AUTH_URL=/_/cos/getauth）； */
@Service
public class FileStorageService {

    private static final Logger log = LoggerFactory.getLogger(FileStorageService.class);
    /** 临时凭证提前 5 分钟刷新，避免临界过期 */
    private static final long EXPIRY_SLACK_SECONDS = 300;
    /** 在线读取上限：限制单请求内存与带宽占用 */
    public static final long MAX_STREAM_BYTES = 20L * 1024 * 1024;
    private static final int STREAM_BUFFER_BYTES = 8192;

    private final AppProperties props;
    private final AppFileMapper fileMapper;
    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;
    private final FileAccessTokenService fileToken;
    private volatile COSClient cosClient;

    public FileStorageService(AppProperties props, AppFileMapper fileMapper,
                              RestTemplate restTemplate, ObjectMapper objectMapper,
                              FileAccessTokenService fileToken) {
        this.props = props;
        this.fileMapper = fileMapper;
        this.restTemplate = restTemplate;
        this.objectMapper = objectMapper;
        this.fileToken = fileToken;
    }

    @PostConstruct
    public void init() {
        if (props.cosConfigured()) {
            ClientConfig cfg = new ClientConfig(new Region(props.getCosRegion()));
            cfg.setHttpProtocol(HttpProtocol.https);
            if (props.cosStaticCredentialConfigured()) {
                COSCredentials cred = new BasicCOSCredentials(props.getCosSecretId(), props.getCosSecretKey());
                cosClient = new COSClient(new COSStaticCredentialsProvider(cred), cfg);
                log.info("文件存储: 腾讯云 COS（bucket={}, region={}，静态密钥）",
                        props.getCosBucket(), props.getCosRegion());
            } else {
                cosClient = new COSClient(new WxCloudRunSessionCredentialsProvider(), cfg);
                log.info("文件存储: 腾讯云 COS（bucket={}, region={}，云托管内网临时凭证）",
                        props.getCosBucket(), props.getCosRegion());
            }
        } else {
            log.warn("文件存储: 本地磁盘（{}）——容器重建/重新部署后本地文件将丢失，云端必须配置 COS_* 才能持久化照片与签名", props.getFileStorageDir());
        }
    }

    @PreDestroy
    public void shutdown() {
        if (cosClient != null) {
            cosClient.shutdown();
        }
    }

    /** 普通附件（照片/合同/凭证）业务上限；Spring multipart 20MB 仅作框架兜底。 */
    public static final long MAX_UPLOAD_BYTES = 10L * 1024 * 1024;

    /** 上传并落库，返回 { fileId, url }（前端 uploadImage 契约） */
    public AppFile store(MultipartFile file, String schemeHost) throws IOException {
        if (file.getSize() > MAX_UPLOAD_BYTES) {
            throw new BizException(422, "文件不得超过 10MB");
        }
        return storeBytes(file.getBytes(), file.getOriginalFilename(), file.getContentType(), schemeHost);
    }

    public AppFile storeBytes(byte[] bytes, String originalFilename, String contentType, String schemeHost) {
        if (bytes != null && bytes.length > MAX_UPLOAD_BYTES) {
            throw new BizException(422, "文件不得超过 10MB");
        }
        String declaredExt = ALLOWED_CONTENT_TYPES.get(contentType);
        String ext = extOf(originalFilename).toLowerCase();
        if (declaredExt == null || !ALLOWED_EXTS.contains(ext)) {
            throw new BizException(422, "不支持的文件类型（仅允许 jpg/png/webp/pdf）");
        }
        String id = Ids.next("file");
        String objectKey = LocalDate.now(TimeUtil.ZONE) + "/" + id + ext;
        // 托管桶默认私有读，COS 直链外部无法访问
        if (cosClient != null) {
            // 持久化源：上传 COS（失败抛出——本地缓存会随容器重建丢失，COS 是唯一持久化源）
            ObjectMetadata meta = new ObjectMetadata();
            meta.setContentLength(bytes.length);
            meta.setContentType(contentType);
            cosClient.putObject(props.getCosBucket(), objectKey,
                    new java.io.ByteArrayInputStream(bytes), meta);
            // 写穿缓存：本地磁盘兜底，读取路径优先命中本地、免 COS 下行流量费（best-effort）
            try {
                cacheLocal(objectKey, bytes);
            } catch (IOException e) {
                log.warn("本地缓存写入失败（不影响上传）: id={}, {}", id, e.getMessage());
            }
        } else {
            // 本地磁盘是唯一存储（失败必须抛出，否则文件丢失）
            try {
                cacheLocal(objectKey, bytes);
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }
        String base = resolveBase(schemeHost);
        String url = (base == null ? "" : base) + "/files/" + id;
        AppFile f = new AppFile();
        f.id = id;
        f.objectKey = objectKey;
        f.url = url;
        f.contentType = contentType;
        f.sizeBytes = (long) bytes.length;
        f.createdAt = TimeUtil.now();
        f.retentionUntil = f.createdAt.plusYears(Math.max(1, props.getFileRetentionYears()));
        fileMapper.insert(f);
        // 数据库只存不带签名的稳定地址；返回给客户端的是带时效签名的可读 URL
        f.url = signedUrl(f.url, id);
        return f;
    }

    /** 本地落盘路径：按 objectKey 计算（COS 模式为写穿缓存、本地模式为唯一存储） */
    public Path localPath(AppFile f) {
        return Paths.get(props.getFileStorageDir(), f.objectKey.replace('/', '_'))
                .toAbsolutePath();
    }

    /** 并发归档落败方清理自己刚存的文件：COS 对象 + 本地缓存 + file_record 行逐步 best-effort，任何一步失败仅 warn（不抛） */
    public void deleteFile(String fileId) {
        if (fileId == null || fileId.isBlank()) {
            return;
        }
        AppFile f = fileMapper.selectById(fileId);
        if (f == null) {
            return;
        }
        if (cosClient != null) {
            try {
                cosClient.deleteObject(props.getCosBucket(), f.objectKey);
            } catch (Exception e) {
                log.warn("COS 对象删除失败: id={}, {}", f.id, e.getMessage());
            }
        }
        try {
            Files.deleteIfExists(localPath(f));
        } catch (IOException e) {
            log.warn("本地缓存删除失败: id={}, {}", f.id, e.getMessage());
        }
        try {
            fileMapper.deleteById(fileId);
        } catch (Exception e) {
            log.warn("文件记录删除失败: id={}, {}", f.id, e.getMessage());
        }
    }

    private String resolveBase(String schemeHost) {
        String configured = props.getPublicBaseUrl();
        return configured != null && !configured.isEmpty() ? configured : schemeHost;
    }

    /** 对外公共基地址（未配置返回空串，调用方自行回退）。 */
    public String publicBaseUrl() {
        String configured = props.getPublicBaseUrl();
        return configured == null ? "" : configured.trim();
    }

    /** 缓存未命中再经内网凭证流式拉取 COS并写回本地缓存（write-back），供后续读取直连本地。 */
    public byte[] readBytes(AppFile f) {
        try {
            Path local = localPath(f);
            if (Files.exists(local)) {
                return Files.readAllBytes(local);
            }
        } catch (IOException e) {
            log.warn("本地缓存读取失败: id={}, {}", f.id, e.getMessage());
        }
        if (cosClient != null) {
            byte[] data;
            try (var obj = cosClient.getObject(props.getCosBucket(), f.objectKey);
                 var in = obj.getObjectContent();
                 var out = new java.io.ByteArrayOutputStream()) {
                in.transferTo(out);
                data = out.toByteArray();
            } catch (Exception e) {
                log.warn("COS 文件拉取失败: id={}, {}", f.id, e.getMessage());
                return null;
            }
            // 命中 COS 后写回本地缓存，后续读取免 COS 下行流量费（best-effort）
            try {
                cacheLocal(f.objectKey, data);
            } catch (IOException e) {
                log.warn("本地缓存写回失败: id={}, {}", f.id, e.getMessage());
            }
            return data;
        }
        return null;
    }

    /** 文件是否可取：本地缓存优先，COS 模式再查对象存在性。 */
    public boolean exists(AppFile f) {
        if (Files.exists(localPath(f))) {
            return true;
        }
        if (cosClient == null) {
            return false;
        }
        try {
            return cosClient.doesObjectExist(props.getCosBucket(), f.objectKey);
        } catch (Exception e) {
            log.warn("COS 文件存在性检查失败: id={}, {}", f.id, e.getMessage());
            return false;
        }
    }

    /** 流式输出到响应：本地缓存直接读文件；COS 未命中边拉取边写响应与本地缓存，不整文件驻留内存。 */
    public void streamTo(AppFile f, OutputStream out) throws IOException {
        Path local = localPath(f);
        if (Files.exists(local)) {
            try (InputStream in = Files.newInputStream(local)) {
                copyCapped(in, out, f.id);
            }
            return;
        }
        if (cosClient == null) {
            throw new IOException("文件不存在: " + f.id);
        }
        Path dir = Paths.get(props.getFileStorageDir());
        Files.createDirectories(dir);
        Path cache = Files.createTempFile(dir, f.objectKey.replace('/', '_') + ".", ".part");
        COSObject obj = null;
        try {
            // getObject 必须在 try 内：COS 抖动/凭证失效/对象不存在时抛异常，也要清理刚创建的 .part 缓存文件
            obj = cosClient.getObject(props.getCosBucket(), f.objectKey);
            try (InputStream in = obj.getObjectContent();
                 OutputStream cacheOut = Files.newOutputStream(cache)) {
                byte[] buf = new byte[STREAM_BUFFER_BYTES];
                long total = 0;
                int n;
                while ((n = in.read(buf)) != -1) {
                    total += n;
                    if (total > MAX_STREAM_BYTES) {
                        throw new IOException("文件过大，暂不支持在线读取: " + f.id);
                    }
                    out.write(buf, 0, n);
                    cacheOut.write(buf, 0, n);
                }
            }
        } catch (IOException | RuntimeException e) {
            Files.deleteIfExists(cache);
            throw e;
        } finally {
            if (obj != null) {
                try {
                    obj.close();
                } catch (Exception e) {
                    log.warn("COS 对象流关闭失败: id={}, {}", f.id, e.getMessage());
                }
            }
        }
        try {
            Files.move(cache, local, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            Files.deleteIfExists(cache);
            log.warn("本地缓存写回失败（不影响本次读取）: id={}, {}", f.id, e.getMessage());
        }
    }

    private void copyCapped(InputStream in, OutputStream out, String fileId) throws IOException {
        byte[] buf = new byte[STREAM_BUFFER_BYTES];
        long total = 0;
        int n;
        while ((n = in.read(buf)) != -1) {
            total += n;
            if (total > MAX_STREAM_BYTES) {
                throw new IOException("文件过大，暂不支持在线读取: " + fileId);
            }
            out.write(buf, 0, n);
        }
    }

    /** 写本地缓存（COS 模式为 write-through/write-back 缓存，本地模式为唯一存储） */
    private void cacheLocal(String objectKey, byte[] bytes) throws IOException {
        Path dir = Paths.get(props.getFileStorageDir());
        Files.createDirectories(dir);
        Path target = dir.resolve(objectKey.replace('/', '_'));
        Files.write(target, bytes);
    }

    /** fileId → 可访问 URL（本地 /files/{id} 带访问签名）； */
    public String urlOf(String fileIdOrUrl) {
        if (fileIdOrUrl == null || fileIdOrUrl.isBlank()) {
            return "";
        }
        if (fileIdOrUrl.startsWith("http://") || fileIdOrUrl.startsWith("https://")) {
            return resolveStoredUrl(fileIdOrUrl);
        }
        AppFile f = fileMapper.selectById(fileIdOrUrl);
        return f == null || f.url == null ? "" : signedUrl(f.url, f.id);
    }

    /** 读路径重签：库里存的是不带签名的稳定 URL（或历史无签名 URL），每次返回给客户端前补上新鲜签名，避免归档链接 1 小时后全部失效。 */
    public String resolveStoredUrl(String url) {
        if (url == null || url.isBlank()) {
            return "";
        }
        String fileId = fileIdFromUrl(url);
        if (fileId == null) {
            return url;
        }
        int idx = url.indexOf("/files/");
        return signedUrl(url.substring(0, idx) + "/files/" + fileId, fileId);
    }

    /** 服务端内部按 URL 回源（PDF 抓图等）时必须先剥离 query，否则会把 "id?s=..." 当成主键。 */
    public static String fileIdFromUrl(String url) {
        if (url == null) {
            return null;
        }
        int idx = url.indexOf("/files/");
        if (idx < 0) {
            return null;
        }
        String tail = url.substring(idx + "/files/".length());
        int cut = tail.length();
        for (char c : new char[]{'?', '#', '/'}) {
            int p = tail.indexOf(c);
            if (p >= 0 && p < cut) {
                cut = p;
            }
        }
        String fileId = tail.substring(0, cut);
        return fileId.isEmpty() ? null : fileId;
    }

    /** 去掉旧 query/fragment 后追加签名，避免重复 s= 或签名被旧参数干扰 */
    private String signedUrl(String baseUrl, String fileId) {
        String base = baseUrl == null ? "" : baseUrl;
        int cut = base.length();
        int q = base.indexOf('?');
        if (q >= 0 && q < cut) {
            cut = q;
        }
        int h = base.indexOf('#');
        if (h >= 0 && h < cut) {
            cut = h;
        }
        base = base.substring(0, cut);
        String sep = base.contains("?") ? "&" : "?";
        return base + sep + "s=" + fileToken.sign(fileId);
    }

    public Map<String, Object> stsDirective(String rawDir, int rawMaxAge, String schemeHost) {
        String dir = sanitizeDir(rawDir);
        int maxAge = Math.max(60, Math.min(7200, rawMaxAge <= 0 ? 1800 : rawMaxAge));
        boolean cos = props.cosConfigured();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("mode", cos ? "COS" : "LOCAL");
        m.put("dir", dir);
        m.put("maxAge", maxAge);
        m.put("uploadUrl", resolveBase(schemeHost) + "/files/upload");
        if (cos) {
            m.put("bucket", props.getCosBucket());
            m.put("region", props.getCosRegion());
            // 云托管托管桶：内网临时凭证地址（后端代理上传用）；自建桶静态密钥则留空并提示接入 STS/CAM
            m.put("authUrl", props.cosStaticCredentialConfigured() ? "" : props.getCosAuthUrl());
            m.put("allowPrefix", props.getCosBucket() + "/" + dir);
        } else {
            m.put("bucket", "");
            m.put("region", "");
            m.put("authUrl", "");
            m.put("allowPrefix", "");
        }
        m.put("stsNote", cos && props.cosStaticCredentialConfigured()
                ? "自建 COS 桶：临时凭证直传需云端 CAM 角色 + cos-sts SDK，未接入前走后端 /files/upload 代理上传"
                : "当前走后端 /files/upload 代理上传；STS 直传为云端部署项（docs/04 A.6）");
        return m;
    }

    /** 上传目录消毒：去首斜杠、反斜杠归一、先查路径穿越、仅保留 [A-Za-z0-9/_-] */
    public static String sanitizeDir(String raw) {
        String d = raw == null || raw.isBlank()
                ? "checkin/" + LocalDate.now(TimeUtil.ZONE).toString().replace("-", "") + "/"
                : raw.trim();
        d = d.replace('\\', '/');
        while (d.startsWith("/")) {
            d = d.substring(1);
        }
        // 先按归一化原文判穿越（若先过滤会把 "." 删掉导致漏判）
        if (d.isEmpty() || "..".equals(d) || d.startsWith("../") || d.contains("/../") || d.endsWith("/..")) {
            return "checkin/";
        }
        d = d.replaceAll("[^A-Za-z0-9/_-]", "");
        if (d.isEmpty()) {
            d = "checkin/";
        }
        if (!d.endsWith("/")) {
            d = d + "/";
        }
        return d;
    }

    private static String extOf(String name) {
        if (name == null) {
            return "";
        }
        int dot = name.lastIndexOf('.');
        return dot > -1 ? name.substring(dot) : "";
    }

    /** 上传白名单：contentType → 规范扩展名；扩展名额外放宽 .jpeg 等价写法 */
    private static final Map<String, String> ALLOWED_CONTENT_TYPES = Map.of(
            "image/jpeg", ".jpg",
            "image/png", ".png",
            "image/webp", ".webp",
            "application/pdf", ".pdf");
    private static final Set<String> ALLOWED_EXTS = Set.of(".jpg", ".jpeg", ".png", ".webp", ".pdf");

    /** 云托管内网临时凭证提供器：GET /cos/getauth 换取临时密钥，缓存至过期前 5 分钟。 */
    private final class WxCloudRunSessionCredentialsProvider implements COSCredentialsProvider {

        private volatile BasicSessionCredentials cached;
        private volatile long refreshAtMillis;

        @Override
        public COSCredentials getCredentials() {
            if (cached != null && System.currentTimeMillis() < refreshAtMillis) {
                return cached;
            }
            synchronized (this) {
                if (cached == null || System.currentTimeMillis() >= refreshAtMillis) {
                    fetchAndCache();
                }
                return cached;
            }
        }

        private void fetchAndCache() {
            try {
                String body = restTemplate.getForObject(props.getCosAuthUrl(), String.class);
                JsonNode n = objectMapper.readTree(body == null ? "{}" : body);
                long expiredSeconds = n.path("ExpiredTime").asLong(System.currentTimeMillis() / 1000 + 1800);
                cached = new BasicSessionCredentials(
                        n.path("TmpSecretId").asText(),
                        n.path("TmpSecretKey").asText(),
                        n.path("Token").asText());
                refreshAtMillis = Math.max(System.currentTimeMillis(),
                        (expiredSeconds - EXPIRY_SLACK_SECONDS) * 1000);
            } catch (Exception e) {
                throw new IllegalStateException("获取云托管对象存储临时凭证失败（仅云托管容器内可用）: " + e.getMessage(), e);
            }
        }

        @Override
        public void refresh() {
            synchronized (this) {
                cached = null;
                refreshAtMillis = 0;
            }
        }
    }
}
