package com.github.automeican.api;

import com.github.automeican.common.HttpReturnEnums;
import com.github.automeican.common.JsonResult;
import com.github.automeican.dao.service.IMeicanUserBindingService;
import com.github.automeican.service.MeicanBindingSessionService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DingTalkAccountRestApiTests {

    @Mock
    private IMeicanUserBindingService meicanUserBindingService;

    @Test
    void getBindingReturnsUnboundWhenMissing() {
        DingTalkAccountRestApi api = api();
        when(meicanUserBindingService.getOne(any())).thenReturn(null);

        JsonResult<DingTalkAccountRestApi.BindingResponse> result = api.getBinding("ding-user");

        assertThat(result.getCode()).isEqualTo(HttpReturnEnums.Success.value());
        assertThat(result.getData().isBound()).isFalse();
        assertThat(result.getData().getAccountName()).isNull();
    }

    @Test
    void createBindingLinkReturnsOneTimeUrl() {
        DingTalkAccountRestApi api = api();

        JsonResult<DingTalkAccountRestApi.BindingLinkResponse> result = api.createBindingLink("ding-user");

        assertThat(result.getCode()).isEqualTo(HttpReturnEnums.Success.value());
        assertThat(result.getData().getExternalUserId()).isEqualTo("ding-user");
        assertThat(result.getData().getBindingUrl()).startsWith("http://localhost:8080/bind?token=");
        assertThat(result.getData().getExpiresAt()).isNotBlank();
    }

    @Test
    void createBindingLinkRejectsMissingExternalUserId() {
        DingTalkAccountRestApi api = api();

        JsonResult<DingTalkAccountRestApi.BindingLinkResponse> result = api.createBindingLink(" ");

        assertThat(result.getCode()).isEqualTo(HttpReturnEnums.ParaError.value());
        assertThat(result.getData()).isNull();
    }

    private DingTalkAccountRestApi api() {
        return new DingTalkAccountRestApi(meicanUserBindingService, new MeicanBindingSessionService(10));
    }
}
