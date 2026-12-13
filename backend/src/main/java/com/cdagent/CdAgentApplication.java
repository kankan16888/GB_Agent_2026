package com.cdagent;

import com.cdagent.config.AppProperties;
import com.cdagent.config.AppPropertiesValidator;
import com.cdagent.config.BootstrapProperties;
import com.cdagent.guard.QueryGuardProperties;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

import java.util.List;

@SpringBootApplication
@EnableConfigurationProperties({AppProperties.class, BootstrapProperties.class, QueryGuardProperties.class})
public class CdAgentApplication {

    public static void main(String[] args) {
        SpringApplication.run(CdAgentApplication.class, args);
    }

    @Bean
    ApplicationRunner validateAppProperties(AppProperties props) {
        return args -> {
            List<String> violations = AppPropertiesValidator.validate(props);
            if (!violations.isEmpty()) {
                throw new IllegalStateException("Invalid CDAgent configuration:\n - "
                    + String.join("\n - ", violations));
            }
        };
    }
}
