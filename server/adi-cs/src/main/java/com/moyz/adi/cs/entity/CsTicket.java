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
@TableName(value = "cs_ticket", autoResultMap = true)
public class CsTicket extends BaseEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableField("uuid")
    private String uuid;

    @TableField("ticket_no")
    private String ticketNo;

    @TableField("session_id")
    private Long sessionId;

    @TableField("session_uuid")
    private String sessionUuid;

    @TableField("customer_id")
    private Long customerId;

    @TableField("customer_uuid")
    private String customerUuid;

    @TableField("buyer_id")
    private String buyerId;

    @TableField("order_no")
    private String orderNo;

    @TableField("after_sale_no")
    private String afterSaleNo;

    @TableField("source")
    private String source;

    @TableField("category")
    private String category;

    @TableField("priority")
    private String priority;

    @TableField("status")
    private String status;

    @TableField("title")
    private String title;

    @TableField("description")
    private String description;

    @TableField(value = "attachments", jdbcType = JdbcType.JAVA_OBJECT, typeHandler = JsonNodeTypeHandler.class)
    private JsonNode attachments;

    @TableField("assignee_id")
    private Long assigneeId;

    @TableField("assignee_uuid")
    private String assigneeUuid;

    @TableField("assignee_name")
    private String assigneeName;

    @TableField("sla_deadline")
    private LocalDateTime slaDeadline;

    @TableField("sla_breached")
    private Boolean slaBreached;

    @TableField("sla_warned_at")
    private LocalDateTime slaWarnedAt;

    @TableField("resolution")
    private String resolution;

    @TableField("resolved_at")
    private LocalDateTime resolvedAt;

    @TableField("closed_at")
    private LocalDateTime closedAt;
}
