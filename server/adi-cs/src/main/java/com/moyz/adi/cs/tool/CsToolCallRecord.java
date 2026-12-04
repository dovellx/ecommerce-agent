package com.moyz.adi.cs.tool;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/**
 * 写入 {@code cs_message.tool_calls} 的工具调用审计记录。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CsToolCallRecord {
    private String toolCode;
    private boolean success;
    private long durationMs;
    private Map<String, Object> arguments;
    private String summary;
    private String errorMessage;
}
