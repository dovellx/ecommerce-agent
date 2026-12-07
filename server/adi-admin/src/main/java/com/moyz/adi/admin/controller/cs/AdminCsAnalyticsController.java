package com.moyz.adi.admin.controller.cs;

import com.moyz.adi.common.annotation.RequireRoles;
import com.moyz.adi.common.enums.UserRoleEnum;
import com.moyz.adi.cs.dto.CsAnalyticsOverviewResp;
import com.moyz.adi.cs.service.CsAnalyticsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 客服运营监控大盘统计接口（ADMIN / OPERATOR）。
 */
@Tag(name = "客服运营大盘 | Admin CS Analytics Dashboard")
@RequireRoles({UserRoleEnum.ADMIN, UserRoleEnum.OPERATOR})
@RestController
@RequestMapping("/admin/cs/analytics")
public class AdminCsAnalyticsController {

    @Resource
    private CsAnalyticsService csAnalyticsService;

    @Operation(summary = "获取客服核心运营指标与趋势数据 | Get CS Operations Overview")
    @GetMapping("/overview")
    public CsAnalyticsOverviewResp overview(@RequestParam(defaultValue = "7") Integer days) {
        return csAnalyticsService.getOverview(days);
    }
}
