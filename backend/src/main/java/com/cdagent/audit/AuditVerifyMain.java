package com.cdagent.audit;

import com.cdagent.CdAgentApplication;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;

import java.util.UUID;

/**
 * 审计链校验 CLI：参数为租户 UUID（缺省为租户 A）。
 * 输出 valid / checked / firstBrokenAuditId。
 */
public final class AuditVerifyMain {

    private AuditVerifyMain() {
    }

    public static void main(String[] args) {
        SpringApplication application = new SpringApplication(CdAgentApplication.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        try (ConfigurableApplicationContext context = application.run(args)) {
            UUID tenantId = UUID.fromString(
                args.length > 0 ? args[0] : "11111111-1111-1111-1111-111111111111");
            AuditChainVerifier.VerifyResult result = context.getBean(AuditChainVerifier.class).verify(tenantId);
            System.out.println("valid=" + result.valid()
                + " checked=" + result.checked()
                + " firstBrokenAuditId=" + result.firstBrokenAuditId());
            if (!result.valid()) {
                System.exit(2);
            }
        }
    }
}
