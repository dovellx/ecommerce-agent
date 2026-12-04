package com.moyz.adi.ecommerce.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.moyz.adi.common.enums.ErrorEnum;
import com.moyz.adi.common.exception.BaseException;
import com.moyz.adi.ecommerce.dto.AfterSaleEligibilityResult;
import com.moyz.adi.ecommerce.dto.CancelOrderCmd;
import com.moyz.adi.ecommerce.dto.EcAfterSaleDto;
import com.moyz.adi.ecommerce.dto.EcLogisticsAdvanceReq;
import com.moyz.adi.ecommerce.dto.EcLogisticsDto;
import com.moyz.adi.ecommerce.dto.EcOrderDto;
import com.moyz.adi.ecommerce.dto.EcOrderItemDto;
import com.moyz.adi.ecommerce.dto.EcOrderSearchReq;
import com.moyz.adi.ecommerce.dto.EcOrderStatusUpdateReq;
import com.moyz.adi.ecommerce.dto.UpdateOrderAddressCmd;
import com.moyz.adi.ecommerce.entity.EcLogistics;
import com.moyz.adi.ecommerce.entity.EcOrder;
import com.moyz.adi.ecommerce.entity.EcOrderItem;
import com.moyz.adi.ecommerce.entity.EcProduct;
import com.moyz.adi.ecommerce.entity.EcProductSku;
import com.moyz.adi.ecommerce.enums.EcAfterSaleTypeEnum;
import com.moyz.adi.ecommerce.enums.EcLogisticsStatusEnum;
import com.moyz.adi.ecommerce.enums.EcOrderStatusEnum;
import com.moyz.adi.ecommerce.mapper.EcOrderItemMapper;
import com.moyz.adi.ecommerce.mapper.EcOrderMapper;
import com.moyz.adi.ecommerce.mapper.EcProductMapper;
import com.moyz.adi.ecommerce.mapper.EcProductSkuMapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
public class EcOrderService extends ServiceImpl<EcOrderMapper, EcOrder> {

    public static final BigDecimal HIGH_VALUE_REFUND_THRESHOLD = new BigDecimal("500.00");

    @Resource
    private EcOrderItemMapper ecOrderItemMapper;

    @Resource
    private EcProductMapper ecProductMapper;

    @Resource
    private EcProductSkuMapper ecProductSkuMapper;

    @Resource
    private EcLogisticsService ecLogisticsService;

    @Resource
    private EcAfterSaleService ecAfterSaleService;

    public Page<EcOrderDto> search(EcOrderSearchReq req, int currentPage, int pageSize) {
        int safePage = Math.max(1, currentPage);
        int safeSize = Math.min(100, Math.max(1, pageSize));
        LambdaQueryWrapper<EcOrder> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(EcOrder::getIsDeleted, false);
        if (req != null) {
            if (StringUtils.isNotBlank(req.getOrderNo())) {
                wrapper.like(EcOrder::getOrderNo, req.getOrderNo().trim());
            }
            if (StringUtils.isNotBlank(req.getBuyerId())) {
                wrapper.eq(EcOrder::getBuyerId, req.getBuyerId().trim());
            }
            if (StringUtils.isNotBlank(req.getStatus())) {
                EcOrderStatusEnum status = EcOrderStatusEnum.fromValue(req.getStatus());
                if (status != null) {
                    wrapper.eq(EcOrder::getStatus, status.getValue());
                }
            }
            if (StringUtils.isNotBlank(req.getReceiverPhone())) {
                wrapper.like(EcOrder::getReceiverPhone, req.getReceiverPhone().trim());
            }
        }
        wrapper.orderByDesc(EcOrder::getCreateTime).orderByDesc(EcOrder::getId);

        Page<EcOrder> entityPage = this.page(new Page<>(safePage, safeSize), wrapper);
        List<EcOrder> orders = entityPage.getRecords();
        Map<Long, List<EcOrderItem>> itemsMap = loadItemsByOrderIds(orders.stream().map(EcOrder::getId).toList());
        Map<String, EcLogisticsDto> logisticsMap = loadLogisticsByOrderNos(orders.stream().map(EcOrder::getOrderNo).toList());

        Page<EcOrderDto> result = new Page<>(entityPage.getCurrent(), entityPage.getSize(), entityPage.getTotal());
        result.setRecords(orders.stream()
                .map(o -> toDto(o, itemsMap.getOrDefault(o.getId(), Collections.emptyList()),
                        logisticsMap.get(o.getOrderNo()), Collections.emptyList()))
                .toList());
        return result;
    }

