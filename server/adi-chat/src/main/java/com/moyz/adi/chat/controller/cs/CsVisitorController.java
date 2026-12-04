package com.moyz.adi.chat.controller.cs;

import com.moyz.adi.cs.dto.CsBindBuyerReq;
import com.moyz.adi.cs.dto.CsBotPublicResp;
import com.moyz.adi.cs.dto.CsDemoBuyerResp;
import com.moyz.adi.cs.dto.CsVisitorResp;
import com.moyz.adi.cs.service.CsBotService;
import com.moyz.adi.cs.service.CsCustomerService;
import com.moyz.adi.cs.service.CsVisitorAuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "C端访客身份与演示买家切换 | CS Visitor & Demo Buyer Switch")
@RestController
@RequestMapping("/cs/api/visitor")
public class CsVisitorController {

    @Resource
    private CsVisitorAuthService csVisitorAuthService;

    @Resource
    private CsCustomerService csCustomerService;

    @Resource
    private CsBotService csBotService;

    @Operation(summary = "获取当前访客/买家信息 | Get current visitor profile")
    @GetMapping("/me")
    public CsVisitorResp me() {
        return csVisitorAuthService.getCurrentVisitorInfo();
    }

    @Operation(summary = "获取演示测试买家列表 | List demo test buyers")
    @GetMapping("/demo-buyers")
    public List<CsDemoBuyerResp> listDemoBuyers() {
        return csCustomerService.listDemoBuyers();
    }

    @Operation(summary = "绑定或切换外部电商买家ID（演示环境） | Bind or switch external buyer id")
    @PostMapping("/bind-buyer")
    public CsVisitorResp bindBuyer(@RequestBody(required = false) CsBindBuyerReq req) {
        return csVisitorAuthService.bindExternalBuyer(req);
    }

    @Operation(summary = "获取默认启用客服机器人公开信息 | Get default enabled CS bot public info")
    @GetMapping("/bot/default")
    public CsBotPublicResp defaultBot() {
        return csBotService.toPublicResp(csBotService.getDefaultEnabledBot());
    }
}
