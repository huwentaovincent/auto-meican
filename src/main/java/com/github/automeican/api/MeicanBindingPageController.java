package com.github.automeican.api;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.github.automeican.common.FixedWindowRateLimiter;
import com.github.automeican.dao.entity.MeicanUserBinding;
import com.github.automeican.dao.service.IMeicanUserBindingService;
import com.github.automeican.service.MeicanAccountManagerService;
import com.github.automeican.service.MeicanBindingSessionService;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Date;

@RequiredArgsConstructor
@Slf4j
@RestController
public class MeicanBindingPageController {

    private static final int MAX_ACCOUNT_NAME_LENGTH = 64;
    private static final int MAX_PASSWORD_LENGTH = 128;
    private static final long MAX_BIND_SUBMIT_ATTEMPTS = 5;
    private static final long BIND_SUBMIT_WINDOW_SECONDS = 10 * 60;
    private static final DateTimeFormatter EXPIRES_FORMATTER = DateTimeFormatter
            .ofPattern("yyyy-MM-dd HH:mm:ss")
            .withZone(ZoneId.of("Asia/Shanghai"));

    private final MeicanBindingSessionService bindingSessionService;
    private final MeicanAccountManagerService meicanAccountManagerService;
    private final IMeicanUserBindingService meicanUserBindingService;
    private final FixedWindowRateLimiter rateLimiter;

    @GetMapping(value = "/bind", produces = MediaType.TEXT_HTML_VALUE)
    public String bindingForm(@RequestParam String token, HttpServletResponse response) {
        preventCaching(response);
        return bindingSessionService.findValid(token)
                .map(session -> renderForm(token, null, session.getExpiresAt()))
                .orElseGet(() -> renderMessage("链接已失效", "这个绑定链接已经过期或已经使用，请回到钉钉单聊重新发送 /bind。"));
    }

    @PostMapping(value = "/bind", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE, produces = MediaType.TEXT_HTML_VALUE)
    public String completeBinding(@RequestParam String token,
                                  @RequestParam String accountName,
                                  @RequestParam String password,
                                  HttpServletResponse response) {
        preventCaching(response);
        var sessionOptional = bindingSessionService.findValid(token);
        if (sessionOptional.isEmpty()) {
            return renderMessage("链接已失效", "这个绑定链接已经过期或已经使用，请回到钉钉单聊重新发送 /bind。");
        }
        var session = sessionOptional.get();
        if (!StringUtils.hasText(accountName) || !StringUtils.hasText(password)) {
            return renderForm(token, "请填写美餐账号和密码。", session.getExpiresAt());
        }
        String normalizedAccount = accountName.trim();
        if (normalizedAccount.length() > MAX_ACCOUNT_NAME_LENGTH || password.length() > MAX_PASSWORD_LENGTH) {
            return renderForm(token, "账号或密码长度不合法，请检查后重试。", session.getExpiresAt());
        }
        if (rateLimiter.triggerLimit("bind-submit:" + token, MAX_BIND_SUBMIT_ATTEMPTS, BIND_SUBMIT_WINDOW_SECONDS)) {
            return renderMessage("尝试次数过多", "这个绑定链接提交次数过多，请回到钉钉单聊重新发送 /bind。");
        }
        sessionOptional = bindingSessionService.consumeValid(token);
        if (sessionOptional.isEmpty()) {
            return renderMessage("链接已失效", "这个绑定链接已经过期或已经使用，请回到钉钉单聊重新发送 /bind。");
        }
        session = sessionOptional.get();
        try {
            meicanAccountManagerService.savePasswordAndAuth(normalizedAccount, password);
            saveDingTalkBinding(session.getExternalUserId(), normalizedAccount);
            return renderMessage("绑定成功", "之后可以回到钉钉里直接查菜和点餐。");
        } catch (Exception e) {
            log.warn("Meican binding auth failed: {}", e.getClass().getSimpleName());
            return renderMessage("绑定失败", "美餐登录验证失败，请检查账号密码或稍后重试。请回到钉钉单聊重新发送 /bind 后再试。");
        }
    }

