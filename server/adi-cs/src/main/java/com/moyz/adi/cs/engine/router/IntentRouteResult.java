package com.moyz.adi.cs.engine.router;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * L3 意图路由判定结果。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class IntentRouteResult {
    private CsIntentEnum intent;
    private double confidence;
    private String reason;
    private boolean usedFastModel;
    private String routerModelName;
}
