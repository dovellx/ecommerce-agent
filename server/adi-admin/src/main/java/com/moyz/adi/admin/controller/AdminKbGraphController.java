package com.moyz.adi.admin.controller;

import com.moyz.adi.common.annotation.RequireRoles;
import com.moyz.adi.common.enums.UserRoleEnum;
import com.moyz.adi.common.service.DocumentGraphProvenanceService;
import com.moyz.adi.common.service.KbDocumentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 管理端知识库文档知识图谱查询（ADMIN / OPERATOR）
 */
@Tag(name = "知识库图谱查询 | Admin Knowledge Base Graph")
@RequireRoles({UserRoleEnum.ADMIN, UserRoleEnum.OPERATOR})
@RestController
@RequestMapping("/admin/knowledge-base-graph")
@Validated
public class AdminKbGraphController {

    private static final int DEFAULT_AGGREGATE_LIMIT = 200;

    @Resource
    private KbDocumentService kbDocumentService;

    @Resource
    private DocumentGraphProvenanceService documentGraphProvenanceService;

    @Operation(summary = "分页查询文档知识图谱顶点与边 | List Document Knowledge Graph")
    @GetMapping("/list/{kbItemUuid}")
    public Map<String, Object> list(@PathVariable String kbItemUuid,
                                    @RequestParam(required = false) String afterVertex,
                                    @RequestParam(required = false) String afterEdgeSource,
                                    @RequestParam(required = false) String afterEdgeTarget,
                                    @RequestParam(defaultValue = "-1") int limit) {
        kbDocumentService.checkReadPrivilege(kbItemUuid);
        int cap = limit > 0 ? limit : DEFAULT_AGGREGATE_LIMIT;
        return Map.of(
                "vertices", documentGraphProvenanceService.aggregateVerticesByDoc(kbItemUuid, afterVertex, cap),
                "edges", documentGraphProvenanceService.aggregateEdgesByDoc(kbItemUuid, afterEdgeSource, afterEdgeTarget, cap),
                "totalVertices", documentGraphProvenanceService.countVerticesByDoc(kbItemUuid),
                "totalEdges", documentGraphProvenanceService.countEdgesByDoc(kbItemUuid));
    }
}
