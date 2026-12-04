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

@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "ec_order_item", autoResultMap = true)
public class EcOrderItem extends BaseEntity {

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

    @TableField("product_id")
    private Long productId;

    @TableField("product_uuid")
    private String productUuid;

    @TableField("sku_id")
    private Long skuId;

    @TableField("sku_uuid")
    private String skuUuid;

    @TableField("product_title")
    private String productTitle;

    @TableField("sku_name")
    private String skuName;

    @TableField(value = "sku_specs", jdbcType = JdbcType.JAVA_OBJECT, typeHandler = JsonNodeTypeHandler.class)
    private JsonNode skuSpecs;

    @TableField("image_url")
    private String imageUrl;

    @TableField("unit_price")
    private BigDecimal unitPrice;

    @TableField("quantity")
    private Integer quantity;

    @TableField("subtotal_amount")
    private BigDecimal subtotalAmount;

    @TableField("support_7day_return")
    private Boolean support7dayReturn;
}
