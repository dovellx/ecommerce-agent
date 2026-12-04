package com.moyz.adi.cs.engine.pipeline;

import com.moyz.adi.cs.engine.CsSessionContext;
import com.moyz.adi.cs.engine.guardrail.GuardrailResult;
import com.moyz.adi.cs.engine.sop.CsAfterSaleSopEngine;
import com.moyz.adi.cs.enums.CsSkillGroupEnum;
import com.moyz.adi.cs.tool.CsToolCallRecord;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 售后维权子链路：委托 LangGraph4j {@link CsAfterSaleSopEngine} 执行多模态看图定损 + 资格校验 + 风控分流 + 确认卡生成。
 */
@Service
public class AfterSalePipeline {

    @Resource
    private CsAfterSaleSopEngine afterSaleSopEngine;

    public PipelineResult execute(CsSessionContext ctx,
                                  GuardrailResult guardrail,
                                  List<CsToolCallRecord> auditLog) {
        if (!ctx.hasBoundBuyer()) {
            return PipelineResult.builder()
                    .replyText("您当前为匿名访客身份。办理退换货、破损理赔等售后服务前，请先绑定/切换买家身份以便系统校验订单归属与售后资格。")
                    .confidenceScore(0.90)
                    .skillGroup(CsSkillGroupEnum.AFTER_SALE.getValue())
                    .build();
        }

        CsAfterSaleSopEngine.SopExecutionResult sop = afterSaleSopEngine.execute(ctx, guardrail, auditLog);
        List<PipelineResult.CardAttachment> cards = sop.getCards().stream()
                .map(c -> new PipelineResult.CardAttachment(c.getMsgType(), c.getPayload()))
                .toList();

        return PipelineResult.builder()
                .replyText(sop.getReplyText())
                .cards(cards)
                .confidenceScore(sop.getConfidenceScore())
                .requiresHumanReview(sop.isRequiresHumanReview())
                .suggestHandoff(sop.isSuggestHandoff())
                .suggestTicket(sop.isSuggestTicket())
                .handoffReason(sop.getHandoffReason())
                .resolvedOrderNo(sop.getOrderNo())
                .skillGroup(CsSkillGroupEnum.AFTER_SALE.getValue())
                .build();
    }
}
