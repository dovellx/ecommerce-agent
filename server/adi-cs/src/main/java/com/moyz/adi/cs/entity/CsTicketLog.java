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

@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "cs_ticket_log", autoResultMap = true)
public class CsTicketLog extends BaseEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableField("uuid")
    private String uuid;

    @TableField("ticket_id")
    private Long ticketId;

    @TableField("ticket_uuid")
    private String ticketUuid;

    @TableField("operator_type")
    private String operatorType;

    @TableField("operator_id")
    private Long operatorId;

    @TableField("operator_uuid")
    private String operatorUuid;

    @TableField("operator_name")
    private String operatorName;

    @TableField("action")
    private String action;

    @TableField("from_status")
    private String fromStatus;

    @TableField("to_status")
    private String toStatus;

    @TableField("content")
    private String content;

    @TableField(value = "attachments", jdbcType = JdbcType.JAVA_OBJECT, typeHandler = JsonNodeTypeHandler.class)
    private JsonNode attachments;
}
