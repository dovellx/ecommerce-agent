package com.moyz.adi.cs.card;

import com.moyz.adi.common.util.JsonUtil;
import com.moyz.adi.common.util.LocalDateTimeUtil;
import com.moyz.adi.cs.action.CsPendingActionDraft;
import com.moyz.adi.ecommerce.dto.EcLogisticsDto;
import com.moyz.adi.ecommerce.dto.EcLogisticsTrackItem;
import com.moyz.adi.ecommerce.dto.EcOrderDto;
import com.moyz.adi.ecommerce.dto.EcOrderItemDto;
import com.moyz.adi.ecommerce.dto.EcProductDto;
import com.moyz.adi.ecommerce.dto.EcProductSkuDto;
import com.moyz.adi.ecommerce.enums.EcLogisticsStatusEnum;
import com.moyz.adi.ecommerce.enums.EcOrderStatusEnum;
import org.apache.commons.lang3.StringUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 富媒体消息卡片 {@code cs_message.payload} 统一构造器（严格冻结 Schema v1.0，供 Phase 4 前端精确对接）。
 * <p>
 * <strong>安全与契约红线</strong>：卡片 payload 中严禁出现任何数据库自增 {@code id} 字段，
 * 仅使用 {@code uuid} / {@code spuCode} / {@code orderNo} / {@code trackingNo} / {@code actionToken}。
 * </p>
 */
public final class CsCardPayloadBuilder {

    public static final String SCHEMA_VERSION = "1.0";
    public static final String CONFIRM_ENDPOINT = "/cs/api/actions/confirm";

    private CsCardPayloadBuilder() {
    }

    /**
     * 构造 {@code CARD_PRODUCT} 商品推荐/详情卡片载荷。
     */
    public static ObjectNode buildProductCard(String title, List<EcProductDto> products) {
        ObjectNode root = JsonUtil.createObjectNode();
        root.put("schemaVersion", SCHEMA_VERSION);
        root.put("cardType", "CARD_PRODUCT");
        root.put("title", StringUtils.defaultIfBlank(title, "为您推荐以下商品"));

        ArrayNode items = JsonUtil.createArrayNode();
        if (products != null) {
            for (EcProductDto p : products) {
                if (p == null) {
                    continue;
                }
                ObjectNode node = JsonUtil.createObjectNode();
                node.put("productUuid", StringUtils.defaultString(p.getUuid()));
                node.put("spuCode", StringUtils.defaultString(p.getSpuCode()));
                node.put("title", StringUtils.defaultString(p.getTitle()));
                node.put("brand", StringUtils.defaultString(p.getBrand()));
                node.put("category", StringUtils.defaultString(p.getCategory()));
                if (p.getPrice() != null) {
                    node.put("price", p.getPrice());
                }
                if (p.getOriginalPrice() != null) {
                    node.put("originalPrice", p.getOriginalPrice());
                }
                node.put("stock", p.getStock() != null ? p.getStock() : 0);
                node.put("status", StringUtils.defaultString(p.getStatus()));
                node.put("imageUrl", StringUtils.defaultString(p.getImageUrl()));
                node.put("highlights", StringUtils.defaultString(p.getHighlights()));
                node.put("support7dayReturn", !Boolean.FALSE.equals(p.getSupport7dayReturn()));
                node.put("warrantyMonths", p.getWarrantyMonths() != null ? p.getWarrantyMonths() : 0);

                ArrayNode skus = JsonUtil.createArrayNode();
                if (p.getSkus() != null) {
                    for (EcProductSkuDto sku : p.getSkus()) {
                        if (sku == null) {
                            continue;
                        }
                        ObjectNode skuNode = JsonUtil.createObjectNode();
                        skuNode.put("skuUuid", StringUtils.defaultString(sku.getUuid()));
                        skuNode.put("skuCode", StringUtils.defaultString(sku.getSkuCode()));
                        skuNode.put("skuName", StringUtils.defaultString(sku.getSkuName()));
                        if (sku.getPrice() != null) {
                            skuNode.put("price", sku.getPrice());
                        }
                        skuNode.put("stock", sku.getStock() != null ? sku.getStock() : 0);
                        skus.add(skuNode);
                    }
                }
                node.set("skus", skus);
                items.add(node);
            }
        }
        root.set("products", items);
        return root;
    }

