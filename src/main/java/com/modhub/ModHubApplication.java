package com.modhub;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class ModHubApplication {

    public static void main(String[] args) {
        SpringApplication.run(ModHubApplication.class, args);
    }
}
