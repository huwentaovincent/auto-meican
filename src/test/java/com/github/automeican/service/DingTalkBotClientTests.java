package com.github.automeican.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DingTalkBotClientTests {

    @Test
    void buildSignedWebhookReturnsOriginalWhenSecretMissing() {
        String webhook = "https://oapi.dingtalk.com/robot/send?access_token=abc";

        assertThat(DingTalkBotClient.buildSignedWebhook(webhook, "", 123L)).isEqualTo(webhook);
    }

    @Test
    void buildSignedWebhookAddsTimestampAndSignWhenSecretExists() {
        String webhook = "https://oapi.dingtalk.com/robot/send?access_token=abc";

        String signed = DingTalkBotClient.buildSignedWebhook(webhook, "secret", 123L);

        assertThat(signed).startsWith(webhook + "&timestamp=123&sign=");
        assertThat(signed).doesNotContain("\n");
    }
}
