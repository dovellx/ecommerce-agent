package com.moyz.adi.cs.action;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * 确定性写操作确认执行请求（{@code POST /cs/api/actions/confirm}）。
 */
@Data
public class CsActionConfirmReq {

    @NotBlank(message = "actionToken 不能为空")
    private String actionToken;

    /**
     * 用户决策：CONFIRM（默认）| CANCEL
     */
    private String decision = "CONFIRM";
}
