package com.moyz.adi.cs.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class CsSessionCsatReq {
    @NotNull(message = "满意度评分不能为空")
    @Min(value = 1, message = "满意度评分范围为 1~5")
    @Max(value = 5, message = "满意度评分范围为 1~5")
    private Integer score;

    private String comment;
}
