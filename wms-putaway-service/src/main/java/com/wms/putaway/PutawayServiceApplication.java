package com.wms.putaway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.mongodb.config.EnableMongoAuditing;

@SpringBootApplication(scanBasePackages = {"com.wms.putaway", "com.wms.common"})
@EnableMongoAuditing
public class PutawayServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(PutawayServiceApplication.class, args);
    }
}
