package com.moyz.adi.cs.tool;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 客服机器人系统级工具描述元数据（脱离原 {@code adi_user_mcp} 个人用户绑定）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CsToolDescriptor {
    private String toolCode;
    private String name;
    private String description;
    private boolean readOnly;
    private boolean requiresBuyerBinding;
    private boolean requiresConfirmation;
    private String portMethod;
    private List<String> llmParameters;
}
