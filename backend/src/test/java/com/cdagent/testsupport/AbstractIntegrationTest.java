package com.cdagent.testsupport;

import com.cdagent.db.PostgresTestSupport;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeAll;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import javax.sql.DataSource;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 集成测试基类：使用真实 PostgreSQL（原生或 Testcontainers），关闭 Flyway（迁移已由支撑类完成）。
 */
@SpringBootTest(properties = {
    "spring.flyway.enabled=false",
    "cdagent.db.url=jdbc:postgresql://localhost:55432/cdagent",
    "cdagent.db.username=cdagent_app",
    "cdagent.db.password=test-only",
    "cdagent.db.migrator-username=cdagent_migrator",
    "cdagent.db.migrator-password=test-only",
    "cdagent.session.secret=0123456789abcdef0123456789abcdef",
    "cdagent.scope.signing-key=0123456789abcdef0123456789abcdef",
    "cdagent.audit.signing-key=0123456789abcdef0123456789abcdef",
    "cdagent.erp.secret-key=0123456789abcdef0123456789abcdef",
    "cdagent.erp.allowed-hosts=localhost",
    "cdagent.bootstrap.enabled=false"
})
@AutoConfigureMockMvc
@Import(AbstractIntegrationTest.TestDataSourceConfig.class)
public abstract class AbstractIntegrationTest {

    @BeforeAll
    static void seedFixtures() {
        AuthFixtures.seed();
    }

    protected static Cookie loginCookie(MockMvc mvc, String tenantCode, String username, String password)
        throws Exception {
        String body = """
            {"tenantCode":"%s","username":"%s","password":"%s"}
            """.formatted(tenantCode, username, password);
        MvcResult result = mvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isOk())
            .andReturn();
        Cookie[] cookies = result.getResponse().getCookies();
        assertNotEquals(0, cookies.length, "login must set a session cookie");
        return cookies[0];
    }

    @TestConfiguration
    public static class TestDataSourceConfig {

        @Bean
        @Primary
        public DataSource dataSource() {
            return PostgresTestSupport.dataSource();
        }
    }
}
