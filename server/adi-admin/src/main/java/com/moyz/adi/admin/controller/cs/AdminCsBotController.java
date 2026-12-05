package com.moyz.adi.admin.controller.cs;

import com.moyz.adi.common.annotation.RequireRoles;
import com.moyz.adi.common.enums.UserRoleEnum;
import com.moyz.adi.cs.dto.CsBotAdminResp;
import com.moyz.adi.cs.dto.CsBotSaveReq;
import com.moyz.adi.cs.service.CsBotService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * B 端客服机器人与策略配置中心 CRUD 接口（ADMIN / OPERATOR）。
 */
@Tag(name = "管理端-客服机器人与策略配置中心 | Admin CS Bot & Policy Config Center")
@RequireRoles({UserRoleEnum.ADMIN, UserRoleEnum.OPERATOR})
@Validated
@RestController
@RequestMapping("/admin/cs/bots")
public class AdminCsBotController {

    @Resource
    private CsBotService csBotService;

    @Operation(summary = "查询全部客服机器人配置列表 | List all CS bots")
    @GetMapping
    public List<CsBotAdminResp> list() {
        return csBotService.listAllAdminBots();
    }

    @Operation(summary = "查询单个客服机器人详情 | Get CS bot detail by uuid")
    @GetMapping("/{botUuid}")
    public CsBotAdminResp detail(@PathVariable String botUuid) {
        return csBotService.getAdminBotByUuid(botUuid);
    }

    @Operation(summary = "新增或保存客服机器人配置 | Create or update CS bot")
    @PostMapping("/save")
    public CsBotAdminResp save(@Valid @RequestBody CsBotSaveReq req) {
        return csBotService.saveOrUpdateBot(req);
    }

    @Operation(summary = "启用或禁用客服机器人 | Enable or disable CS bot")
    @PostMapping("/{botUuid}/enable")
    public CsBotAdminResp enable(@PathVariable String botUuid, @RequestParam @NotNull Boolean isEnable) {
        return csBotService.setBotEnabled(botUuid, isEnable);
    }

    @Operation(summary = "设为默认客服机器人 | Set CS bot as default")
    @PostMapping("/{botUuid}/default")
    public CsBotAdminResp setDefault(@PathVariable String botUuid) {
        return csBotService.setDefaultBot(botUuid);
    }

    @Operation(summary = "删除客服机器人 | Soft delete CS bot")
    @PostMapping("/{botUuid}/del")
    public boolean delete(@PathVariable String botUuid) {
        return csBotService.softDeleteBot(botUuid);
    }
}