    private void saveDingTalkBinding(String externalUserId, String accountName) {
        Date now = new Date();
        MeicanUserBinding binding = meicanUserBindingService.getOne(Wrappers.<MeicanUserBinding>lambdaQuery()
                .eq(MeicanUserBinding::getPlatform, "DINGTALK")
                .eq(MeicanUserBinding::getExternalUserId, externalUserId)
                .last("LIMIT 1"));
        if (binding == null) {
            binding = MeicanUserBinding.builder()
                    .platform("DINGTALK")
                    .externalUserId(externalUserId)
                    .createDate(now)
                    .build();
        }
        binding.setAccountName(accountName);
        binding.setUpdateDate(now);
        meicanUserBindingService.saveOrUpdate(binding);
    }

    private String renderForm(String token, String error, java.time.Instant expiresAt) {
        String escapedToken = HtmlUtils.htmlEscape(token);
        String escapedError = HtmlUtils.htmlEscape(error == null ? "" : error);
        String expiresText = HtmlUtils.htmlEscape(EXPIRES_FORMATTER.format(expiresAt));
        return page("绑定美餐账号", """
                <form id="bind-form" method="post" action="/bind" autocomplete="on">
                  <input type="hidden" name="token" value="%s">
                  <label>美餐账号<input name="accountName" autocomplete="username" maxlength="64" required autofocus></label>
                  <label>美餐密码<input name="password" type="password" autocomplete="current-password" maxlength="128" required></label>
                  <button id="submit-button" type="submit">绑定</button>
                </form>
                <p class="hint">密码只用于本次登录换取美餐 Cookie，后端不会保存密码。Cookie 会加密保存在本地数据库中。</p>
                <p class="hint">链接有效期至：%s</p>
                %s
                <script>
                  document.getElementById("bind-form").addEventListener("submit", function () {
                    var button = document.getElementById("submit-button");
                    button.disabled = true;
                    button.textContent = "绑定中...";
                  });
                </script>
                """.formatted(
                escapedToken,
                expiresText,
                StringUtils.hasText(error) ? "<p class=\"error\">" + escapedError + "</p>" : ""
        ));
    }

    private String renderMessage(String title, String message) {
        return page(title, "<p>" + HtmlUtils.htmlEscape(message) + "</p>");
    }

    private String page(String title, String body) {
        String escapedTitle = HtmlUtils.htmlEscape(title);
        return """
                <!doctype html>
                <html lang="zh-CN">
                <head>
                  <meta charset="utf-8">
                  <meta name="viewport" content="width=device-width, initial-scale=1">
                  <meta name="referrer" content="no-referrer">
                  <title>%s</title>
                  <style>
                    body { margin: 0; font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif; background: #f6f7f9; color: #1f2937; }
                    main { max-width: 420px; margin: 56px auto; padding: 28px; background: #fff; border: 1px solid #d9dee7; border-radius: 8px; }
                    h1 { margin: 0 0 22px; font-size: 22px; }
                    label { display: block; margin: 14px 0; font-size: 14px; font-weight: 600; }
                    input { box-sizing: border-box; display: block; width: 100%%; margin-top: 6px; padding: 11px 12px; border: 1px solid #c8d0dc; border-radius: 6px; font-size: 16px; }
                    button { width: 100%%; margin-top: 16px; padding: 12px; border: 0; border-radius: 6px; background: #0f766e; color: #fff; font-size: 16px; font-weight: 700; cursor: pointer; }
                    button:disabled { background: #6b7280; cursor: wait; }
                    .hint { color: #5b6472; font-size: 13px; line-height: 1.5; }
                    .error { color: #b42318; font-size: 14px; }
                  </style>
                </head>
                <body><main><h1>%s</h1>%s</main></body>
                </html>
                """.formatted(escapedTitle, escapedTitle, body);
    }

    private void preventCaching(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store, no-cache, max-age=0, must-revalidate");
        response.setHeader("Pragma", "no-cache");
        response.setDateHeader("Expires", 0);
    }
}
