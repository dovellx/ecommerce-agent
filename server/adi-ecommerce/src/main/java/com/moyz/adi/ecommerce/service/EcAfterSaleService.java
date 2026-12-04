package com.moyz.adi.ecommerce.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.moyz.adi.common.enums.ErrorEnum;
import com.moyz.adi.common.exception.BaseException;
import com.moyz.adi.common.util.JsonUtil;
import com.moyz.adi.common.util.UuidUtil;
import com.moyz.adi.ecommerce.dto.CreateAfterSaleCmd;
import com.moyz.adi.ecommerce.dto.EcAfterSaleAuditReq;
import com.moyz.adi.ecommerce.dto.EcAfterSaleDto;
import com.moyz.adi.ecommerce.dto.EcAfterSaleSearchReq;
import com.moyz.adi.ecommerce.entity.EcAfterSale;
import com.moyz.adi.ecommerce.entity.EcOrder;
import com.moyz.adi.ecommerce.enums.EcAfterSaleStatusEnum;
import com.moyz.adi.ecommerce.enums.EcAfterSaleTypeEnum;
import com.moyz.adi.ecommerce.enums.EcOrderStatusEnum;
import com.moyz.adi.ecommerce.mapper.EcAfterSaleMapper;
import com.moyz.adi.ecommerce.mapper.EcOrderMapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Slf4j
@Service
public class EcAfterSaleService extends ServiceImpl<EcAfterSaleMapper, EcAfterSale> {

    private static final DateTimeFormatter NO_DATE_FMT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    @Resource
    private EcOrderMapper ecOrderMapper;

    public Page<EcAfterSaleDto> search(EcAfterSaleSearchReq req, int currentPage, int pageSize) {
        int safePage = Math.max(1, currentPage);
        int safeSize = Math.min(100, Math.max(1, pageSize));
        LambdaQueryWrapper<EcAfterSale> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(EcAfterSale::getIsDeleted, false);
        if (req != null) {
            if (StringUtils.isNotBlank(req.getAfterSaleNo())) {
                wrapper.like(EcAfterSale::getAfterSaleNo, req.getAfterSaleNo().trim());
            }
            if (StringUtils.isNotBlank(req.getOrderNo())) {
                wrapper.like(EcAfterSale::getOrderNo, req.getOrderNo().trim());
            }
            if (StringUtils.isNotBlank(req.getBuyerId())) {
                wrapper.eq(EcAfterSale::getBuyerId, req.getBuyerId().trim());
            }
            if (StringUtils.isNotBlank(req.getType())) {
                EcAfterSaleTypeEnum type = EcAfterSaleTypeEnum.fromValue(req.getType());
                if (type != null) {
                    wrapper.eq(EcAfterSale::getType, type.getValue());
                }
            }
            if (StringUtils.isNotBlank(req.getStatus())) {
                EcAfterSaleStatusEnum status = EcAfterSaleStatusEnum.fromValue(req.getStatus());
                if (status != null) {
                    wrapper.eq(EcAfterSale::getStatus, status.getValue());
                }
            }
        }
        wrapper.orderByDesc(EcAfterSale::getCreateTime).orderByDesc(EcAfterSale::getId);

        Page<EcAfterSale> page = this.page(new Page<>(safePage, safeSize), wrapper);
        Page<EcAfterSaleDto> resp = new Page<>(page.getCurrent(), page.getSize(), page.getTotal());
        resp.setRecords(page.getRecords().stream().map(this::toDto).toList());
        return resp;
    }

