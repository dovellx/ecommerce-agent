package com.moyz.adi.cs.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.moyz.adi.common.base.JsonNodeTypeHandler;
import com.moyz.adi.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.apache.ibatis.type.JdbcType;
import tools.jackson.databind.JsonNode;

import java.io.Serial;
import java.time.LocalDateTime;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "cs_customer", autoResultMap = true)
public class CsCustomer extends BaseEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableField("uuid")
    private String uuid;

    @TableField("visitor_token")
    private String visitorToken;

    @TableField("external_buyer_id")
    private String externalBuyerId;

    @TableField("nickname")
    private String nickname;

    @TableField("phone_masked")
    private String phoneMasked;

    @TableField("vip_level")
    private String vipLevel;

    @TableField("channel")
    private String channel;

    @TableField(value = "tags", jdbcType = JdbcType.JAVA_OBJECT, typeHandler = JsonNodeTypeHandler.class)
    private JsonNode tags;

    @TableField("last_active_time")
    private LocalDateTime lastActiveTime;
}
