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
    private String appKey;
    private String appSecret;
    private String openConversationId;
    private String openConversationIdFile = "data/dingtalk_group_conversation_id";
    private String robotCode;
    private String coolAppCode;
    private String cron;
    private String zone = "Asia/Shanghai";
    private String account;
    private String title = "美餐订餐提醒";
    private String text = "今天是 {date}，记得订餐。可以在钉钉机器人里问：今天有什么吃的 / 帮我订 XX";
    private List<String> texts = new ArrayList<>();
    private boolean aiEnabled = true;
    private String aiModel = "deepseek-chat";
    private boolean atAll;
    private List<String> atMobiles = new ArrayList<>();
    private boolean includeDishes;
    private int maxDishes = 8;
}
