package com.moyz.adi.chat.controller.cs;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.moyz.adi.cs.auth.CsVisitorContext;
import com.moyz.adi.cs.auth.CsVisitorPrincipal;
import com.moyz.adi.cs.dto.CsTicketCreateReq;
import com.moyz.adi.cs.dto.CsTicketDetailResp;
import com.moyz.adi.cs.dto.CsTicketReplyReq;
import com.moyz.adi.cs.dto.CsTicketResp;
import com.moyz.adi.cs.service.CsTicketService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.constraints.Min;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

/**
 * C 端买家工单接口：离线/排队超时留言建单、查看“我的工单”及处理进展、补充回复凭证。
 */
@Tag(name = "C端买家工单 | CS Customer Tickets")
@RestController
@RequestMapping("/cs/api/tickets")
@Validated
public class CsTicketController {

    @Resource
    private CsTicketService csTicketService;

    @Operation(summary = "提交留言/售后工单 | Create Customer Ticket")
    @PostMapping
    public CsTicketDetailResp create(@RequestBody CsTicketCreateReq req) {
        CsVisitorPrincipal visitor = CsVisitorContext.requireCurrentVisitor();
        return csTicketService.createTicketForCustomer(visitor, req);
    }

    @Operation(summary = "查询我的工单列表 | List My Tickets")
    @GetMapping
    public Page<CsTicketResp> listMyTickets(@RequestParam(required = false) String status,
                                            @RequestParam(defaultValue = "1") @Min(1) Integer currentPage,
                                            @RequestParam(defaultValue = "20") @Min(1) Integer pageSize) {
        CsVisitorPrincipal visitor = CsVisitorContext.requireCurrentVisitor();
        return csTicketService.listCustomerTickets(visitor, status, currentPage, pageSize);
    }

    @Operation(summary = "查询我的工单详情与处理进展 | Get My Ticket Detail")
    @GetMapping("/{ticketUuid}")
    public CsTicketDetailResp detail(@PathVariable String ticketUuid) {
        CsVisitorPrincipal visitor = CsVisitorContext.requireCurrentVisitor();
        return csTicketService.getCustomerTicketDetail(visitor, ticketUuid);
    }

    @Operation(summary = "买家补充回复/上传凭证 | Customer Reply Ticket")
    @PostMapping("/{ticketUuid}/reply")
    public CsTicketDetailResp reply(@PathVariable String ticketUuid,
                                    @RequestBody CsTicketReplyReq req) {
        CsVisitorPrincipal visitor = CsVisitorContext.requireCurrentVisitor();
        return csTicketService.customerReplyTicket(visitor, ticketUuid, req);
    }
}
