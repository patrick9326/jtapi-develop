package com.example.jtapi_develop;  

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling; // 引入
import org.springframework.scheduling.annotation.EnableAsync;

@EnableScheduling 
@EnableAsync // 啟用非同步功能
@SpringBootApplication
public class DemoApplication {
    public static void main(String[] args) {
        SpringApplication.run(DemoApplication.class, args);
    }
}
