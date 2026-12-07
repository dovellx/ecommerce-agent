package com.moyz.adi.cs.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CsPromoteFaqReq {

    /**
     * 目标知识库 UUID（可选；为空时自动选择默认客服机器人绑定的首个知识库）
     */
    private String kbUuid;

    /**
     * 目标 QA 文档 UUID（可选；为空时自动定位或创建该知识库下的 QA 沉淀文档）
     */
    private String docUuid;

    private String question;

    private List<String> extraQuestions;

    private String answer;

    private String sourceSessionUuid;

    private String sourceMessageUuid;
}
