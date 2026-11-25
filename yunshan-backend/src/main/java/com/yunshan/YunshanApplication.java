package com.yunshan;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 云膳外卖后端启动类（三端共用单体）。
 */
@SpringBootApplication
@EnableScheduling
@MapperScan("com.yunshan.**.mapper")
public class YunshanApplication {

    public static void main(String[] args) {
        SpringApplication.run(YunshanApplication.class, args);
    }
}
