package com.moyz.adi.cs.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.moyz.adi.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("cs_session_transfer_log")
public class CsSessionTransferLog extends BaseEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableField("uuid")
    private String uuid;

    @TableField("session_id")
    private Long sessionId;

    @TableField("session_uuid")
    private String sessionUuid;

    @TableField("from_type")
    private String fromType;

    @TableField("from_agent_id")
    private Long fromAgentId;

    @TableField("from_agent_uuid")
    private String fromAgentUuid;

    @TableField("to_type")
    private String toType;

    @TableField("to_agent_id")
    private Long toAgentId;

    @TableField("to_agent_uuid")
    private String toAgentUuid;

    @TableField("to_skill_group")
    private String toSkillGroup;

    @TableField("reason")
    private String reason;
}
