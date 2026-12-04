package com.moyz.adi.ecommerce.entity;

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
@TableName(value = "ec_logistics", autoResultMap = true)
public class EcLogistics extends BaseEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableField("uuid")
    private String uuid;

    @TableField("order_id")
    private Long orderId;

    @TableField("order_uuid")
    private String orderUuid;

    @TableField("order_no")
    private String orderNo;

    @TableField("carrier_code")
    private String carrierCode;

    @TableField("carrier_name")
    private String carrierName;

    @TableField("tracking_no")
    private String trackingNo;

    @TableField("status")
    private String status;

    @TableField(value = "tracks", jdbcType = JdbcType.JAVA_OBJECT, typeHandler = JsonNodeTypeHandler.class)
    private JsonNode tracks;

    @TableField("estimated_delivery")
    private LocalDateTime estimatedDelivery;

    @TableField("exception_reason")
    private String exceptionReason;
}
