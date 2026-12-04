package com.moyz.adi.chat.controller.cs;

import com.moyz.adi.cs.dto.CsVisitorAuthReq;
import com.moyz.adi.cs.dto.CsVisitorResp;
import com.moyz.adi.cs.service.CsVisitorAuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "C端访客免注册鉴权 | CS Visitor Auth")
@RestController
@RequestMapping("/cs/api/auth")
public class CsAuthController {

    @Resource
    private CsVisitorAuthService csVisitorAuthService;

    @Operation(summary = "签发或续期访客令牌 | Issue or resume visitor token")
    @PostMapping("/visitor")
    public CsVisitorResp issueVisitorToken(@RequestBody(required = false) CsVisitorAuthReq req) {
        return csVisitorAuthService.issueOrResumeVisitor(req);
    }
}
