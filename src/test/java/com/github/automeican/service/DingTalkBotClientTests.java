package com.github.automeican.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DingTalkBotClientTests {

    @Test
    void buildTextMsgParamContainsTitleAndText() {
        String msgParam = DingTalkBotClient.buildTextMsgParam("美餐订餐提醒", "今天记得订餐");

        assertThat(msgParam).contains("\"content\"");
        assertThat(msgParam).contains("美餐订餐提醒");
        assertThat(msgParam).contains("今天记得订餐");
    }

    @Test
    void buildTextMsgParamAllowsEmptyTitle() {
        String msgParam = DingTalkBotClient.buildTextMsgParam("", "今天记得订餐");

        assertThat(msgParam).contains("今天记得订餐");
    }
}
