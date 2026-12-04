package com.moyz.adi.ecommerce.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.moyz.adi.common.enums.ErrorEnum;
import com.moyz.adi.common.exception.BaseException;
import com.moyz.adi.common.util.JsonUtil;
import com.moyz.adi.common.util.UuidUtil;
import com.moyz.adi.ecommerce.dto.EcLogisticsAdvanceReq;
import com.moyz.adi.ecommerce.dto.EcLogisticsDto;
import com.moyz.adi.ecommerce.dto.EcLogisticsTrackItem;
import com.moyz.adi.ecommerce.entity.EcLogistics;
import com.moyz.adi.ecommerce.entity.EcOrder;
import com.moyz.adi.ecommerce.enums.EcLogisticsStatusEnum;
import com.moyz.adi.ecommerce.enums.EcOrderStatusEnum;
import com.moyz.adi.ecommerce.mapper.EcLogisticsMapper;
import com.moyz.adi.ecommerce.mapper.EcOrderMapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

@Slf4j
@Service
public class EcLogisticsService extends ServiceImpl<EcLogisticsMapper, EcLogistics> {

    private static final DateTimeFormatter TRACK_TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Resource
    private EcOrderMapper ecOrderMapper;

    public EcLogistics findActiveByOrderNo(String orderNo) {
        if (StringUtils.isBlank(orderNo)) {
            return null;
        }
        return this.lambdaQuery()
                .eq(EcLogistics::getOrderNo, orderNo.trim())
                .eq(EcLogistics::getIsDeleted, false)
                .one();
    }

    public EcLogistics findActiveByOrderUuid(String orderUuid) {
        if (StringUtils.isBlank(orderUuid)) {
            return null;
        }
        return this.lambdaQuery()
                .eq(EcLogistics::getOrderUuid, orderUuid.trim())
                .eq(EcLogistics::getIsDeleted, false)
                .one();
    }

    public EcLogisticsDto getDtoByOrderNo(String orderNo) {
        EcLogistics logistics = findActiveByOrderNo(orderNo);
        return logistics == null ? null : toDto(logistics);
    }

