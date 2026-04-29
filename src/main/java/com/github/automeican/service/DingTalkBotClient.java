package com.github.automeican.service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.github.automeican.config.MeicanReminderProperties;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestTemplate;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class DingTalkBotClient {

    private final RestTemplate restTemplate;
    private final MeicanReminderProperties reminderProperties;

    public void sendMarkdown(String title, String text) {
        if (!StringUtils.hasText(reminderProperties.getWebhook())) {
            throw new IllegalArgumentException("钉钉 webhook 未配置");
        }
        String webhook = buildSignedWebhook(
                reminderProperties.getWebhook(),
                reminderProperties.getSecret(),
                System.currentTimeMillis()
        );

        Map<String, Object> body = new HashMap<>();
        body.put("msgtype", "markdown");
        body.put("markdown", Map.of(
                "title", title,
                "text", text
        ));
        body.put("at", Map.of(
                "atMobiles", normalizedAtMobiles(),
                "isAtAll", reminderProperties.isAtAll()
        ));

        ResponseEntity<String> response = restTemplate.postForEntity(URI.create(webhook), body, String.class);
        if (!response.getStatusCode().is2xxSuccessful()) {
            throw new RuntimeException("发送钉钉提醒失败：" + response);
        }
        String responseBody = response.getBody();
        if (StringUtils.hasText(responseBody)) {
            JSONObject json = JSON.parseObject(responseBody);
            Integer errcode = json.getInteger("errcode");
            if (errcode != null && errcode != 0) {
                throw new RuntimeException("发送钉钉提醒失败：" + responseBody);
            }
        }
        log.info("发送钉钉提醒成功");
    }

    static String buildSignedWebhook(String webhook, String secret, long timestamp) {
        if (!StringUtils.hasText(secret)) {
            return webhook;
        }
        String sign = sign(timestamp, secret);
        String separator = webhook.contains("?") ? "&" : "?";
        return webhook + separator + "timestamp=" + timestamp + "&sign=" + sign;
    }

    @SneakyThrows
    private static String sign(long timestamp, String secret) {
        String stringToSign = timestamp + "\n" + secret;
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] signData = mac.doFinal(stringToSign.getBytes(StandardCharsets.UTF_8));
        String base64 = Base64.getEncoder().encodeToString(signData);
        return URLEncoder.encode(base64, StandardCharsets.UTF_8);
    }

    private List<String> normalizedAtMobiles() {
        return Optional.ofNullable(reminderProperties.getAtMobiles()).orElse(List.of()).stream()
                .filter(StringUtils::hasText)
                .map(String::trim)
                .toList();
    }
}
