package com.moyz.adi.cs.engine.sop;

import org.bsc.langgraph4j.state.AgentState;

import java.util.Map;

/**
 * LangGraph4j 售后标准 SOP 状态图状态载体。
 */
public class AfterSaleSopState extends AgentState {

    public static final String KEY_ORDER_NO = "orderNo";
    public static final String KEY_AFTER_SALE_TYPE = "afterSaleType";
    public static final String KEY_REASON = "reason";
    public static final String KEY_HAS_IMAGES = "hasImages";
    public static final String KEY_VISION_SUMMARY = "visionSummary";
    public static final String KEY_VISION_ISSUE_TYPE = "visionIssueType";
    public static final String KEY_VISION_MODEL_USED = "visionModelUsed";
    public static final String KEY_ELIGIBILITY_STATUS = "eligibilityStatus"; // NEED_ORDER | INELIGIBLE | HIGH_RISK | ELIGIBLE
    public static final String KEY_RISK_SUMMARY = "riskSummary";
    public static final String KEY_ACTION_TOKEN = "actionToken";
    public static final String KEY_REPLY_TEXT = "replyText";
    public static final String KEY_WORKFLOW_EXECUTED = "workflowExecuted";
    public static final String KEY_REQUIRES_HUMAN_REVIEW = "requiresHumanReview";
    public static final String KEY_SUGGEST_HANDOFF = "suggestHandoff";
    public static final String KEY_SUGGEST_TICKET = "suggestTicket";

    public AfterSaleSopState(Map<String, Object> initData) {
        super(initData);
    }

    public String getString(String key) {
        Object v = data().get(key);
        return v != null ? v.toString() : "";
    }

    public boolean getBoolean(String key) {
        Object v = data().get(key);
        if (v instanceof Boolean b) {
            return b;
        }
        return v != null && Boolean.parseBoolean(v.toString());
    }
}