    /**
     * 构造 {@code CARD_ORDER} 订单详情/列表卡片载荷。
     */
    public static ObjectNode buildOrderCard(String mode, String title, List<EcOrderDto> orders) {
        ObjectNode root = JsonUtil.createObjectNode();
        root.put("schemaVersion", SCHEMA_VERSION);
        root.put("cardType", "CARD_ORDER");
        root.put("mode", "LIST".equalsIgnoreCase(mode) ? "LIST" : "DETAIL");
        root.put("title", StringUtils.defaultIfBlank(title, "LIST".equalsIgnoreCase(mode) ? "您的近期订单" : "订单详情"));

        ArrayNode orderNodes = JsonUtil.createArrayNode();
        if (orders != null) {
            for (EcOrderDto o : orders) {
                if (o == null) {
                    continue;
                }
                EcOrderStatusEnum statusEnum = EcOrderStatusEnum.fromValue(o.getStatus());
                boolean editablePreShip = statusEnum == EcOrderStatusEnum.PENDING_PAY || statusEnum == EcOrderStatusEnum.PAID_UNSHIPPED;
                boolean canAfterSale = statusEnum != null
                        && statusEnum != EcOrderStatusEnum.PENDING_PAY
                        && statusEnum != EcOrderStatusEnum.CANCELLED;

                ObjectNode node = JsonUtil.createObjectNode();
                node.put("orderUuid", StringUtils.defaultString(o.getUuid()));
                node.put("orderNo", StringUtils.defaultString(o.getOrderNo()));
                node.put("status", StringUtils.defaultString(o.getStatus()));
                node.put("statusLabel", resolveOrderStatusLabel(statusEnum));
                if (o.getPayAmount() != null) {
                    node.put("payAmount", o.getPayAmount());
                }
                if (o.getTotalAmount() != null) {
                    node.put("totalAmount", o.getTotalAmount());
                }
                node.put("receiverName", StringUtils.defaultString(o.getReceiverName()));
                node.put("receiverPhone", StringUtils.defaultString(o.getReceiverPhone()));
                node.put("shippingAddress", StringUtils.defaultString(o.getShippingAddress()));
                putTime(node, "paidAt", o.getPaidAt());
                putTime(node, "shippedAt", o.getShippedAt());
                putTime(node, "deliveredAt", o.getDeliveredAt());
                node.put("canCancel", editablePreShip);
                node.put("canChangeAddress", editablePreShip);
                node.put("canApplyAfterSale", canAfterSale);

                ArrayNode lineItems = JsonUtil.createArrayNode();
                if (o.getItems() != null) {
                    for (EcOrderItemDto item : o.getItems()) {
                        if (item == null) {
                            continue;
                        }
                        ObjectNode itemNode = JsonUtil.createObjectNode();
                        itemNode.put("productUuid", StringUtils.defaultString(item.getProductUuid()));
                        itemNode.put("skuUuid", StringUtils.defaultString(item.getSkuUuid()));
                        itemNode.put("productTitle", StringUtils.defaultString(item.getProductTitle()));
                        itemNode.put("skuName", StringUtils.defaultString(item.getSkuName()));
                        itemNode.put("imageUrl", StringUtils.defaultString(item.getImageUrl()));
                        if (item.getUnitPrice() != null) {
                            itemNode.put("unitPrice", item.getUnitPrice());
                        }
                        itemNode.put("quantity", item.getQuantity() != null ? item.getQuantity() : 1);
                        itemNode.put("support7dayReturn", !Boolean.FALSE.equals(item.getSupport7dayReturn()));
                        lineItems.add(itemNode);
                    }
                }
                node.set("items", lineItems);
                orderNodes.add(node);
            }
        }
        root.set("orders", orderNodes);
        return root;
    }