    public EcOrderDto getDetailByUuid(String orderUuid) {
        EcOrder order = findActiveByUuid(orderUuid);
        if (order == null) {
            throw new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "订单不存在: " + orderUuid);
        }
        return assembleDetail(order);
    }

    public EcOrderDto getBuyerOrderDetail(String buyerId, String orderNo) {
        EcOrder order = requireOwnedOrder(buyerId, orderNo);
        return assembleDetail(order);
    }

    public EcLogisticsDto getBuyerLogistics(String buyerId, String orderNo) {
        EcOrder order = requireOwnedOrder(buyerId, orderNo);
        EcLogisticsDto logistics = ecLogisticsService.getDtoByOrderNo(order.getOrderNo());
        if (logistics == null) {
            throw new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "订单 " + order.getOrderNo() + " 尚未发货，暂无物流信息");
        }
        return logistics;
    }

    public AfterSaleEligibilityResult checkAfterSaleEligibility(String buyerId,
                                                                String orderNo,
                                                                EcAfterSaleTypeEnum type,
                                                                BigDecimal requestedRefundAmount) {
        EcOrder order = requireOwnedOrder(buyerId, orderNo);
        List<EcOrderItem> items = listItemsByOrderId(order.getId());
        EcOrderStatusEnum status = EcOrderStatusEnum.fromValue(order.getStatus());

        List<String> reasons = new ArrayList<>();
        boolean eligible = true;
        boolean requiresHumanReview = false;

        if (status == EcOrderStatusEnum.PENDING_PAY || status == EcOrderStatusEnum.CANCELLED) {
            eligible = false;
            reasons.add("订单处于 " + order.getStatus() + " 状态，无法申请售后");
        }

        boolean support7Day = items.isEmpty() || items.stream()
                .allMatch(item -> !Boolean.FALSE.equals(item.getSupport7dayReturn()));
        if (!support7Day && type == EcAfterSaleTypeEnum.RETURN_REFUND) {
            requiresHumanReview = true;
            reasons.add("订单包含不支持7天无理由退货的商品（如生鲜/拆封个护），需核验质量或破损凭证并由人工复核");
        }

        boolean within7Days = true;
        if (order.getDeliveredAt() != null) {
            long days = Duration.between(order.getDeliveredAt(), LocalDateTime.now()).toDays();
            within7Days = days <= 7;
            if (!within7Days) {
                requiresHumanReview = true;
                reasons.add("订单签收已超过7天（已签收 " + days + " 天），超出自助无理由退换期，需转人工核实");
            }
        }

        BigDecimal maxRefund = order.getPayAmount() != null ? order.getPayAmount() : BigDecimal.ZERO;
        BigDecimal effectiveRefund = requestedRefundAmount != null ? requestedRefundAmount : maxRefund;
        if (effectiveRefund.compareTo(maxRefund) > 0) {
            eligible = false;
            reasons.add("申请退款金额超出订单实付金额上限 " + maxRefund);
        }

        boolean highValue = effectiveRefund.compareTo(HIGH_VALUE_REFUND_THRESHOLD) > 0;
        if (highValue) {
            requiresHumanReview = true;
            reasons.add("涉及高额退款（>" + HIGH_VALUE_REFUND_THRESHOLD + "元），触发高风险规则需人工坐席/工单复核");
        }

        return AfterSaleEligibilityResult.builder()
                .orderNo(order.getOrderNo())
                .orderStatus(order.getStatus())
                .eligible(eligible)
                .within7Days(within7Days)
                .support7DayReturn(support7Day)
                .highValueOrder(highValue)
                .requiresHumanReview(requiresHumanReview)
                .maxRefundAmount(maxRefund)
                .reasons(reasons)
                .build();
    }

    @Transactional(rollbackFor = Exception.class)
    public EcOrderDto adminUpdateStatus(String orderUuid, EcOrderStatusUpdateReq req) {
        EcOrder order = findActiveByUuid(orderUuid);
        if (order == null) {
            throw new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "订单不存在: " + orderUuid);
        }
        EcOrderStatusEnum target = EcOrderStatusEnum.fromValue(req != null ? req.getStatus() : null);
        if (target == null) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "无效的订单状态");
        }

        LocalDateTime now = LocalDateTime.now();
        order.setStatus(target.getValue());
        switch (target) {
            case PAID_UNSHIPPED -> {
                if (order.getPaidAt() == null) {
                    order.setPaidAt(now);
                }
            }
            case SHIPPED -> {
                if (order.getPaidAt() == null) {
                    order.setPaidAt(now);
                }
                if (order.getShippedAt() == null) {
                    order.setShippedAt(now);
                }
                ecLogisticsService.ensureLogisticsForShippedOrder(
                        order, req.getCarrierCode(), req.getCarrierName(), req.getTrackingNo());
            }
            case DELIVERED -> {
                if (order.getPaidAt() == null) {
                    order.setPaidAt(now);
                }
                if (order.getShippedAt() == null) {
                    order.setShippedAt(now);
                }
                order.setDeliveredAt(now);
                EcLogistics logistics = ecLogisticsService.findActiveByOrderNo(order.getOrderNo());
                if (logistics != null && !EcLogisticsStatusEnum.DELIVERED.getValue().equals(logistics.getStatus())) {
                    EcLogisticsAdvanceReq adv = new EcLogisticsAdvanceReq();
                    adv.setStatus(EcLogisticsStatusEnum.DELIVERED.getValue());
                    adv.setDescription(StringUtils.defaultIfBlank(req.getRemark(), "管理后台快捷切换为已签收"));
                    ecLogisticsService.advanceLogisticsByOrderUuid(order.getUuid(), adv);
                }
            }
            case COMPLETED -> {
                if (order.getDeliveredAt() == null) {
                    order.setDeliveredAt(now);
                }
                order.setCompletedAt(now);
            }
            case CANCELLED -> {
                order.setCancelledAt(now);
                if (StringUtils.isNotBlank(req.getRemark())) {
                    order.setCancelReason(req.getRemark().trim());
                }
            }
            case PENDING_PAY, AFTER_SALE -> {
                // Keep existing timestamps intact
            }
        }
        this.updateById(order);
        return assembleDetail(order);
    }

    @Transactional(rollbackFor = Exception.class)
    public EcOrderDto cancelOrderForBuyer(String buyerId, CancelOrderCmd cmd) {
        if (cmd == null || StringUtils.isBlank(cmd.getOrderNo())) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "订单号不能为空");
        }
        EcOrder order = requireOwnedOrder(buyerId, cmd.getOrderNo());
        EcOrderStatusEnum current = EcOrderStatusEnum.fromValue(order.getStatus());
        if (current != EcOrderStatusEnum.PENDING_PAY && current != EcOrderStatusEnum.PAID_UNSHIPPED) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(),
                    "订单已发货或已完成（当前状态: " + order.getStatus() + "），无法直接取消，请申请拦件或售后");
        }

        order.setStatus(EcOrderStatusEnum.CANCELLED.getValue());
        order.setCancelReason(StringUtils.defaultIfBlank(cmd.getReason(), "买家主动取消订单").trim());
        order.setCancelledAt(LocalDateTime.now());
        this.updateById(order);

        restoreStockForOrder(order.getId());
        return assembleDetail(order);
    }

    @Transactional(rollbackFor = Exception.class)
    public EcOrderDto updateShippingAddressForBuyer(String buyerId, UpdateOrderAddressCmd cmd) {
        if (cmd == null || StringUtils.isBlank(cmd.getOrderNo())) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "订单号不能为空");
        }
        EcOrder order = requireOwnedOrder(buyerId, cmd.getOrderNo());
        EcOrderStatusEnum current = EcOrderStatusEnum.fromValue(order.getStatus());
        if (current != EcOrderStatusEnum.PENDING_PAY && current != EcOrderStatusEnum.PAID_UNSHIPPED) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(),
                    "订单已发货（当前状态: " + order.getStatus() + "），无法直接修改收货地址");
        }
        if (StringUtils.isBlank(cmd.getShippingAddress())) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "新收货地址不能为空");
        }
        if (StringUtils.isNotBlank(cmd.getReceiverName())) {
            order.setReceiverName(cmd.getReceiverName().trim());
        }
        if (StringUtils.isNotBlank(cmd.getReceiverPhone())) {
            order.setReceiverPhone(cmd.getReceiverPhone().trim());
        }
        order.setShippingAddress(cmd.getShippingAddress().trim());
        this.updateById(order);
        return assembleDetail(order);
    }

    public EcOrder requireOwnedOrder(String buyerId, String orderNo) {
        if (StringUtils.isBlank(buyerId)) {
            throw new BaseException(ErrorEnum.A_USER_NOT_AUTH.getCode(), "未绑定买家身份，禁止查询或操作订单");
        }
        if (StringUtils.isBlank(orderNo)) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "订单号不能为空");
        }
        EcOrder order = this.lambdaQuery()
                .eq(EcOrder::getOrderNo, orderNo.trim())
                .eq(EcOrder::getIsDeleted, false)
                .one();
        if (order == null || !buyerId.trim().equals(order.getBuyerId())) {
            throw new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "未找到归属当前买家的订单: " + orderNo);
        }
        return order;
    }

    public EcOrder findActiveByUuid(String uuid) {
        if (StringUtils.isBlank(uuid)) {
            return null;
        }
        return this.lambdaQuery()
                .eq(EcOrder::getUuid, uuid.trim())
                .eq(EcOrder::getIsDeleted, false)
                .one();
    }

    private EcOrderDto assembleDetail(EcOrder order) {
        List<EcOrderItem> items = listItemsByOrderId(order.getId());
        EcLogisticsDto logistics = ecLogisticsService.getDtoByOrderNo(order.getOrderNo());
        List<EcAfterSaleDto> afterSales = ecAfterSaleService.listByOrderNo(order.getOrderNo());
        return toDto(order, items, logistics, afterSales);
    }

    private void restoreStockForOrder(Long orderId) {
        List<EcOrderItem> items = listItemsByOrderId(orderId);
        for (EcOrderItem item : items) {
            int qty = item.getQuantity() != null ? item.getQuantity() : 0;
            if (qty <= 0) {
                continue;
            }
            if (item.getSkuId() != null && item.getSkuId() > 0) {
                EcProductSku sku = ecProductSkuMapper.selectById(item.getSkuId());
                if (sku != null && !Boolean.TRUE.equals(sku.getIsDeleted())) {
                    sku.setStock((sku.getStock() != null ? sku.getStock() : 0) + qty);
                    ecProductSkuMapper.updateById(sku);
                }
            }
            if (item.getProductId() != null && item.getProductId() > 0) {
                EcProduct product = ecProductMapper.selectById(item.getProductId());
                if (product != null && !Boolean.TRUE.equals(product.getIsDeleted())) {
                    product.setStock((product.getStock() != null ? product.getStock() : 0) + qty);
                    ecProductMapper.updateById(product);
                }
            }
        }
    }

    private List<EcOrderItem> listItemsByOrderId(Long orderId) {
        if (orderId == null || orderId <= 0) {
            return Collections.emptyList();
        }
        return ecOrderItemMapper.selectList(new LambdaQueryWrapper<EcOrderItem>()
                .eq(EcOrderItem::getOrderId, orderId)
                .eq(EcOrderItem::getIsDeleted, false)
                .orderByAsc(EcOrderItem::getId));
    }

    private Map<Long, List<EcOrderItem>> loadItemsByOrderIds(List<Long> orderIds) {
        if (orderIds == null || orderIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<EcOrderItem> items = ecOrderItemMapper.selectList(new LambdaQueryWrapper<EcOrderItem>()
                .in(EcOrderItem::getOrderId, orderIds)
                .eq(EcOrderItem::getIsDeleted, false)
                .orderByAsc(EcOrderItem::getId));
        Map<Long, List<EcOrderItem>> grouped = new HashMap<>();
        for (EcOrderItem item : items) {
            grouped.computeIfAbsent(item.getOrderId(), k -> new ArrayList<>()).add(item);
        }
        return grouped;
    }

    private Map<String, EcLogisticsDto> loadLogisticsByOrderNos(List<String> orderNos) {
        if (orderNos == null || orderNos.isEmpty()) {
            return Collections.emptyMap();
        }
        List<EcLogistics> list = ecLogisticsService.lambdaQuery()
                .in(EcLogistics::getOrderNo, orderNos)
                .eq(EcLogistics::getIsDeleted, false)
                .list();
        Map<String, EcLogisticsDto> map = new HashMap<>();
        for (EcLogistics l : list) {
            map.put(l.getOrderNo(), ecLogisticsService.toDto(l));
        }
        return map;
    }

    public EcOrderDto toDto(EcOrder entity,
                            List<EcOrderItem> items,
                            EcLogisticsDto logistics,
                            List<EcAfterSaleDto> afterSales) {
        EcOrderDto dto = new EcOrderDto();
        dto.setUuid(entity.getUuid());
        dto.setOrderNo(entity.getOrderNo());
        dto.setBuyerId(entity.getBuyerId());
        dto.setStatus(entity.getStatus());
        dto.setTotalAmount(entity.getTotalAmount());
        dto.setPayAmount(entity.getPayAmount());
        dto.setReceiverName(entity.getReceiverName());
        dto.setReceiverPhone(entity.getReceiverPhone());
        dto.setShippingAddress(entity.getShippingAddress());
        dto.setBuyerRemark(entity.getBuyerRemark());
        dto.setCancelReason(entity.getCancelReason());
        dto.setPaidAt(entity.getPaidAt());
        dto.setShippedAt(entity.getShippedAt());
        dto.setDeliveredAt(entity.getDeliveredAt());
        dto.setCompletedAt(entity.getCompletedAt());
        dto.setCancelledAt(entity.getCancelledAt());
        dto.setCreateTime(entity.getCreateTime());
        dto.setUpdateTime(entity.getUpdateTime());
        if (items != null) {
            dto.setItems(items.stream().map(this::toItemDto).toList());
        }
        dto.setLogistics(logistics);
        if (afterSales != null) {
            dto.setAfterSales(afterSales);
        }
        return dto;
    }

    private EcOrderItemDto toItemDto(EcOrderItem item) {
        EcOrderItemDto dto = new EcOrderItemDto();
        dto.setUuid(item.getUuid());
        dto.setOrderUuid(item.getOrderUuid());
        dto.setOrderNo(item.getOrderNo());
        dto.setProductUuid(item.getProductUuid());
        dto.setSkuUuid(item.getSkuUuid());
        dto.setProductTitle(item.getProductTitle());
        dto.setSkuName(item.getSkuName());
        dto.setSkuSpecs(item.getSkuSpecs());
        dto.setImageUrl(item.getImageUrl());
        dto.setUnitPrice(item.getUnitPrice());
        dto.setQuantity(item.getQuantity());
        dto.setSubtotalAmount(item.getSubtotalAmount());
        dto.setSupport7dayReturn(item.getSupport7dayReturn());
        return dto;
    }
}
