package com.moyz.adi.chat.controller.cs;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.moyz.adi.cs.dto.CsChatTurnResp;
import com.moyz.adi.cs.dto.CsMessageFeedbackReq;
import com.moyz.adi.cs.dto.CsMessageResp;
import com.moyz.adi.cs.dto.CsMessageSendReq;
import com.moyz.adi.cs.dto.CsSessionCreateReq;
import com.moyz.adi.cs.dto.CsSessionCsatReq;
import com.moyz.adi.cs.dto.CsSessionResp;
import com.moyz.adi.cs.engine.CsHybridOrchestrator;
import com.moyz.adi.cs.service.CsMessageService;
import com.moyz.adi.cs.service.CsSessionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "C端客服会话与消息 | CS Sessions & Messages")
@Validated
@RestController
@RequestMapping("/cs/api/sessions")
public class CsSessionController {

    @Resource
    private CsSessionService csSessionService;

    @Resource
    private CsMessageService csMessageService;

    @Resource
    private CsHybridOrchestrator csHybridOrchestrator;

    @Operation(summary = "创建客服会话 | Create a new CS session")
    @PostMapping
    public CsSessionResp createSession(@RequestBody(required = false) CsSessionCreateReq req) {
        return csSessionService.createSessionForCurrentVisitor(req);
    }

    @Operation(summary = "查询当前访客历史会话列表 | List current visitor sessions")
    @GetMapping
    public Page<CsSessionResp> listSessions(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") @Min(1) Integer currentPage,
            @RequestParam(defaultValue = "20") @Min(1) Integer pageSize) {
        return csSessionService.listMySessions(status, currentPage, pageSize);
    }

    @Operation(summary = "查询会话详情 | Get session detail by sessionUuid")
    @GetMapping("/{sessionUuid}")
    public CsSessionResp getSession(@PathVariable String sessionUuid) {
        return csSessionService.getMySessionDetail(sessionUuid);
    }

    @Operation(summary = "关闭会话 | Close a session")
    @PostMapping("/{sessionUuid}/close")
    public CsSessionResp closeSession(@PathVariable String sessionUuid) {
        return csSessionService.closeMySession(sessionUuid);
    }

    @Operation(summary = "提交会话满意度评价 | Submit CSAT rating")
    @PostMapping("/{sessionUuid}/csat")
    public CsSessionResp submitCsat(@PathVariable String sessionUuid,
                                    @Valid @RequestBody CsSessionCsatReq req) {
        return csSessionService.submitCsat(sessionUuid, req);
    }

    @Operation(summary = "查询会话消息历史 | List session message history")
    @GetMapping("/{sessionUuid}/messages")
    public Page<CsMessageResp> listMessages(
            @PathVariable String sessionUuid,
            @RequestParam(defaultValue = "1") @Min(1) Integer currentPage,
            @RequestParam(defaultValue = "50") @Min(1) Integer pageSize) {
        return csMessageService.listSessionMessagesForCurrentVisitor(sessionUuid, currentPage, pageSize);
    }

    @Operation(summary = "发送买家消息并执行 4 层 AI 电商客服编排 | Send customer message and orchestrate AI reply")
    @PostMapping("/{sessionUuid}/messages")
    public CsChatTurnResp sendMessage(@PathVariable String sessionUuid,
                                      @Valid @RequestBody CsMessageSendReq req) {
        return csHybridOrchestrator.handleCustomerTurn(sessionUuid, req);
    }

    @Operation(summary = "提交消息点赞/点踩反馈 | Submit message feedback")
    @PostMapping("/{sessionUuid}/messages/{messageUuid}/feedback")
    public CsMessageResp submitFeedback(@PathVariable String sessionUuid,
                                        @PathVariable String messageUuid,
                                        @Valid @RequestBody CsMessageFeedbackReq req) {
        return csMessageService.submitFeedback(sessionUuid, messageUuid, req);
    }
}
