package com.moyz.adi.chat.controller.cs;

import com.moyz.adi.cs.action.CsActionConfirmReq;
import com.moyz.adi.cs.action.CsActionConfirmResp;
import com.moyz.adi.cs.action.CsActionConfirmService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * C 端写操作确定性二次确认接口（退换货 / 取消订单 / 修改收货地址）。
 * <p>
 * 经 {@code CsVisitorAuthFilter} 鉴权，由 {@link CsActionConfirmService} 强制校验买家身份归属与幂等性后落库。
 * </p>
 */
@Tag(name = "C端客服写操作确认执行 | CS Action Confirmation")
@Validated
@RestController
@RequestMapping("/cs/api/actions")
public class CsActionController {

    @Resource
    private CsActionConfirmService csActionConfirmService;

    @Operation(summary = "确定性确认或取消待执行写操作（幂等） | Deterministically confirm or cancel pending action")
    @PostMapping("/confirm")
    public CsActionConfirmResp confirmAction(@Valid @RequestBody CsActionConfirmReq req) {
        return csActionConfirmService.confirmAction(req);
    }
}
