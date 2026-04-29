package com.github.automeican.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.github.automeican.dao.entity.MeicanAccount;
import com.github.automeican.dao.service.IMeicanAccountService;
import com.github.automeican.dto.BaseRequest;
import com.github.automeican.remote.AuthService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.Date;


/**
 * @ClassName MericanAccountManagerService
 * @Description
 * @Author liyongbing
 * @Date 2022/9/28 10:40
 * @Version 1.0
 **/
@Slf4j
@Component
public class MeicanAccountManagerService {
    @Resource
    private IMeicanAccountService meicanAccountService;
    @Resource
    private AuthService authService;
    @Resource
    private CredentialCryptoService credentialCryptoService;

    @Transactional(rollbackFor = Exception.class)
    public boolean saveAndAuth(MeicanAccount account) {
        if (account == null || !StringUtils.hasText(account.getAccountName())) {
            throw new IllegalArgumentException("账号名不能为空");
        }
        String accountName = account.getAccountName().trim();
        if (StringUtils.hasText(account.getAccountPassword())) {
            return savePasswordAndAuth(accountName, account.getAccountPassword());
        }
        if (StringUtils.hasText(account.getAccountCookie())) {
            return saveCookieAndAuth(accountName, account.getAccountCookie());
        }

        MeicanAccount saved = ensureAccount(accountName);
        BaseRequest param = new BaseRequest();
        param.setUsername(saved.getAccountName());
        authService.auth(param);
        log.info("账号{}授权成功", saved.getAccountName());
        return true;
    }

    @Transactional(rollbackFor = Exception.class)
    public boolean savePasswordAndAuth(String accountName, String password) {
        if (!StringUtils.hasText(accountName) || !StringUtils.hasText(password)) {
            throw new IllegalArgumentException("账号名和密码不能为空");
        }
        MeicanAccount account = ensureAccount(accountName.trim());
        try {
            authService.requestAuthWithPassword(account, password);
        } catch (Exception e) {
            throw new RuntimeException("美餐登录验证失败：" + e.getMessage(), e);
        }
        log.info("账号{}授权成功", account.getAccountName());
        return true;
    }

    @Transactional(rollbackFor = Exception.class)
    public boolean saveCookieAndAuth(String accountName, String cookie) {
        if (!StringUtils.hasText(accountName) || !StringUtils.hasText(cookie)) {
            throw new IllegalArgumentException("账号名和 Cookie 不能为空");
        }
        MeicanAccount account = ensureAccount(accountName.trim());
        meicanAccountService.update(Wrappers.<MeicanAccount>lambdaUpdate()
                .eq(MeicanAccount::getUid, account.getUid())
                .set(MeicanAccount::getAccountCookie, credentialCryptoService.encrypt(cookie.trim()))
                .set(MeicanAccount::getAccountPassword, null)
                .set(MeicanAccount::getUpdateDate, new Date()));
        authService.invalidate(account.getAccountName());
        BaseRequest param = new BaseRequest();
        param.setUsername(account.getAccountName());
        authService.auth(param);
        log.info("账号{}授权成功", account.getAccountName());
        return true;
    }

    private MeicanAccount ensureAccount(String accountName) {
        MeicanAccount existing = meicanAccountService.getOne(Wrappers.<MeicanAccount>lambdaQuery()
                .eq(MeicanAccount::getAccountName, accountName)
                .orderByDesc(MeicanAccount::getUid)
                .last("LIMIT 1"));
        Date now = new Date();
        if (existing != null) {
            meicanAccountService.update(Wrappers.<MeicanAccount>lambdaUpdate()
                    .eq(MeicanAccount::getUid, existing.getUid())
                    .set(MeicanAccount::getUpdateDate, now));
            return existing;
        }
        MeicanAccount created = MeicanAccount.builder()
                .accountName(accountName)
                .createDate(now)
                .updateDate(now)
                .build();
        meicanAccountService.save(created);
        return created;
    }
}
