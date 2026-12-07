package com.moyz.adi.admin.controller.cs;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.moyz.adi.common.annotation.RequireRoles;
import com.moyz.adi.common.base.ThreadContext;
import com.moyz.adi.common.enums.UserRoleEnum;
import com.moyz.adi.cs.dto.CsTicketAssignReq;
import com.moyz.adi.cs.dto.CsTicketAssigneeResp;
import com.moyz.adi.cs.dto.CsTicketCreateReq;
import com.moyz.adi.cs.dto.CsTicketDetailResp;
import com.moyz.adi.cs.dto.CsTicketReplyReq;
import com.moyz.adi.cs.dto.CsTicketResp;
import com.moyz.adi.cs.dto.CsTicketSearchReq;
import com.moyz.adi.cs.dto.CsTicketStatsResp;
import com.moyz.adi.cs.dto.CsTicketUpdateStatusReq;
import com.moyz.adi.cs.service.CsTicketService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.constraints.Min;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * B 端工单管理中心（ADMIN / OPERATOR / AGENT）：
 * 工单检索、指派、状态流转（实时回推买家）、处理回复与 SLA 巡检触发。
 */
@Tag(name = "管理端工单中心 | Admin CS Ticket Center")
@RequireRoles({UserRoleEnum.ADMIN, UserRoleEnum.OPERATOR, UserRoleEnum.AGENT})
@RestController
@RequestMapping("/admin/cs/tickets")
@Validated
public class AdminCsTicketController {

    @Resource
    private CsTicketService csTicketService;

    @Operation(summary = "分页检索工单 | Search Tickets")
    @PostMapping("/search")
    public Page<CsTicketResp> search(@RequestBody(required = false) CsTicketSearchReq req,
                                     @RequestParam(defaultValue = "1") @Min(1) Integer currentPage,
                                     @RequestParam(defaultValue = "20") @Min(1) Integer pageSize) {
        return csTicketService.searchAdminTickets(req, currentPage, pageSize);
    }

    @Operation(summary = "获取工单状态与SLA统计 | Ticket Summary Stats")
    @GetMapping("/stats")
    public CsTicketStatsResp stats() {
        return csTicketService.getTicketStats();
    }

    @Operation(summary = "查询可指派处理人列表 | List Available Assignees")
    @GetMapping("/assignees")
    public List<CsTicketAssigneeResp> assignees() {
        return csTicketService.listAvailableAssignees();
    }

    @Operation(summary = "获取工单详情与流转时间线 | Get Ticket Detail")
    @GetMapping("/{ticketUuid}")
    public CsTicketDetailResp detail(@PathVariable String ticketUuid) {
        return csTicketService.getAdminTicketDetail(ticketUuid);
    }

    @Operation(summary = "新建工单（支持关联会话） | Create Ticket")
    @PostMapping("/create")
    public CsTicketDetailResp create(@RequestBody CsTicketCreateReq req) {
        return csTicketService.createTicketFromAgent(ThreadContext.getCurrentUser(),
                req != null ? req.getSessionUuid() : null, req);
    }

    @Operation(summary = "指派工单处理人 | Assign Ticket")
    @PostMapping("/{ticketUuid}/assign")
    public CsTicketDetailResp assign(@PathVariable String ticketUuid,
                                     @RequestBody CsTicketAssignReq req) {
        return csTicketService.assignTicket(ThreadContext.getCurrentUser(), ticketUuid, req);
    }

    @Operation(summary = "更新工单状态并回推买家 | Update Ticket Status")
    @PostMapping("/{ticketUuid}/status")
    public CsTicketDetailResp updateStatus(@PathVariable String ticketUuid,
                                           @RequestBody CsTicketUpdateStatusReq req) {
        return csTicketService.updateTicketStatus(ThreadContext.getCurrentUser(), ticketUuid, req);
    }

    @Operation(summary = "坐席回复工单进展并通知买家 | Agent Reply Ticket")
    @PostMapping("/{ticketUuid}/reply")
    public CsTicketDetailResp reply(@PathVariable String ticketUuid,
                                    @RequestBody CsTicketReplyReq req) {
        return csTicketService.agentReplyTicket(ThreadContext.getCurrentUser(), ticketUuid, req);
    }

    @Operation(summary = "手动触发一次SLA超时巡检 | Trigger SLA Patrol")
    @RequireRoles({UserRoleEnum.ADMIN, UserRoleEnum.OPERATOR})
    @PostMapping("/sla/inspect")
    public Map<String, Object> inspectSla() {
        int alerted = csTicketService.inspectSlaTimeouts();
        return Map.of("alertedCount", alerted);
    }
}
