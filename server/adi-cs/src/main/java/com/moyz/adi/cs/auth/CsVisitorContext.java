package com.moyz.adi.cs.auth;

import com.moyz.adi.common.enums.ErrorEnum;
import com.moyz.adi.common.exception.BaseException;
import org.apache.commons.lang3.StringUtils;

/**
 * C 端访客/买家请求线程上下文（与 B 端 {@code ThreadContext.currentUser} 彻底隔离）。
 */
public final class CsVisitorContext {

    private static final ThreadLocal<CsVisitorPrincipal> CURRENT_VISITOR = new ThreadLocal<>();

    private CsVisitorContext() {
    }

    public static void setCurrentVisitor(CsVisitorPrincipal principal) {
        CURRENT_VISITOR.set(principal);
    }

    public static CsVisitorPrincipal getCurrentVisitor() {
        return CURRENT_VISITOR.get();
    }

    public static CsVisitorPrincipal requireCurrentVisitor() {
        CsVisitorPrincipal principal = CURRENT_VISITOR.get();
        if (principal == null || principal.getCustomerId() == null) {
            throw new BaseException(ErrorEnum.A_USER_NOT_AUTH.getCode(), "访客身份未认证，请先调用 /cs/api/auth/visitor 获取凭证");
        }
        return principal;
    }

    public static Long requireCurrentCustomerId() {
        return requireCurrentVisitor().getCustomerId();
    }

    public static String requireCurrentCustomerUuid() {
        return requireCurrentVisitor().getCustomerUuid();
    }

    public static String requireBoundBuyerId() {
        CsVisitorPrincipal principal = requireCurrentVisitor();
        if (StringUtils.isBlank(principal.getExternalBuyerId())) {
            throw new BaseException(ErrorEnum.A_USER_NOT_AUTH.getCode(), "当前为匿名访客，请先绑定测试买家身份后再查询订单或售后");
        }
        return principal.getExternalBuyerId().trim();
    }

    public static void clear() {
        CURRENT_VISITOR.remove();
    }
}
