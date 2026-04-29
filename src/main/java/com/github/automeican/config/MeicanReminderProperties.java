package com.github.automeican.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.util.ArrayList;
import java.util.List;

@Data
@Configuration
@ConfigurationProperties(prefix = "meican.reminder", ignoreInvalidFields = true)
public class MeicanReminderProperties {
    private boolean enabled;
    private String webhook;
    private String secret;
    private String cron;
    private String zone = "Asia/Shanghai";
    private String account;
    private String title = "美餐订餐提醒";
    private String text = "今天是 {date}，记得订餐。可以在 Dify 里问：今天有什么吃的 / 帮我订 XX";
    private boolean atAll;
    private List<String> atMobiles = new ArrayList<>();
    private boolean includeDishes;
    private int maxDishes = 8;
}
