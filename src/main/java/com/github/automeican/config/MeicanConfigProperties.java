package com.github.automeican.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * @ClassName MeicanConfigProperties
 * @Description
 * @Author liyongbing
 * @Date 2022/9/22 15:50
 * @Version 1.0
 **/
@Data
@ConfigurationProperties(prefix = "meican.config",ignoreInvalidFields = true)
@Configuration
public class MeicanConfigProperties {
    private String client_id;
    private String client_secret;
    private String baseUrl;
    private String addressUniqueId;
    private String sysAccount;
    private String calendarTitle;
    private Integer defaultDateOffsetDays;

}
