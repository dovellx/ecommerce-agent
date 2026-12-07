package com.moyz.adi.cs.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 人工坐席档案响应（严格仅暴露 uuid / userUuid，不暴露数据库自增 id）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CsAgentProfileResp {
    private String uuid;
    private String userUuid;
    private String displayName;
    private String workStatus;
    @Builder.Default
    private List<String> skillGroups = new ArrayList<>();
    private Integer maxConcurrent;
    private Integer currentLoad;
    private LocalDateTime lastHeartbeat;
    private boolean onlineWsConnected;
}