    /**
     * 构造 {@code CARD_LOGISTICS} 物流轨迹卡片载荷。
     */
    public static ObjectNode buildLogisticsCard(EcLogisticsDto logistics) {
        ObjectNode root = JsonUtil.createObjectNode();
        root.put("schemaVersion", SCHEMA_VERSION);
        root.put("cardType", "CARD_LOGISTICS");
        if (logistics == null) {
            root.set("tracks", JsonUtil.createArrayNode());
            return root;
        }
        EcLogisticsStatusEnum statusEnum = EcLogisticsStatusEnum.fromValue(logistics.getStatus());
        root.put("orderUuid", StringUtils.defaultString(logistics.getOrderUuid()));
        root.put("orderNo", StringUtils.defaultString(logistics.getOrderNo()));
        root.put("carrierCode", StringUtils.defaultString(logistics.getCarrierCode()));
        root.put("carrierName", StringUtils.defaultString(logistics.getCarrierName()));
        root.put("trackingNo", StringUtils.defaultString(logistics.getTrackingNo()));
        root.put("status", StringUtils.defaultString(logistics.getStatus()));
        root.put("statusLabel", resolveLogisticsStatusLabel(statusEnum));
        root.put("isException", statusEnum == EcLogisticsStatusEnum.EXCEPTION);
        root.put("exceptionReason", StringUtils.defaultString(logistics.getExceptionReason()));
        putTime(root, "estimatedDelivery", logistics.getEstimatedDelivery());

        ArrayNode tracks = JsonUtil.createArrayNode();
        if (logistics.getTracks() != null) {
            for (EcLogisticsTrackItem track : logistics.getTracks()) {
                if (track == null) {
                    continue;
                }
                ObjectNode tNode = JsonUtil.createObjectNode();
                tNode.put("time", StringUtils.defaultString(track.getTime()));
                tNode.put("location", StringUtils.defaultString(track.getLocation()));
                tNode.put("description", StringUtils.defaultString(track.getDescription()));
                tracks.add(tNode);
            }
        }
        root.set("tracks", tracks);
        return root;
    }

    /**
     * 构造 {@code CARD_ACTION_CONFIRM} 写操作二次确认卡片载荷（含幂等 {@code actionToken}）。
     */
    public static ObjectNode buildActionConfirmCard(CsPendingActionDraft draft) {
        ObjectNode root = JsonUtil.createObjectNode();
        root.put("schemaVersion", SCHEMA_VERSION);
        root.put("cardType", "CARD_ACTION_CONFIRM");
        root.put("actionToken", StringUtils.defaultString(draft.getActionToken()));
        root.put("actionType", StringUtils.defaultString(draft.getActionType()));
        root.put("title", StringUtils.defaultString(draft.getTitle()));
        root.put("summary", StringUtils.defaultString(draft.getSummary()));
        root.put("orderNo", StringUtils.defaultString(draft.getOrderNo()));
        root.put("status", StringUtils.defaultIfBlank(draft.getStatus(), CsPendingActionDraft.STATUS_PENDING));
        root.put("riskLevel", StringUtils.defaultIfBlank(draft.getRiskLevel(), "LOW"));
        root.put("requiresHumanReview", draft.isRequiresHumanReview());
        root.put("suggestHandoff", draft.isSuggestHandoff());
        root.put("suggestTicket", draft.isSuggestTicket());

        ArrayNode riskReasons = JsonUtil.createArrayNode();
        if (draft.getRiskReasons() != null) {
            for (String r : draft.getRiskReasons()) {
                if (StringUtils.isNotBlank(r)) {
                    riskReasons.add(r);
                }
            }
        }
        root.set("riskReasons", riskReasons);
        putTime(root, "expiresAt", draft.getExpiresAt());
        root.put("confirmEndpoint", CONFIRM_ENDPOINT);
        root.put("confirmButtonText", draft.isRequiresHumanReview() ? "确认提交人工审核" : "确认提交");
        root.put("cancelButtonText", "取消操作");

        ObjectNode params = JsonUtil.createObjectNode();
        params.put("orderNo", StringUtils.defaultString(draft.getOrderNo()));
        if ("CREATE_AFTER_SALE".equals(draft.getActionType())) {
            params.put("afterSaleType", StringUtils.defaultString(draft.getAfterSaleType()));
            params.put("reason", StringUtils.defaultString(draft.getReason()));
            if (draft.getRefundAmount() != null) {
                params.put("refundAmount", draft.getRefundAmount());
            }
            ArrayNode imgs = JsonUtil.createArrayNode();
            if (draft.getEvidenceImages() != null) {
                draft.getEvidenceImages().forEach(imgs::add);
            }
            params.set("evidenceImages", imgs);
            if (StringUtils.isNotBlank(draft.getVisionAssessment())) {
                params.put("visionAssessment", draft.getVisionAssessment());
            } else {
                params.putNull("visionAssessment");
            }
        } else if ("CANCEL_ORDER".equals(draft.getActionType())) {
            params.put("reason", StringUtils.defaultString(draft.getReason()));
            if (draft.getRefundAmount() != null) {
                params.put("refundAmount", draft.getRefundAmount());
            }
        } else if ("UPDATE_ADDRESS".equals(draft.getActionType())) {
            params.put("receiverName", StringUtils.defaultString(draft.getReceiverName()));
            params.put("receiverPhone", StringUtils.defaultString(draft.getReceiverPhone()));
            params.put("shippingAddress", StringUtils.defaultString(draft.getShippingAddress()));
            params.put("oldShippingAddress", StringUtils.defaultString(draft.getOldShippingAddress()));
        }
        root.set("params", params);
        return root;
    }

