package com.github.automeican;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@EnableScheduling
@SpringBootApplication
public class AutoMeicanApplication {

    public static void main(String[] args) {
        SpringApplication.run(AutoMeicanApplication.class, args);
    }

}