    public EcLogisticsDto getDtoByOrderUuid(String orderUuid) {
        EcLogistics logistics = findActiveByOrderUuid(orderUuid);
        if (logistics == null) {
            throw new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "该订单暂无物流记录");
        }
        return toDto(logistics);
    }

    @Transactional(rollbackFor = Exception.class)
    public EcLogistics ensureLogisticsForShippedOrder(EcOrder order,
                                                      String carrierCode,
                                                      String carrierName,
                                                      String trackingNo) {
        EcLogistics existing = findActiveByOrderNo(order.getOrderNo());
        if (existing != null) {
            return existing;
        }
        EcLogistics logistics = new EcLogistics();
        logistics.setUuid(UuidUtil.createShort());
        logistics.setOrderId(order.getId());
        logistics.setOrderUuid(order.getUuid());
        logistics.setOrderNo(order.getOrderNo());
        String finalCarrierCode = StringUtils.defaultIfBlank(carrierCode, "SF").trim().toUpperCase();
        String finalCarrierName = StringUtils.defaultIfBlank(carrierName, resolveCarrierName(finalCarrierCode)).trim();
        String finalTrackingNo = StringUtils.defaultIfBlank(trackingNo,
                finalCarrierCode + UuidUtil.createShort().substring(20).toUpperCase()).trim();
        logistics.setCarrierCode(finalCarrierCode);
        logistics.setCarrierName(finalCarrierName);
        logistics.setTrackingNo(finalTrackingNo);
        logistics.setStatus(EcLogisticsStatusEnum.IN_TRANSIT.getValue());
        logistics.setEstimatedDelivery(LocalDateTime.now().plusDays(2));
        logistics.setExceptionReason("");

        List<EcLogisticsTrackItem> tracks = new ArrayList<>();
        tracks.add(EcLogisticsTrackItem.builder()
                .time(LocalDateTime.now().format(TRACK_TIME_FMT))
                .location("商城中心发货仓")
                .status(EcLogisticsStatusEnum.IN_TRANSIT.getValue())
                .description(finalCarrierName + "已揽收快件，运单号 " + finalTrackingNo)
                .build());
        logistics.setTracks(toArrayNode(tracks));
        this.save(logistics);
        return logistics;
    }

    @Transactional(rollbackFor = Exception.class)
    public EcLogisticsDto advanceLogisticsByOrderUuid(String orderUuid, EcLogisticsAdvanceReq req) {
        EcOrder order = ecOrderMapper.selectOne(new LambdaQueryWrapper<EcOrder>()
                .eq(EcOrder::getUuid, orderUuid)
                .eq(EcOrder::getIsDeleted, false));
        if (order == null) {
            throw new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "订单不存在: " + orderUuid);
        }

        EcLogistics logistics = findActiveByOrderNo(order.getOrderNo());
        if (logistics == null) {
            logistics = ensureLogisticsForShippedOrder(order, null, null, null);
        }

        EcLogisticsStatusEnum currentStatus = EcLogisticsStatusEnum.fromValue(logistics.getStatus());
        EcLogisticsStatusEnum targetStatus;
        if (req != null && StringUtils.isNotBlank(req.getStatus())) {
            targetStatus = EcLogisticsStatusEnum.fromValue(req.getStatus());
            if (targetStatus == null) {
                throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "无效的物流状态: " + req.getStatus());
            }
        } else {
            targetStatus = nextDefaultStatus(currentStatus);
        }

        String location = (req != null && StringUtils.isNotBlank(req.getLocation()))
                ? req.getLocation().trim()
                : defaultLocationForStatus(targetStatus, order);
        String description = (req != null && StringUtils.isNotBlank(req.getDescription()))
                ? req.getDescription().trim()
                : defaultDescriptionForStatus(targetStatus, location);

        List<EcLogisticsTrackItem> tracks = parseTracks(logistics.getTracks());
        tracks.add(EcLogisticsTrackItem.builder()
                .time(LocalDateTime.now().format(TRACK_TIME_FMT))
                .location(location)
                .status(targetStatus.getValue())
                .description(description)
                .build());

        logistics.setStatus(targetStatus.getValue());
        logistics.setTracks(toArrayNode(tracks));
        if (targetStatus == EcLogisticsStatusEnum.EXCEPTION) {
            logistics.setExceptionReason(StringUtils.defaultIfBlank(
                    req != null ? req.getExceptionReason() : null, description));
        } else {
            logistics.setExceptionReason("");
        }
        this.updateById(logistics);

        // 物流签收时联动订单进入 DELIVERED；如果订单还是 PAID_UNSHIPPED/PENDING_PAY 则联动为 SHIPPED
        if (targetStatus == EcLogisticsStatusEnum.DELIVERED) {
            if (!EcOrderStatusEnum.DELIVERED.getValue().equals(order.getStatus())
                    && !EcOrderStatusEnum.COMPLETED.getValue().equals(order.getStatus())
                    && !EcOrderStatusEnum.AFTER_SALE.getValue().equals(order.getStatus())) {
                order.setStatus(EcOrderStatusEnum.DELIVERED.getValue());
            }
            if (order.getDeliveredAt() == null) {
                order.setDeliveredAt(LocalDateTime.now());
            }
            if (order.getShippedAt() == null) {
                order.setShippedAt(LocalDateTime.now());
            }
            ecOrderMapper.updateById(order);
        } else if (EcOrderStatusEnum.PAID_UNSHIPPED.getValue().equals(order.getStatus())
                || EcOrderStatusEnum.PENDING_PAY.getValue().equals(order.getStatus())) {
            order.setStatus(EcOrderStatusEnum.SHIPPED.getValue());
            if (order.getShippedAt() == null) {
                order.setShippedAt(LocalDateTime.now());
            }
            ecOrderMapper.updateById(order);
        }

        return toDto(logistics);
    }

    public EcLogisticsDto toDto(EcLogistics entity) {
        EcLogisticsDto dto = new EcLogisticsDto();
        dto.setUuid(entity.getUuid());
        dto.setOrderUuid(entity.getOrderUuid());
        dto.setOrderNo(entity.getOrderNo());
        dto.setCarrierCode(entity.getCarrierCode());
        dto.setCarrierName(entity.getCarrierName());
        dto.setTrackingNo(entity.getTrackingNo());
        dto.setStatus(entity.getStatus());
        dto.setTracks(parseTracks(entity.getTracks()));
        dto.setEstimatedDelivery(entity.getEstimatedDelivery());
        dto.setExceptionReason(entity.getExceptionReason());
        dto.setCreateTime(entity.getCreateTime());
        dto.setUpdateTime(entity.getUpdateTime());
        return dto;
    }

    public List<EcLogisticsTrackItem> parseTracks(JsonNode node) {
        List<EcLogisticsTrackItem> list = new ArrayList<>();
        if (node == null || !node.isArray()) {
            return list;
        }
        for (JsonNode item : node) {
            EcLogisticsTrackItem track = JsonUtil.fromJson(item, EcLogisticsTrackItem.class);
            if (track != null) {
                list.add(track);
            }
        }
        return list;
    }

    private ArrayNode toArrayNode(List<EcLogisticsTrackItem> tracks) {
        ArrayNode array = JsonUtil.createArrayNode();
        for (EcLogisticsTrackItem track : tracks) {
            array.add(JsonUtil.classToJsonNode(track));
        }
        return array;
    }

    private EcLogisticsStatusEnum nextDefaultStatus(EcLogisticsStatusEnum current) {
        if (current == null || current == EcLogisticsStatusEnum.EXCEPTION) {
            return EcLogisticsStatusEnum.IN_TRANSIT;
        }
        return switch (current) {
            case IN_TRANSIT -> EcLogisticsStatusEnum.OUT_FOR_DELIVERY;
            case OUT_FOR_DELIVERY, DELIVERED -> EcLogisticsStatusEnum.DELIVERED;
            case EXCEPTION -> EcLogisticsStatusEnum.IN_TRANSIT;
        };
    }

    private String defaultLocationForStatus(EcLogisticsStatusEnum status, EcOrder order) {
        String addr = StringUtils.defaultString(order.getShippingAddress());
        String cityHint = addr.length() >= 6 ? addr.substring(0, 6) : "目的地城市";
        return switch (status) {
            case IN_TRANSIT -> cityHint + "区域转运中心";
            case OUT_FOR_DELIVERY -> cityHint + "营业网点";
            case DELIVERED -> StringUtils.isNotBlank(addr) ? addr : cityHint + "收货点";
            case EXCEPTION -> "区域中转分拨中心";
        };
    }

    private String defaultDescriptionForStatus(EcLogisticsStatusEnum status, String location) {
        return switch (status) {
            case IN_TRANSIT -> "快件已到达" + location + "，正在装车发往下一站";
            case OUT_FOR_DELIVERY -> "快件已到达" + location + "，快递员正在派送中，请保持电话畅通";
            case DELIVERED -> "快件已于" + location + "签收，感谢使用我们的物流服务";
            case EXCEPTION -> "【异常预警】快件在" + location + "滞留异常，待承运商核实";
        };
    }

    private String resolveCarrierName(String code) {
        return switch (code) {
            case "JD" -> "京东物流";
            case "YT" -> "圆通速递";
            case "ZT" -> "中通快递";
            default -> "顺丰速运";
        };
    }
}
