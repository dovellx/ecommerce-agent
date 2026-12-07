package com.moyz.adi.admin.controller.cs;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.moyz.adi.common.annotation.RequireRoles;
import com.moyz.adi.common.base.ThreadContext;
import com.moyz.adi.common.enums.UserRoleEnum;
import com.moyz.adi.cs.dto.CsMessageResp;
import com.moyz.adi.cs.dto.CsMissedQuestionClusterResp;
import com.moyz.adi.cs.dto.CsPromoteFaqReq;
import com.moyz.adi.cs.dto.CsPromoteFaqResp;
import com.moyz.adi.cs.dto.CsQualitySessionItemResp;
import com.moyz.adi.cs.dto.CsQualitySessionSearchReq;
import com.moyz.adi.cs.service.CsQualityInspectionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.constraints.Min;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 会话质检复盘与知识飞轮（ADMIN / OPERATOR 负责质检与聚类；AGENT 也可在工作台一键沉淀优质问答至 FAQ）。
 */
@Tag(name = "会话质检与知识飞轮 | Admin CS Quality & Knowledge Flywheel")
@RequireRoles({UserRoleEnum.ADMIN, UserRoleEnum.OPERATOR})
@RestController
@RequestMapping("/admin/cs/quality")
@Validated
public class AdminCsQualityController {

    @Resource
    private CsQualityInspectionService csQualityInspectionService;

    @Operation(summary = "按差评/点踩/低置信度/未命中筛选历史会话 | Search Sessions for QA")
    @PostMapping("/sessions/search")
    public Page<CsQualitySessionItemResp> searchSessions(@RequestBody(required = false) CsQualitySessionSearchReq req,
                                                         @RequestParam(defaultValue = "1") @Min(1) Integer currentPage,
                                                         @RequestParam(defaultValue = "20") @Min(1) Integer pageSize) {
        return csQualityInspectionService.searchQualitySessions(req, currentPage, pageSize);
    }

    @Operation(summary = "查询质检会话完整消息记录 | List QA Session Messages")
    @GetMapping("/sessions/{sessionUuid}/messages")
    public List<CsMessageResp> sessionMessages(@PathVariable String sessionUuid) {
        return csQualityInspectionService.listSessionMessagesForQa(sessionUuid);
    }

    @Operation(summary = "聚合高频未命中/差评问题 Top N | Cluster Top N Missed Questions")
    @GetMapping("/missed-questions")
    public List<CsMissedQuestionClusterResp> missedQuestions(@RequestParam(defaultValue = "30") Integer days,
                                                             @RequestParam(defaultValue = "20") Integer topN) {
        return csQualityInspectionService.aggregateMissedQuestions(days, topN);
    }

    @Operation(summary = "一键沉淀为指定知识库 FAQ 问答对并触发向量索引 | Promote Q&A to KB FAQ")
    @RequireRoles({UserRoleEnum.ADMIN, UserRoleEnum.OPERATOR, UserRoleEnum.AGENT})
    @PostMapping("/promote-faq")
    public CsPromoteFaqResp promoteFaq(@RequestBody CsPromoteFaqReq req) {
        return csQualityInspectionService.promoteToFaq(ThreadContext.getCurrentUser(), req);
    }
}
