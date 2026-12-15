package com.moyz.adi.cs.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.moyz.adi.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("cs_memory_extract_job")
public class CsMemoryExtractJob extends BaseEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableField("uuid")
    private String uuid;

    @TableField("source_msg_id")
    private Long sourceMsgId;

    @TableField("customer_id")
    private Long customerId;

    @TableField("bot_id")
    private Long botId;

    @TableField("status")
    private String status;

    @TableField("extract_json")
    private String extractJson;

    @TableField("actions_json")
    private String actionsJson;

    @TableField("semantic_applied")
    private Boolean semanticApplied;

    @TableField("error_msg")
    private String errorMsg;
}
