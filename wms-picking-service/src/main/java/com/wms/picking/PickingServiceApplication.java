package com.wms.picking;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.mongodb.config.EnableMongoAuditing;

@SpringBootApplication(scanBasePackages = {"com.wms.picking", "com.wms.common"})
@EnableMongoAuditing
public class PickingServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(PickingServiceApplication.class, args);
    }
}
