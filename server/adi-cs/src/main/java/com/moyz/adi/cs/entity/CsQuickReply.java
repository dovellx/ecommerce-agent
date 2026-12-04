package com.moyz.adi.cs.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.moyz.adi.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("cs_quick_reply")
public class CsQuickReply extends BaseEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableField("uuid")
    private String uuid;

    @TableField("category")
    private String category;

    @TableField("shortcut")
    private String shortcut;

    @TableField("title")
    private String title;

    @TableField("content")
    private String content;

    @TableField("scope")
    private String scope;

    @TableField("owner_user_id")
    private Long ownerUserId;

    @TableField("owner_user_uuid")
    private String ownerUserUuid;

    @TableField("use_count")
    private Integer useCount;
}
