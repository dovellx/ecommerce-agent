package com.moyz.adi.cs.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;

@Data
public class CsMessageSendReq {
    /**
     * 消息类型：默认 TEXT，支持 IMAGE / AUDIO 等基础消息持久化。
     */
    private String msgType;

    @NotBlank(message = "消息内容不能为空")
    private String content;

    /**
     * 富媒体/附件载荷 JSON（可选，可包含 images / imageUrl 等字段）
     */
    private JsonNode payload;

    /**
     * 买家上传的图片 URL 或本地文件 UUID 列表（售后破损/错发多模态 Vision 看图定损用，可选）
     */
    private List<String> images = new ArrayList<>();

    /**
     * 当前咨询上下文商品 UUID（可选，自动回填至 cs_session.context_product_uuid）
     */
    private String contextProductUuid;

    /**
     * 当前咨询上下文订单号（可选，自动回填至 cs_session.context_order_no）
     */
    private String contextOrderNo;

    /**
     * 是否触发 AI 编排引擎（默认 true；仅做消息落库调试时可传 false）
     */
    private Boolean triggerAi;
}
