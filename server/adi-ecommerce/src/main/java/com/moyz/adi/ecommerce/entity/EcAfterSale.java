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
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "ec_after_sale", autoResultMap = true)
public class EcAfterSale extends BaseEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableField("uuid")
    private String uuid;

    @TableField("after_sale_no")
    private String afterSaleNo;

    @TableField("order_id")
    private Long orderId;

    @TableField("order_uuid")
    private String orderUuid;

    @TableField("order_no")
    private String orderNo;

    @TableField("buyer_id")
    private String buyerId;

    @TableField("type")
    private String type;

    @TableField("reason")
    private String reason;

    @TableField("refund_amount")
    private BigDecimal refundAmount;

    @TableField(value = "evidence_images", jdbcType = JdbcType.JAVA_OBJECT, typeHandler = JsonNodeTypeHandler.class)
    private JsonNode evidenceImages;

    @TableField("status")
    private String status;

    @TableField("return_tracking_no")
    private String returnTrackingNo;

    @TableField("audit_remark")
    private String auditRemark;

    @TableField("audited_by")
    private String auditedBy;

    @TableField("audited_at")
    private LocalDateTime auditedAt;
}