    public EcAfterSaleDto getByUuid(String uuid) {
        EcAfterSale entity = findActiveByUuid(uuid);
        if (entity == null) {
            throw new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "售后单不存在: " + uuid);
        }
        return toDto(entity);
    }

    public EcAfterSaleDto getBuyerAfterSaleByNo(String buyerId, String afterSaleNo) {
        if (StringUtils.isBlank(buyerId) || StringUtils.isBlank(afterSaleNo)) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "买家标识与售后单号不能为空");
        }
        EcAfterSale entity = this.lambdaQuery()
                .eq(EcAfterSale::getAfterSaleNo, afterSaleNo.trim())
                .eq(EcAfterSale::getBuyerId, buyerId.trim())
                .eq(EcAfterSale::getIsDeleted, false)
                .one();
        if (entity == null) {
            throw new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "未找到归属当前买家的售后单: " + afterSaleNo);
        }
        return toDto(entity);
    }

    public List<EcAfterSaleDto> listByOrderNo(String orderNo) {
        if (StringUtils.isBlank(orderNo)) {
            return Collections.emptyList();
        }
        return this.lambdaQuery()
                .eq(EcAfterSale::getOrderNo, orderNo.trim())
                .eq(EcAfterSale::getIsDeleted, false)
                .orderByDesc(EcAfterSale::getCreateTime)
                .list()
                .stream()
                .map(this::toDto)
                .toList();
    }

    public List<EcAfterSaleDto> listByBuyer(String buyerId, String orderNo) {
        if (StringUtils.isBlank(buyerId)) {
            return Collections.emptyList();
        }
        LambdaQueryWrapper<EcAfterSale> wrapper = new LambdaQueryWrapper<EcAfterSale>()
                .eq(EcAfterSale::getBuyerId, buyerId.trim())
                .eq(EcAfterSale::getIsDeleted, false);
        if (StringUtils.isNotBlank(orderNo)) {
            wrapper.eq(EcAfterSale::getOrderNo, orderNo.trim());
        }
        wrapper.orderByDesc(EcAfterSale::getCreateTime).orderByDesc(EcAfterSale::getId);
        return this.list(wrapper).stream().map(this::toDto).toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public EcAfterSaleDto createForBuyer(String buyerId, CreateAfterSaleCmd cmd) {
        if (StringUtils.isBlank(buyerId)) {
            throw new BaseException(ErrorEnum.A_USER_NOT_AUTH.getCode(), "请先绑定买家身份后再申请售后");
        }
        if (cmd == null || StringUtils.isBlank(cmd.getOrderNo())) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "订单号不能为空");
        }
        EcAfterSaleTypeEnum type = EcAfterSaleTypeEnum.fromValue(cmd.getType());
        if (type == null) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "无效的售后类型: " + cmd.getType());
        }

        EcOrder order = ecOrderMapper.selectOne(new LambdaQueryWrapper<EcOrder>()
                .eq(EcOrder::getOrderNo, cmd.getOrderNo().trim())
                .eq(EcOrder::getIsDeleted, false));
        if (order == null || !buyerId.trim().equals(order.getBuyerId())) {
            throw new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "未找到归属当前买家的订单: " + cmd.getOrderNo());
        }

        EcOrderStatusEnum orderStatus = EcOrderStatusEnum.fromValue(order.getStatus());
        if (orderStatus == EcOrderStatusEnum.PENDING_PAY || orderStatus == EcOrderStatusEnum.CANCELLED) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(),
                    "当前订单状态(" + order.getStatus() + ")不支持申请售后");
        }

        BigDecimal maxRefund = order.getPayAmount() != null ? order.getPayAmount() : BigDecimal.ZERO;
        BigDecimal refundAmount;
        if (type == EcAfterSaleTypeEnum.EXCHANGE) {
            refundAmount = BigDecimal.ZERO;
        } else {
            refundAmount = cmd.getRefundAmount() != null ? cmd.getRefundAmount() : maxRefund;
            if (refundAmount.compareTo(BigDecimal.ZERO) < 0 || refundAmount.compareTo(maxRefund) > 0) {
                throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(),
                        "退款金额超出订单实付金额上限: " + maxRefund);
            }
        }

        EcAfterSale entity = new EcAfterSale();
        entity.setUuid(UuidUtil.createShort());
        entity.setAfterSaleNo("AS" + LocalDateTime.now().format(NO_DATE_FMT)
                + entity.getUuid().substring(entity.getUuid().length() - 4).toUpperCase());
        entity.setOrderId(order.getId());
        entity.setOrderUuid(order.getUuid());
        entity.setOrderNo(order.getOrderNo());
        entity.setBuyerId(order.getBuyerId());
        entity.setType(type.getValue());
        entity.setReason(StringUtils.defaultIfBlank(cmd.getReason(), "买家申请售后").trim());
        entity.setRefundAmount(refundAmount);
        entity.setEvidenceImages(toStringArrayNode(cmd.getEvidenceImages()));
        entity.setStatus(EcAfterSaleStatusEnum.PENDING_REVIEW.getValue());
        entity.setReturnTrackingNo("");
        entity.setAuditRemark("");
        entity.setAuditedBy("");
        this.save(entity);

        if (!EcOrderStatusEnum.AFTER_SALE.getValue().equals(order.getStatus())) {
            order.setStatus(EcOrderStatusEnum.AFTER_SALE.getValue());
            ecOrderMapper.updateById(order);
        }
        return toDto(entity);
    }

    @Transactional(rollbackFor = Exception.class)
    public EcAfterSaleDto audit(String uuid, EcAfterSaleAuditReq req, String auditorName) {
        EcAfterSale entity = findActiveByUuid(uuid);
        if (entity == null) {
            throw new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "售后单不存在: " + uuid);
        }
        if (req == null || StringUtils.isBlank(req.getStatus())) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "目标审核状态不能为空");
        }
        EcAfterSaleStatusEnum targetStatus = EcAfterSaleStatusEnum.fromValue(req.getStatus());
        if (targetStatus == null || targetStatus == EcAfterSaleStatusEnum.PENDING_REVIEW) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "非法审核目标状态: " + req.getStatus());
        }

        entity.setStatus(targetStatus.getValue());
        if (req.getAuditRemark() != null) {
            entity.setAuditRemark(req.getAuditRemark().trim());
        }
        if (StringUtils.isNotBlank(req.getReturnTrackingNo())) {
            entity.setReturnTrackingNo(req.getReturnTrackingNo().trim());
        }
        entity.setAuditedBy(StringUtils.defaultIfBlank(auditorName, "system"));
        entity.setAuditedAt(LocalDateTime.now());
        this.updateById(entity);

        syncOrderStatusAfterAudit(entity, targetStatus);
        return toDto(entity);
    }

    private void syncOrderStatusAfterAudit(EcAfterSale afterSale, EcAfterSaleStatusEnum targetStatus) {
        EcOrder order = ecOrderMapper.selectOne(new LambdaQueryWrapper<EcOrder>()
                .eq(EcOrder::getId, afterSale.getOrderId())
                .eq(EcOrder::getIsDeleted, false));
        if (order == null) {
            return;
        }
        if (targetStatus == EcAfterSaleStatusEnum.APPROVED || targetStatus == EcAfterSaleStatusEnum.RETURNING) {
            if (!EcOrderStatusEnum.AFTER_SALE.getValue().equals(order.getStatus())) {
                order.setStatus(EcOrderStatusEnum.AFTER_SALE.getValue());
                ecOrderMapper.updateById(order);
            }
        } else if (targetStatus == EcAfterSaleStatusEnum.REFUNDED) {
            order.setStatus(EcOrderStatusEnum.COMPLETED.getValue());
            if (order.getCompletedAt() == null) {
                order.setCompletedAt(LocalDateTime.now());
            }
            ecOrderMapper.updateById(order);
        } else if (targetStatus == EcAfterSaleStatusEnum.REJECTED
                && EcOrderStatusEnum.AFTER_SALE.getValue().equals(order.getStatus())) {
            if (order.getDeliveredAt() != null) {
                order.setStatus(EcOrderStatusEnum.DELIVERED.getValue());
            } else if (order.getShippedAt() != null) {
                order.setStatus(EcOrderStatusEnum.SHIPPED.getValue());
            } else if (order.getPaidAt() != null) {
                order.setStatus(EcOrderStatusEnum.PAID_UNSHIPPED.getValue());
            }
            ecOrderMapper.updateById(order);
        }
    }

    public EcAfterSale findActiveByUuid(String uuid) {
        if (StringUtils.isBlank(uuid)) {
            return null;
        }
        return this.lambdaQuery()
                .eq(EcAfterSale::getUuid, uuid.trim())
                .eq(EcAfterSale::getIsDeleted, false)
                .one();
    }

    public EcAfterSaleDto toDto(EcAfterSale entity) {
        EcAfterSaleDto dto = new EcAfterSaleDto();
        dto.setUuid(entity.getUuid());
        dto.setAfterSaleNo(entity.getAfterSaleNo());
        dto.setOrderUuid(entity.getOrderUuid());
        dto.setOrderNo(entity.getOrderNo());
        dto.setBuyerId(entity.getBuyerId());
        dto.setType(entity.getType());
        dto.setReason(entity.getReason());
        dto.setRefundAmount(entity.getRefundAmount());
        dto.setEvidenceImages(parseStringList(entity.getEvidenceImages()));
        dto.setStatus(entity.getStatus());
        dto.setReturnTrackingNo(entity.getReturnTrackingNo());
        dto.setAuditRemark(entity.getAuditRemark());
        dto.setAuditedBy(entity.getAuditedBy());
        dto.setAuditedAt(entity.getAuditedAt());
        dto.setCreateTime(entity.getCreateTime());
        dto.setUpdateTime(entity.getUpdateTime());
        return dto;
    }

    private List<String> parseStringList(JsonNode node) {
        List<String> list = new ArrayList<>();
        if (node != null && node.isArray()) {
            for (JsonNode item : node) {
                if (item != null && !item.isNull()) {
                    list.add(item.asText());
                }
            }
        }
        return list;
    }

    private ArrayNode toStringArrayNode(List<String> items) {
        ArrayNode array = JsonUtil.createArrayNode();
        if (items != null) {
            for (String item : items) {
                if (StringUtils.isNotBlank(item)) {
                    array.add(item.trim());
                }
            }
        }
        return array;
    }
}
