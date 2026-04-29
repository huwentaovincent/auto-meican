package com.github.automeican.service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.github.automeican.config.MeicanReminderProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestTemplate;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class DingTalkBotClient {

    private static final URI ACCESS_TOKEN_URI = URI.create("https://api.dingtalk.com/v1.0/oauth2/accessToken");
    private static final URI GROUP_MESSAGE_URI = URI.create("https://api.dingtalk.com/v1.0/robot/groupMessages/send");

    private final RestTemplate restTemplate;
    private final MeicanReminderProperties reminderProperties;

    public void sendMarkdown(String title, String text) {
        String accessToken = getAccessToken();
        HttpHeaders headers = new HttpHeaders();
        headers.set("x-acs-dingtalk-access-token", accessToken);

        ResponseEntity<String> response = restTemplate.postForEntity(
                GROUP_MESSAGE_URI,
                new HttpEntity<>(buildGroupMessageBody(title, text), headers),
                String.class
        );
        if (!response.getStatusCode().is2xxSuccessful()) {
            throw new RuntimeException("发送钉钉提醒失败：" + response);
        }
        String responseBody = response.getBody();
        if (StringUtils.hasText(responseBody)) {
            JSONObject json = JSON.parseObject(responseBody);
            if (json.containsKey("code")) {
                throw new RuntimeException("发送钉钉提醒失败：" + responseBody);
            }
        }
        log.info("发送钉钉提醒成功");
    }

    private String getAccessToken() {
        requireText(reminderProperties.getAppKey(), "钉钉应用 AppKey 未配置");
        requireText(reminderProperties.getAppSecret(), "钉钉应用 AppSecret 未配置");

        ResponseEntity<String> response = restTemplate.postForEntity(
                ACCESS_TOKEN_URI,
                Map.of(
                        "appKey", reminderProperties.getAppKey(),
                        "appSecret", reminderProperties.getAppSecret()
                ),
                String.class
        );
        if (!response.getStatusCode().is2xxSuccessful()) {
            throw new RuntimeException("获取钉钉 accessToken 失败：" + response);
        }
        JSONObject json = JSON.parseObject(response.getBody());
        String accessToken = json.getString("accessToken");
        if (!StringUtils.hasText(accessToken)) {
            throw new RuntimeException("获取钉钉 accessToken 失败：" + response.getBody());
        }
        return accessToken;
    }

    Map<String, Object> buildGroupMessageBody(String title, String text) {
        String openConversationId = resolveOpenConversationId();
        requireText(reminderProperties.getRobotCode(), "钉钉 robotCode 未配置");

        Map<String, Object> body = new HashMap<>();
        body.put("msgKey", "sampleText");
        body.put("msgParam", buildTextMsgParam(title, text));
        body.put("openConversationId", openConversationId);
        body.put("robotCode", reminderProperties.getRobotCode());
        if (StringUtils.hasText(reminderProperties.getCoolAppCode())) {
            body.put("coolAppCode", reminderProperties.getCoolAppCode());
        }
        return body;
    }

    static String buildTextMsgParam(String title, String text) {
        String content = StringUtils.hasText(title) ? title + "\n\n" + text : text;
        return JSON.toJSONString(Map.of("content", content));
    }

    private String resolveOpenConversationId() {
        if (StringUtils.hasText(reminderProperties.getOpenConversationId())) {
            return reminderProperties.getOpenConversationId();
        }
        String file = reminderProperties.getOpenConversationIdFile();
        if (StringUtils.hasText(file)) {
            try {
                String conversationId = Files.readString(Path.of(file)).trim();
                if (StringUtils.hasText(conversationId)) {
                    return conversationId;
                }
            } catch (Exception exc) {
                log.warn("读取钉钉群 openConversationId 文件失败：{}", file, exc);
            }
        }
        throw new IllegalArgumentException("钉钉群 openConversationId 未配置，且未从群消息自动记录到 " + file);
    }

    private static void requireText(String value, String message) {
        if (!StringUtils.hasText(value)) {
            throw new IllegalArgumentException(message);
        }
    }
}
