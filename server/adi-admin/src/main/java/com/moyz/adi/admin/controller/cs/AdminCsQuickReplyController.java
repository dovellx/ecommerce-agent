package com.moyz.adi.admin.controller.cs;

import com.moyz.adi.common.annotation.RequireRoles;
import com.moyz.adi.common.base.ThreadContext;
import com.moyz.adi.common.entity.User;
import com.moyz.adi.common.enums.UserRoleEnum;
import com.moyz.adi.cs.dto.CsQuickReplyResp;
import com.moyz.adi.cs.dto.CsQuickReplySaveReq;
import com.moyz.adi.cs.service.CsQuickReplyService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 人工坐席快捷短语库 CRUD 接口（{@code ADMIN} / {@code OPERATOR} / {@code AGENT} 可访问）。
 */
@Tag(name = "B端坐席快捷短语库 | Admin CS Quick Replies")
@RequireRoles({UserRoleEnum.ADMIN, UserRoleEnum.OPERATOR, UserRoleEnum.AGENT})
@RestController
@RequestMapping("/admin/cs/quick-replies")
public class AdminCsQuickReplyController {

    @Resource
    private CsQuickReplyService csQuickReplyService;

    @Operation(summary = "查询可用快捷短语列表（全局 + 个人） | List quick replies")
    @GetMapping
    public List<CsQuickReplyResp> list(
            @RequestParam(required = false) String scope,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String keyword) {
        User user = ThreadContext.getCurrentUser();
        return csQuickReplyService.listForUser(user, scope, category, keyword);
    }

    @Operation(summary = "新增或编辑快捷短语 | Create or update quick reply")
    @PostMapping("/save")
    public CsQuickReplyResp save(@RequestBody CsQuickReplySaveReq req) {
        User user = ThreadContext.getCurrentUser();
        return csQuickReplyService.saveOrUpdate(user, req);
    }

    @Operation(summary = "删除快捷短语 | Delete quick reply")
    @PostMapping("/{uuid}/del")
    public boolean delete(@PathVariable String uuid) {
        User user = ThreadContext.getCurrentUser();
        return csQuickReplyService.softDelete(user, uuid);
    }

    @Operation(summary = "记录快捷短语使用次数 | Increment quick reply use count")
    @PostMapping("/{uuid}/use")
    public CsQuickReplyResp use(@PathVariable String uuid) {
        return csQuickReplyService.incrementUseCount(uuid);
    }
}
