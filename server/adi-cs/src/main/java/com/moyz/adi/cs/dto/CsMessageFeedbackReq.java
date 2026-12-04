package com.moyz.adi.cs.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class CsMessageFeedbackReq {
    @NotBlank(message = "评价类型不能为空（LIKE/DISLIKE/NONE）")
    private String feedback;
}
