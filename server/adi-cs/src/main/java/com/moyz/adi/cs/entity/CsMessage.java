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
import java.math.BigDecimal;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "cs_message", autoResultMap = true)
public class CsMessage extends BaseEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableField("uuid")
    private String uuid;

    @TableField("session_id")
    private Long sessionId;

    @TableField("session_uuid")
    private String sessionUuid;

    @TableField("sender_type")
    private String senderType;

    @TableField("sender_id")
    private Long senderId;

    @TableField("sender_uuid")
    private String senderUuid;

    @TableField("msg_type")
    private String msgType;

    @TableField("content")
    private String content;

    @TableField(value = "payload", jdbcType = JdbcType.JAVA_OBJECT, typeHandler = JsonNodeTypeHandler.class)
    private JsonNode payload;

    @TableField(value = "ref_sources", jdbcType = JdbcType.JAVA_OBJECT, typeHandler = JsonNodeTypeHandler.class)
    private JsonNode refSources;

    @TableField(value = "tool_calls", jdbcType = JdbcType.JAVA_OBJECT, typeHandler = JsonNodeTypeHandler.class)
    private JsonNode toolCalls;

    @TableField("feedback")
    private String feedback;

    @TableField("is_hit_kb")
    private Boolean isHitKb;

    @TableField("kb_top_score")
    private BigDecimal kbTopScore;
}
