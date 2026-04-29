package com.github.automeican.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MeicanBindingSessionServiceTests {

    @Test
    void createDingTalkSessionReusesActiveSessionForSameUser() {
        MeicanBindingSessionService service = new MeicanBindingSessionService(10);

        var first = service.createDingTalkSession(" ding-user ");
        var second = service.createDingTalkSession("ding-user");

        assertThat(second.getToken()).isEqualTo(first.getToken());
        assertThat(second.getExternalUserId()).isEqualTo("ding-user");
    }

    @Test
    void consumeValidRemovesToken() {
        MeicanBindingSessionService service = new MeicanBindingSessionService(10);
        var session = service.createDingTalkSession("ding-user");

        assertThat(service.consumeValid(session.getToken())).isPresent();
        assertThat(service.consumeValid(session.getToken())).isEmpty();
        assertThat(service.findValid(session.getToken())).isEmpty();
    }
}
