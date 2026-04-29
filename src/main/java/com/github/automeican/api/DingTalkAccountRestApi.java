package com.github.automeican.api;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.github.automeican.common.HttpReturnEnums;
import com.github.automeican.common.JsonResult;
import com.github.automeican.dao.entity.MeicanUserBinding;
import com.github.automeican.dao.service.IMeicanUserBindingService;
import com.github.automeican.service.MeicanBindingSessionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

@Tag(name = "钉钉账号绑定", description = "供钉钉 ADK adapter 使用的用户账号绑定接口")
@RequiredArgsConstructor
@RestController
@RequestMapping("/api/dingtalk")
public class DingTalkAccountRestApi {

    private static final String PLATFORM = "DINGTALK";
    private static final DateTimeFormatter EXPIRES_FORMATTER = DateTimeFormatter
            .ofPattern("yyyy-MM-dd HH:mm:ss")
            .withZone(ZoneId.of("Asia/Shanghai"));

    private final IMeicanUserBindingService meicanUserBindingService;
    private final MeicanBindingSessionService bindingSessionService;

    @Value("${meican.binding.public-base-url:http://localhost:8080}")
    private String bindingPublicBaseUrl = "http://localhost:8080";

    @Operation(summary = "查询钉钉用户绑定的美餐账号")
    @GetMapping("/users/{externalUserId}/account")
    public JsonResult<BindingResponse> getBinding(@PathVariable String externalUserId) {
        MeicanUserBinding binding = findBinding(externalUserId);
        BindingResponse response = new BindingResponse();
        response.setExternalUserId(externalUserId);
        response.setBound(binding != null);
        if (binding != null) {
            response.setAccountName(binding.getAccountName());
        }
        return JsonResult.get(response);
    }

    @Operation(summary = "创建钉钉用户的一次性美餐绑定链接")
    @PostMapping("/users/{externalUserId}/binding-links")
    public JsonResult<BindingLinkResponse> createBindingLink(@PathVariable String externalUserId) {
        if (!StringUtils.hasText(externalUserId)) {
            return JsonResult.get(HttpReturnEnums.ParaError, null, "缺少 externalUserId");
        }
        var session = bindingSessionService.createDingTalkSession(externalUserId);
        BindingLinkResponse response = new BindingLinkResponse();
        response.setExternalUserId(externalUserId);
        response.setBindingUrl(UriComponentsBuilder.fromUriString(bindingPublicBaseUrl)
                .path("/bind")
                .queryParam("token", session.getToken())
                .toUriString());
        response.setExpiresAt(EXPIRES_FORMATTER.format(session.getExpiresAt()));
        return JsonResult.get(response);
    }

    private MeicanUserBinding findBinding(String externalUserId) {
        return meicanUserBindingService.getOne(Wrappers.<MeicanUserBinding>lambdaQuery()
                .eq(MeicanUserBinding::getPlatform, PLATFORM)
                .eq(MeicanUserBinding::getExternalUserId, externalUserId)
                .last("LIMIT 1"));
    }

    @Data
    public static class BindingLinkResponse {
        private String externalUserId;
        private String bindingUrl;
        private String expiresAt;
    }

    @Data
    public static class BindingResponse {
        private String externalUserId;
        private boolean bound;
        private String accountName;
    }
}
