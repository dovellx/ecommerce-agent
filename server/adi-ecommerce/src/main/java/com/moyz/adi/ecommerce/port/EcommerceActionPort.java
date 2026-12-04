package com.moyz.adi.ecommerce.port;

import com.moyz.adi.ecommerce.dto.CancelOrderCmd;
import com.moyz.adi.ecommerce.dto.CreateAfterSaleCmd;
import com.moyz.adi.ecommerce.dto.EcAfterSaleDto;
import com.moyz.adi.ecommerce.dto.EcOrderDto;
import com.moyz.adi.ecommerce.dto.UpdateOrderAddressCmd;

/**
 * 面向 AI 确认执行链路与客服业务层的统一电商写操作端口（Port）。
 * <p>
 * 默认实现 {@code LocalEcommercePortAdapter} 对接本地 {@code ec_*} 模拟表；
 * 未来可平滑切换至真实 OMS/ERP/售后系统。
 * </p>
 * <p>
 * <strong>安全红线</strong>：仅在买家完成二次确认后由确定性后端服务调用，且 {@code buyerId} 必须来自服务端鉴权上下文。
 * </p>
 */
public interface EcommerceActionPort {

    EcAfterSaleDto createAfterSale(String buyerId, CreateAfterSaleCmd cmd);

    EcOrderDto cancelOrder(String buyerId, CancelOrderCmd cmd);

    EcOrderDto updateOrderShippingAddress(String buyerId, UpdateOrderAddressCmd cmd);
}
