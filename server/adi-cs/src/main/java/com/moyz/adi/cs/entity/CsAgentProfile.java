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
@TableName(value = "cs_agent_profile", autoResultMap = true)
public class CsAgentProfile extends BaseEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableField("uuid")
    private String uuid;

    @TableField("user_id")
    private Long userId;

    @TableField("user_uuid")
    private String userUuid;

    @TableField("display_name")
    private String displayName;

    @TableField("work_status")
    private String workStatus;

    @TableField(value = "skill_groups", jdbcType = JdbcType.JAVA_OBJECT, typeHandler = JsonNodeTypeHandler.class)
    private JsonNode skillGroups;

    @TableField("max_concurrent")
    private Integer maxConcurrent;

    @TableField("current_load")
    private Integer currentLoad;

    @TableField("last_heartbeat")
    private LocalDateTime lastHeartbeat;
}
