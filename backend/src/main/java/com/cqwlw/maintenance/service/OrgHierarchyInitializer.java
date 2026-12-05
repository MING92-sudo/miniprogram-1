package com.cqwlw.maintenance.service;

import com.cqwlw.maintenance.entity.SysOrg;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** 启动时修复“先有部门、后有公司”的历史组织层级；公司不存在时无副作用。 */
@Component
@Order(2)
public class OrgHierarchyInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(OrgHierarchyInitializer.class);

    private final AdminArchiveService archiveService;

    public OrgHierarchyInitializer(AdminArchiveService archiveService) {
        this.archiveService = archiveService;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            SysOrg company = archiveService.ensureCompanyOrgHierarchy();
            if (company != null) {
                log.info("组织层级校验完成: 公司节点 {}", company.id);
            }
        } catch (RuntimeException e) {
            log.warn("组织层级校验失败（不阻断启动）: {}", e.getMessage());
        }
    }
}
