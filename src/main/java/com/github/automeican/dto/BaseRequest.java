package com.github.automeican.dto;

import lombok.Data;

import java.io.Serializable;

/**
 * @ClassName BaseRequest
 * @Description
 * @Author liyongbing
 * @Date 2022/9/22 15:58
 * @Version 1.0
 **/
@Data
public class BaseRequest implements Serializable {
    private String username;
    private String password;
}
