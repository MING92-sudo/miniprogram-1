package com.cqwlw.maintenance.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** 生产 profile 启动门禁：对外基地址/数据库口令为空、或误开演示种子时 fail-closed。 */
@Component
@Profile("prod")
public class ProdConfigGuard implements ApplicationRunner {

    private final String publicBaseUrl;
    private final String dbPassword;
    private final boolean seedDemoData;

    public ProdConfigGuard(@Value("${app.public-base-url:}") String publicBaseUrl,
                           @Value("${spring.datasource.password:}") String dbPassword,
                           @Value("${app.seed-demo-data:false}") boolean seedDemoData) {
        this.publicBaseUrl = publicBaseUrl;
        this.dbPassword = dbPassword;
        this.seedDemoData = seedDemoData;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (publicBaseUrl == null || publicBaseUrl.isBlank()) {
            throw new IllegalStateException("生产必须配置 APP_PUBLIC_BASE_URL（文件 URL/H5 签署链接基址）");
        }
        if (dbPassword == null || dbPassword.isBlank()) {
            throw new IllegalStateException("生产必须配置 DB_PASSWORD");
        }
        if (seedDemoData) {
            throw new IllegalStateException("生产禁止 SEED_DEMO_DATA=true（会写入 123456 演示账号）");
        }
    }
}