    /**
     * 构造 {@code CARD_CSAT} 会话结束满意度评价卡片载荷（1~5 星）。
     */
    public static ObjectNode buildCsatCard(String sessionUuid, String title, String subtitle, boolean submitted, Integer score, String comment) {
        ObjectNode root = JsonUtil.createObjectNode();
        root.put("schemaVersion", SCHEMA_VERSION);
        root.put("cardType", "CARD_CSAT");
        root.put("sessionUuid", StringUtils.defaultString(sessionUuid));
        root.put("title", StringUtils.defaultIfBlank(title, "本次服务已结束，请为本次服务评分"));
        root.put("subtitle", StringUtils.defaultIfBlank(subtitle, "您的反馈将帮助我们持续优化电商服务体验"));
        root.put("minScore", 1);
        root.put("maxScore", 5);
        root.put("submitted", submitted);
        if (score != null) {
            root.put("score", score);
        } else {
            root.putNull("score");
        }
        root.put("comment", StringUtils.defaultString(comment));
        root.put("submitEndpoint", "/cs/api/sessions/" + StringUtils.defaultString(sessionUuid) + "/csat");
        return root;
    }

    /**
     * 构造 {@code SYSTEM_EVENT} 系统状态事件卡片（如转人工触发、操作确认回执、FAQ 快捷引导）。
     */
    public static ObjectNode buildSystemEventCard(String eventType,
                                                  String title,
                                                  String reason,
                                                  String skillGroup,
                                                  boolean handoffSuggested,
                                                  boolean suggestTicket,
                                                  String actionToken,
                                                  JsonNode data) {
        ObjectNode root = JsonUtil.createObjectNode();
        root.put("schemaVersion", SCHEMA_VERSION);
        root.put("cardType", "SYSTEM_EVENT");
        root.put("eventType", StringUtils.defaultString(eventType));
        root.put("title", StringUtils.defaultString(title));
        root.put("reason", StringUtils.defaultString(reason));
        root.put("skillGroup", StringUtils.defaultString(skillGroup));
        root.put("handoffSuggested", handoffSuggested);
        root.put("suggestTicket", suggestTicket);
        if (StringUtils.isNotBlank(actionToken)) {
            root.put("actionToken", actionToken);
        } else {
            root.putNull("actionToken");
        }
        root.set("data", data != null ? data : JsonUtil.createObjectNode());
        return root;
    }

    private static void putTime(ObjectNode node, String field, LocalDateTime value) {
        if (value != null) {
            node.put(field, LocalDateTimeUtil.format(value, LocalDateTimeUtil.PATTERN_DEFAULT));
        } else {
            node.putNull(field);
        }
    }

    public static String resolveOrderStatusLabel(EcOrderStatusEnum status) {
        if (status == null) {
            return "未知状态";
        }
        return switch (status) {
            case PENDING_PAY -> "待付款";
            case PAID_UNSHIPPED -> "已付款待发货";
            case SHIPPED -> "已发货";
            case DELIVERED -> "已签收";
            case AFTER_SALE -> "售后处理中";
            case COMPLETED -> "已完成";
            case CANCELLED -> "已取消";
        };
    }

    public static String resolveLogisticsStatusLabel(EcLogisticsStatusEnum status) {
        if (status == null) {
            return "运输中";
        }
        return switch (status) {
            case IN_TRANSIT -> "运输中";
            case OUT_FOR_DELIVERY -> "派送中";
            case DELIVERED -> "已签收";
            case EXCEPTION -> "物流异常滞留";
        };
    }
}
