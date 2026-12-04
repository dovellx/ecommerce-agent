package com.moyz.adi.cs.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.moyz.adi.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("cs_session")
public class CsSession extends BaseEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableField("uuid")
    private String uuid;

    @TableField("bot_id")
    private Long botId;

    @TableField("bot_uuid")
    private String botUuid;

    @TableField("customer_id")
    private Long customerId;

    @TableField("customer_uuid")
    private String customerUuid;

    @TableField("title")
    private String title;

    @TableField("status")
    private String status;

    @TableField("skill_group")
    private String skillGroup;

    @TableField("assigned_agent_id")
    private Long assignedAgentId;

    @TableField("assigned_agent_uuid")
    private String assignedAgentUuid;

    @TableField("intent_category")
    private String intentCategory;

    @TableField("sentiment_score")
    private BigDecimal sentimentScore;

    @TableField("context_product_uuid")
    private String contextProductUuid;

    @TableField("context_order_no")
    private String contextOrderNo;

    @TableField("ai_summary")
    private String aiSummary;

    @TableField("handoff_reason")
    private String handoffReason;

    @TableField("csat_score")
    private Integer csatScore;

    @TableField("csat_comment")
    private String csatComment;

    @TableField("first_response_ms")
    private Integer firstResponseMs;

    @TableField("last_message_time")
    private LocalDateTime lastMessageTime;

    @TableField("closed_at")
    private LocalDateTime closedAt;
}
