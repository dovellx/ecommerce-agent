package com.moyz.adi.admin.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.moyz.adi.common.annotation.RequireRoles;
import com.moyz.adi.common.base.ThreadContext;
import com.moyz.adi.common.dto.workflow.*;
import com.moyz.adi.common.entity.WorkflowComponent;
import com.moyz.adi.common.enums.UserRoleEnum;
import com.moyz.adi.common.service.WorkflowComponentService;
import com.moyz.adi.common.service.WorkflowService;
import com.moyz.adi.common.workflow.WorkflowStarter;
import com.moyz.adi.common.workflow.node.switcher.OperatorEnum;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.MediaType;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Tag(name = "工作流管理 | Workflow Management", description = "工作流可视化编排与管理 | Workflow Visual Design & Management")
@RequireRoles({UserRoleEnum.ADMIN, UserRoleEnum.OPERATOR})
@RestController
@RequestMapping("/admin/workflow")
@Validated
public class AdminWorkflowController {

    @Resource
    private WorkflowService workflowService;

    @Resource
    private WorkflowComponentService workflowComponentService;

    @Resource
    private WorkflowStarter workflowStarter;

    @Operation(summary = "搜索工作流 | Search Workflows")
    @PostMapping("/search")
    public Page<WorkflowResp> search(@RequestBody(required = false) WfSearchReq req,
                                     @RequestParam(defaultValue = "1") @NotNull @Min(1) Integer currentPage,
                                     @RequestParam(defaultValue = "10") @NotNull @Min(1) Integer pageSize) {
        WfSearchReq query = req != null ? req : new WfSearchReq();
        return workflowService.search(query.getTitle(), query.getIsPublic(), query.getIsEnable(), currentPage, pageSize);
    }

    @Operation(summary = "获取单个工作流完整定义（含节点与连线） | Get Workflow Detail")
    @GetMapping("/info/{uuid}")
    public WorkflowResp info(@PathVariable String uuid) {
        return workflowService.getDtoByUuid(uuid);
    }

    @Operation(summary = "新建工作流 | Create Workflow")
    @PostMapping("/add")
    public WorkflowResp add(@RequestBody @Validated WfAddReq addReq) {
        return workflowService.add(addReq.getTitle(), addReq.getRemark(), addReq.getIsPublic());
    }

    @Operation(summary = "复制工作流 | Copy Workflow")
    @PostMapping("/copy/{wfUuid}")
    public WorkflowResp copy(@PathVariable String wfUuid) {
        return workflowService.copy(wfUuid);
    }

    @Operation(summary = "保存工作流画布节点与连线 | Update Workflow Graph")
    @PostMapping("/update")
    public WorkflowResp update(@RequestBody @Validated WorkflowUpdateReq req) {
        return workflowService.update(req);
    }

    @Operation(summary = "更新工作流基础信息 | Update Workflow Base Info")
    @PostMapping("/base-info/update")
    public WorkflowResp updateBaseInfo(@RequestBody @Validated WfBaseInfoUpdateReq req) {
        return workflowService.updateBaseInfo(req.getUuid(), req.getTitle(), req.getRemark(), req.getIsPublic());
    }

    @Operation(summary = "公开/取消公开工作流 | Set Workflow Public")
    @PostMapping("/set-public/{wfUuid}")
    public void setPublic(@PathVariable String wfUuid, @RequestParam(defaultValue = "true") Boolean isPublic) {
        workflowService.setPublic(wfUuid, isPublic);
    }

    @Operation(summary = "启用/禁用工作流 | Enable/Disable Workflow")
    @PostMapping("/enable")
    public void enable(@RequestParam String uuid, @RequestParam Boolean isEnable) {
        workflowService.enable(uuid, isEnable);
    }

    @Operation(summary = "删除工作流 | Delete Workflow")
    @PostMapping("/del/{uuid}")
    public void delete(@PathVariable String uuid) {
        workflowService.softDelete(uuid);
    }

    @Operation(summary = "试运行工作流（SSE流式） | Trial Run Workflow via SSE")
    @PostMapping(value = "/run/{wfUuid}", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter sseRun(@PathVariable String wfUuid, @RequestBody WorkflowRunReq runReq) {
        return workflowStarter.streaming(ThreadContext.getCurrentUser(), wfUuid, runReq.getInputs());
    }

    @Operation(summary = "查询条件分支运算符列表 | List Switcher Operators")
    @GetMapping("/operators")
    public List<Map<String, String>> operators() {
        List<Map<String, String>> result = new ArrayList<>();
        for (OperatorEnum operator : OperatorEnum.values()) {
            result.add(Map.of("name", operator.getName(), "desc", operator.getDesc()));
        }
        return result;
    }

    @Operation(summary = "查询可用工作流节点组件清单 | List Available Workflow Components")
    @GetMapping("/component/list")
    public List<WorkflowComponent> availableComponents() {
        return workflowComponentService.listAvailable();
    }
}
