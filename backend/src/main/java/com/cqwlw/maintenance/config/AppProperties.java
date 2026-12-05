package com.cqwlw.maintenance.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** 自建应用配置（环境变量注入，禁止真实凭证入库，AGENTS §2）。 */
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    private String jwtSecret;
    private int jwtExpireHours = 72;
    /** 微信小程序凭证：code 换 openid（jscode2session）用，只允许环境变量注入（AGENTS §2.1）。 */
    private String wxAppid;
    private String wxAppsecret;
    /** 云出口网关自签证书 SHA-256 白名单（逗号分隔）；默认空=严格 PKIX。 */
    private String wxGatewayTrustedSha256;
    /** 云托管出口证书随 Pod 变化时，允许仅按 CN=api.weixin.qq.com 自签信任（默认关闭）。 */
    private boolean wxGatewayTrustSelfSigned = false;
    private boolean seedDemoData = false; // C5：默认不播种，与 yml 默认一致
    /** 作业时长下限（分钟，签到→签退）；默认 30，测试可临时调小（APP_WORK_DURATION_MINUTES） */
    private int workDurationMinutes = 30;
    private int checkinThresholdMeters = 200;
    /** 急修 SLA：普通故障默认 240 分钟，困人默认 30 分钟（可用环境变量覆盖）。 */
    private int faultSlaMinutes = 240;
    private int trappedSlaMinutes = 30;
    /** 移交单阶段停留超过 N 天触发提醒；默认 7，按 24 小时防重。 */
    private int handoverRemindDays = 7;
    /** 区域强校验：开启后无区域电梯不自动派单、无区域工单不进池、不可人工指派。 */
    private boolean regionRequired = false;
    /** 操作日志保留天数；到期按批清理，避免 op_log 无限增长。 */
    private int opLogRetentionDays = 180;
    /** 文件保留年限（默认 4 年）；到期只报告，不自动删除。 */
    private int fileRetentionYears = 4;
    private String cosSecretId;
    private String cosSecretKey;
    private String cosRegion;
    private String cosBucket;
    private String cosAuthUrl; // Minor3：默认值只保留 yml 一处
    private String fileStorageDir = "./data/files";
    private String publicBaseUrl;
    /** 仅在可信反代/网关闭塞直连时信任 X-Forwarded-For（默认 false，见 ClientIp）。 */
    private boolean trustForwardedHeaders = false;
    private String lbsAmapKey;
    private String lbsTencentKey;
    private boolean legacyModulesEnabled = false;
    /** 合同收费订阅消息总开关；未配置模板时保持关闭。 */
    private boolean wxSubscribeEnabled = false;
    private String wxSubscribeBillingTemplateId;
    private String wxSubscribeBillingPage = "pkg-client/pages/todo/index";
    private String wxSubscribeMiniprogramState = "formal";

    public boolean cosConfigured() {
        return cosBucket != null && !cosBucket.isEmpty()
                && cosRegion != null && !cosRegion.isEmpty();
    }

    /** 静态密钥仅自建 COS 桶使用；云托管托管桶走内网临时凭证（cosAuthUrl） */
    public boolean cosStaticCredentialConfigured() {
        return cosSecretId != null && !cosSecretId.isEmpty()
                && cosSecretKey != null && !cosSecretKey.isEmpty();
    }

    public String getJwtSecret() {
        return jwtSecret;
    }

    public String getPublicBaseUrl() {
        return publicBaseUrl;
    }

    public void setPublicBaseUrl(String publicBaseUrl) {
        this.publicBaseUrl = publicBaseUrl;
    }

    public boolean isTrustForwardedHeaders() {
        return trustForwardedHeaders;
    }

    public void setTrustForwardedHeaders(boolean trustForwardedHeaders) {
        this.trustForwardedHeaders = trustForwardedHeaders;
    }

    public void setJwtSecret(String jwtSecret) {
        this.jwtSecret = jwtSecret;
    }

    public int getJwtExpireHours() {
        return jwtExpireHours;
    }

    public void setJwtExpireHours(int jwtExpireHours) {
        this.jwtExpireHours = jwtExpireHours;
    }

    public String getWxAppid() {
        return wxAppid;
    }

    public void setWxAppid(String wxAppid) {
        this.wxAppid = wxAppid;
    }

    public String getWxAppsecret() {
        return wxAppsecret;
    }

    public void setWxAppsecret(String wxAppsecret) {
        this.wxAppsecret = wxAppsecret;
    }

    public String getWxGatewayTrustedSha256() {
        return wxGatewayTrustedSha256;
    }

    public void setWxGatewayTrustedSha256(String wxGatewayTrustedSha256) {
        this.wxGatewayTrustedSha256 = wxGatewayTrustedSha256;
    }

    public boolean isWxGatewayTrustSelfSigned() {
        return wxGatewayTrustSelfSigned;
    }

    public void setWxGatewayTrustSelfSigned(boolean wxGatewayTrustSelfSigned) {
        this.wxGatewayTrustSelfSigned = wxGatewayTrustSelfSigned;
    }

    /** jscode2session 是否可用（AppID + AppSecret 均已注入） */
    public boolean wxConfigured() {
        return wxAppid != null && !wxAppid.isEmpty()
                && wxAppsecret != null && !wxAppsecret.isEmpty();
    }

    public boolean isSeedDemoData() {
        return seedDemoData;
    }

    public void setSeedDemoData(boolean seedDemoData) {
        this.seedDemoData = seedDemoData;
    }

    public int getFaultSlaMinutes() {
        return faultSlaMinutes;
    }

    public void setFaultSlaMinutes(int faultSlaMinutes) {
        this.faultSlaMinutes = faultSlaMinutes;
    }

    public int getTrappedSlaMinutes() {
        return trappedSlaMinutes;
    }

    public boolean isRegionRequired() {
        return regionRequired;
    }

    public void setRegionRequired(boolean regionRequired) {
        this.regionRequired = regionRequired;
    }

    public int getFileRetentionYears() {
        return fileRetentionYears;
    }

    public void setFileRetentionYears(int fileRetentionYears) {
        this.fileRetentionYears = fileRetentionYears;
    }

    public int getOpLogRetentionDays() {
        return opLogRetentionDays;
    }

    public void setOpLogRetentionDays(int opLogRetentionDays) {
        this.opLogRetentionDays = opLogRetentionDays;
    }

    public int getHandoverRemindDays() {
        return handoverRemindDays;
    }

    public void setHandoverRemindDays(int handoverRemindDays) {
        this.handoverRemindDays = handoverRemindDays;
    }

    public void setTrappedSlaMinutes(int trappedSlaMinutes) {
        this.trappedSlaMinutes = trappedSlaMinutes;
    }

    public int getWorkDurationMinutes() {
        return workDurationMinutes;
    }

    public int getCheckinThresholdMeters() {
        return checkinThresholdMeters;
    }

    public void setCheckinThresholdMeters(int checkinThresholdMeters) {
        this.checkinThresholdMeters = checkinThresholdMeters;
    }

    public void setWorkDurationMinutes(int workDurationMinutes) {
        this.workDurationMinutes = workDurationMinutes;
    }

    public String getCosSecretId() {
        return cosSecretId;
    }

    public void setCosSecretId(String cosSecretId) {
        this.cosSecretId = cosSecretId;
    }

    public String getCosSecretKey() {
        return cosSecretKey;
    }

    public void setCosSecretKey(String cosSecretKey) {
        this.cosSecretKey = cosSecretKey;
    }

    public String getCosRegion() {
        return cosRegion;
    }

    public void setCosRegion(String cosRegion) {
        this.cosRegion = cosRegion;
    }

    public String getCosBucket() {
        return cosBucket;
    }

    public void setCosBucket(String cosBucket) {
        this.cosBucket = cosBucket;
    }

    public String getCosAuthUrl() {
        return cosAuthUrl;
    }

    public void setCosAuthUrl(String cosAuthUrl) {
        this.cosAuthUrl = cosAuthUrl;
    }

    public String getFileStorageDir() {
        return fileStorageDir;
    }

    public void setFileStorageDir(String fileStorageDir) {
        this.fileStorageDir = fileStorageDir;
    }

    public String getLbsAmapKey() {
        return lbsAmapKey;
    }

    public void setLbsAmapKey(String lbsAmapKey) {
        this.lbsAmapKey = lbsAmapKey;
    }

    public String getLbsTencentKey() {
        return lbsTencentKey;
    }

    public void setLbsTencentKey(String lbsTencentKey) {
        this.lbsTencentKey = lbsTencentKey;
    }

    public boolean isLegacyModulesEnabled() {
        return legacyModulesEnabled;
    }

    public void setLegacyModulesEnabled(boolean legacyModulesEnabled) {
        this.legacyModulesEnabled = legacyModulesEnabled;
    }

    public boolean isWxSubscribeEnabled() {
        return wxSubscribeEnabled;
    }

    public void setWxSubscribeEnabled(boolean wxSubscribeEnabled) {
        this.wxSubscribeEnabled = wxSubscribeEnabled;
    }

    public String getWxSubscribeBillingTemplateId() {
        return wxSubscribeBillingTemplateId;
    }

    public void setWxSubscribeBillingTemplateId(String wxSubscribeBillingTemplateId) {
        this.wxSubscribeBillingTemplateId = wxSubscribeBillingTemplateId;
    }

    public String getWxSubscribeBillingPage() {
        return wxSubscribeBillingPage;
    }

    public void setWxSubscribeBillingPage(String wxSubscribeBillingPage) {
        this.wxSubscribeBillingPage = wxSubscribeBillingPage;
    }

    public String getWxSubscribeMiniprogramState() {
        return wxSubscribeMiniprogramState;
    }

    public void setWxSubscribeMiniprogramState(String wxSubscribeMiniprogramState) {
        this.wxSubscribeMiniprogramState = wxSubscribeMiniprogramState;
    }

    /** 订阅消息可发送：开关打开、模板已配置、AppID/AppSecret 已注入。 */
    public boolean wxSubscribeConfigured() {
        return wxSubscribeEnabled && templateConfigured() && wxConfigured();
    }

    public boolean templateConfigured() {
        return wxSubscribeBillingTemplateId != null && !wxSubscribeBillingTemplateId.isBlank();
    }
}
