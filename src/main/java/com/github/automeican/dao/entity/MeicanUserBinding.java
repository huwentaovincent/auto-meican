package com.github.automeican.dao.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.github.automeican.common.BigIdSerializer;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.Date;

@AllArgsConstructor
@NoArgsConstructor
@Builder
@Data
@TableName("meican_user_binding")
public class MeicanUserBinding implements Serializable {

    private static final long serialVersionUID = 1L;

    @JsonSerialize(using = BigIdSerializer.class)
    @TableId(type = IdType.ASSIGN_ID)
    private Long uid;

    private String platform;

    private String externalUserId;

    private String accountName;

    private Date createDate;

    private Date updateDate;

    @TableLogic
    private Integer deleted;
}
