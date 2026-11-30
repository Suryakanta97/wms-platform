package com.wms.inbound;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.mongodb.config.EnableMongoAuditing;

@SpringBootApplication(scanBasePackages = {"com.wms.inbound", "com.wms.common"})
@EnableMongoAuditing
public class InboundServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(InboundServiceApplication.class, args);
    }
}
