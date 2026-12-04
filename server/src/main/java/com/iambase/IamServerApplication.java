package com.iambase;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class IamServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(IamServerApplication.class, args);
    }
}
