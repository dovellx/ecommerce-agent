package com.moyz.adi.admin.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.moyz.adi.common.annotation.RequireRoles;
import com.moyz.adi.common.base.ThreadContext;
import com.moyz.adi.common.dto.workflow.WfRuntimeNodeDto;
import com.moyz.adi.common.dto.workflow.WfRuntimeResp;
import com.moyz.adi.common.dto.workflow.WorkflowResumeReq;
import com.moyz.adi.common.enums.UserRoleEnum;
import com.moyz.adi.common.service.WorkflowRuntimeService;
import com.moyz.adi.common.workflow.WorkflowStarter;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.MediaType;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;

@Tag(name = "工作流运行日志 | Admin Workflow Runtime Management")
@RequireRoles({UserRoleEnum.ADMIN, UserRoleEnum.OPERATOR})
@RestController
@RequestMapping("/admin/workflow/runtime")
@Validated
public class AdminWorkflowRuntimeController {

    @Resource
    private WorkflowRuntimeService workflowRuntimeService;

    @Resource
    private WorkflowStarter workflowStarter;

    @Operation(summary = "人工反馈恢复执行（SSE流式） | Resume Workflow Runtime via SSE")
    @PostMapping(value = "/resume/{runtimeUuid}", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter resume(@PathVariable String runtimeUuid, @RequestBody WorkflowResumeReq resumeReq) {
        return workflowStarter.resume(ThreadContext.getCurrentUser(), runtimeUuid, resumeReq.getFeedbackContent());
    }

    @Operation(summary = "分页查询工作流试运行日志 | Page Workflow Runtimes")
    @GetMapping("/page")
    public Page<WfRuntimeResp> page(@RequestParam String wfUuid,
                                    @RequestParam(defaultValue = "1") @NotNull @Min(1) Integer currentPage,
                                    @RequestParam(defaultValue = "10") @NotNull @Min(1) Integer pageSize) {
        return workflowRuntimeService.page(wfUuid, currentPage, pageSize);
    }

    @Operation(summary = "查询某次运行的节点明细 | List Runtime Nodes")
    @GetMapping("/nodes/{runtimeUuid}")
    public List<WfRuntimeNodeDto> listByRuntimeUuid(@PathVariable String runtimeUuid) {
        return workflowRuntimeService.listByRuntimeUuid(runtimeUuid);
    }

    @Operation(summary = "清空工作流运行日志 | Clear Workflow Runtimes")
    @PostMapping("/clear")
    public boolean clear(@RequestParam(defaultValue = "") String wfUuid) {
        return workflowRuntimeService.deleteAll(wfUuid);
    }

    @Operation(summary = "删除单条运行日志 | Delete Workflow Runtime")
    @PostMapping("/del/{wfRuntimeUuid}")
    public boolean delete(@PathVariable String wfRuntimeUuid) {
        return workflowRuntimeService.softDelete(wfRuntimeUuid);
    }
}
