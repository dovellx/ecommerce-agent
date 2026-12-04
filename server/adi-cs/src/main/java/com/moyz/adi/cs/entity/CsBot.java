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
@TableName(value = "cs_bot", autoResultMap = true)
public class CsBot extends BaseEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableField("uuid")
    private String uuid;

    @TableField("name")
    private String name;

    @TableField("avatar")
    private String avatar;

    @TableField("welcome_message")
    private String welcomeMessage;

    @TableField(value = "quick_questions", jdbcType = JdbcType.JAVA_OBJECT, typeHandler = JsonNodeTypeHandler.class)
    private JsonNode quickQuestions;

    @TableField("system_prompt")
    private String systemPrompt;

    @TableField("chat_model_id")
    private Long chatModelId;

    @TableField("fast_model_id")
    private Long fastModelId;

    @TableField("kb_ids")
    private String kbIds;

    @TableField(value = "kb_uuids", jdbcType = JdbcType.JAVA_OBJECT, typeHandler = JsonNodeTypeHandler.class)
    private JsonNode kbUuids;

    @TableField(value = "tool_codes", jdbcType = JdbcType.JAVA_OBJECT, typeHandler = JsonNodeTypeHandler.class)
    private JsonNode toolCodes;

    @TableField("after_sale_workflow_uuid")
    private String afterSaleWorkflowUuid;

    @TableField(value = "handoff_policy", jdbcType = JdbcType.JAVA_OBJECT, typeHandler = JsonNodeTypeHandler.class)
    private JsonNode handoffPolicy;

    @TableField(value = "guardrail_config", jdbcType = JdbcType.JAVA_OBJECT, typeHandler = JsonNodeTypeHandler.class)
    private JsonNode guardrailConfig;

    @TableField("is_default")
    private Boolean isDefault;

    @TableField("is_enable")
    private Boolean isEnable;
}
