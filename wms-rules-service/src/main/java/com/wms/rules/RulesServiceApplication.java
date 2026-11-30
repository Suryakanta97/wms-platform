package com.wms.rules;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.mongodb.config.EnableMongoAuditing;

@SpringBootApplication(scanBasePackages = {"com.wms.rules", "com.wms.common"})
@EnableMongoAuditing
public class RulesServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(RulesServiceApplication.class, args);
    }
}
