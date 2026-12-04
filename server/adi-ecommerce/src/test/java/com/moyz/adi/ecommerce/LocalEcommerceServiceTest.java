package com.moyz.adi.ecommerce;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.moyz.adi.common.exception.BaseException;
import com.moyz.adi.common.util.JsonUtil;
import com.moyz.adi.ecommerce.dto.AfterSaleEligibilityResult;
import com.moyz.adi.ecommerce.dto.CancelOrderCmd;
import com.moyz.adi.ecommerce.dto.CreateAfterSaleCmd;
import com.moyz.adi.ecommerce.dto.EcAfterSaleAuditReq;
import com.moyz.adi.ecommerce.dto.EcAfterSaleDto;
import com.moyz.adi.ecommerce.dto.EcLogisticsAdvanceReq;
import com.moyz.adi.ecommerce.dto.EcLogisticsDto;
import com.moyz.adi.ecommerce.dto.EcOrderDto;
import com.moyz.adi.ecommerce.dto.EcOrderItemDto;
import com.moyz.adi.ecommerce.dto.EcProductDto;
import com.moyz.adi.ecommerce.dto.EcProductSkuDto;
import com.moyz.adi.ecommerce.dto.UpdateOrderAddressCmd;
import com.moyz.adi.ecommerce.entity.EcAfterSale;
import com.moyz.adi.ecommerce.entity.EcLogistics;
import com.moyz.adi.ecommerce.entity.EcOrder;
import com.moyz.adi.ecommerce.entity.EcOrderItem;
import com.moyz.adi.ecommerce.enums.EcAfterSaleStatusEnum;
import com.moyz.adi.ecommerce.enums.EcAfterSaleTypeEnum;
import com.moyz.adi.ecommerce.enums.EcLogisticsStatusEnum;
import com.moyz.adi.ecommerce.enums.EcOrderStatusEnum;
import com.moyz.adi.ecommerce.mapper.EcAfterSaleMapper;
import com.moyz.adi.ecommerce.mapper.EcLogisticsMapper;
import com.moyz.adi.ecommerce.mapper.EcOrderItemMapper;
import com.moyz.adi.ecommerce.mapper.EcOrderMapper;
import com.moyz.adi.ecommerce.mapper.EcProductMapper;
import com.moyz.adi.ecommerce.mapper.EcProductSkuMapper;
import com.moyz.adi.ecommerce.service.EcAfterSaleService;
import com.moyz.adi.ecommerce.service.EcLogisticsService;
import com.moyz.adi.ecommerce.service.EcOrderService;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LocalEcommerceServiceTest {

    private EcOrderMapper ecOrderMapper;
    private EcOrderItemMapper ecOrderItemMapper;
    private EcLogisticsMapper ecLogisticsMapper;
    private EcAfterSaleMapper ecAfterSaleMapper;
    private EcProductMapper ecProductMapper;
    private EcProductSkuMapper ecProductSkuMapper;

    private EcLogisticsService ecLogisticsService;
    private EcAfterSaleService ecAfterSaleService;
    private EcOrderService ecOrderService;

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "ec-fixture");
        TableInfoHelper.initTableInfo(assistant, EcOrder.class);
        TableInfoHelper.initTableInfo(assistant, EcOrderItem.class);
        TableInfoHelper.initTableInfo(assistant, EcLogistics.class);
        TableInfoHelper.initTableInfo(assistant, EcAfterSale.class);
    }

    @BeforeEach
    void setup() {
        ecOrderMapper = mock(EcOrderMapper.class);
        ecOrderItemMapper = mock(EcOrderItemMapper.class);
        ecLogisticsMapper = mock(EcLogisticsMapper.class);
        ecAfterSaleMapper = mock(EcAfterSaleMapper.class);
        ecProductMapper = mock(EcProductMapper.class);
        ecProductSkuMapper = mock(EcProductSkuMapper.class);

        ecLogisticsService = new EcLogisticsService();
        ReflectionTestUtils.setField(ecLogisticsService, "baseMapper", ecLogisticsMapper);
        ReflectionTestUtils.setField(ecLogisticsService, "entityClass", EcLogistics.class);
        ReflectionTestUtils.setField(ecLogisticsService, "mapperClass", EcLogisticsMapper.class);
        ReflectionTestUtils.setField(ecLogisticsService, "ecOrderMapper", ecOrderMapper);

        ecAfterSaleService = new EcAfterSaleService();
        ReflectionTestUtils.setField(ecAfterSaleService, "baseMapper", ecAfterSaleMapper);
        ReflectionTestUtils.setField(ecAfterSaleService, "entityClass", EcAfterSale.class);
        ReflectionTestUtils.setField(ecAfterSaleService, "mapperClass", EcAfterSaleMapper.class);
        ReflectionTestUtils.setField(ecAfterSaleService, "ecOrderMapper", ecOrderMapper);

        ecOrderService = new EcOrderService();
        ReflectionTestUtils.setField(ecOrderService, "baseMapper", ecOrderMapper);
        ReflectionTestUtils.setField(ecOrderService, "entityClass", EcOrder.class);
        ReflectionTestUtils.setField(ecOrderService, "mapperClass", EcOrderMapper.class);
        ReflectionTestUtils.setField(ecOrderService, "ecOrderItemMapper", ecOrderItemMapper);
        ReflectionTestUtils.setField(ecOrderService, "ecProductMapper", ecProductMapper);
        ReflectionTestUtils.setField(ecOrderService, "ecProductSkuMapper", ecProductSkuMapper);
        ReflectionTestUtils.setField(ecOrderService, "ecLogisticsService", ecLogisticsService);
        ReflectionTestUtils.setField(ecOrderService, "ecAfterSaleService", ecAfterSaleService);
    }

    @Test
    void buyerOwnershipIsStrictlyEnforced() {
        EcOrder order = sampleOrder("ORD202612010003", "BUYER_1001", EcOrderStatusEnum.DELIVERED,
                new BigDecimal("369.00"), LocalDateTime.now().minusDays(2));
        when(ecOrderMapper.selectOne(any(Wrapper.class))).thenReturn(order);

        assertThrows(BaseException.class, () -> ecOrderService.requireOwnedOrder("BUYER_9999", "ORD202612010003"));
        assertThrows(BaseException.class, () -> ecOrderService.requireOwnedOrder("", "ORD202612010003"));
        assertEquals("ORD202612010003", ecOrderService.requireOwnedOrder("BUYER_1001", "ORD202612010003").getOrderNo());
    }

    @Test
    void afterSaleEligibilityCovers7DayFreshAndHighValueRules() {
        // Case 1: Normal within 7 days & <= 500 RMB -> eligible without human escalation
        EcOrder normalOrder = sampleOrder("ORD-NORM", "BUYER_1001", EcOrderStatusEnum.DELIVERED,
                new BigDecimal("369.00"), LocalDateTime.now().minusDays(2));
        EcOrderItem normalItem = new EcOrderItem();
        normalItem.setSupport7dayReturn(true);
        when(ecOrderMapper.selectOne(any(Wrapper.class))).thenReturn(normalOrder);
        when(ecOrderItemMapper.selectList(any(Wrapper.class))).thenReturn(List.of(normalItem));

        AfterSaleEligibilityResult normalRes = ecOrderService.checkAfterSaleEligibility(
                "BUYER_1001", "ORD-NORM", EcAfterSaleTypeEnum.RETURN_REFUND, new BigDecimal("369.00"));
        assertTrue(normalRes.isEligible());
        assertTrue(normalRes.isWithin7Days());
        assertTrue(normalRes.isSupport7DayReturn());
        assertFalse(normalRes.isHighValueOrder());
        assertFalse(normalRes.isRequiresHumanReview());

        // Case 2: Over 7 days & high value (>500) & non-7day fresh food -> flags requiresHumanReview
        EcOrder complexOrder = sampleOrder("ORD-COMPLEX", "BUYER_1004", EcOrderStatusEnum.DELIVERED,
                new BigDecimal("1299.00"), LocalDateTime.now().minusDays(10));
        EcOrderItem freshItem = new EcOrderItem();
        freshItem.setSupport7dayReturn(false);
        when(ecOrderMapper.selectOne(any(Wrapper.class))).thenReturn(complexOrder);
        when(ecOrderItemMapper.selectList(any(Wrapper.class))).thenReturn(List.of(freshItem));

        AfterSaleEligibilityResult complexRes = ecOrderService.checkAfterSaleEligibility(
                "BUYER_1004", "ORD-COMPLEX", EcAfterSaleTypeEnum.RETURN_REFUND, new BigDecimal("1299.00"));
        assertTrue(complexRes.isEligible());
        assertFalse(complexRes.isWithin7Days());
        assertFalse(complexRes.isSupport7DayReturn());
        assertTrue(complexRes.isHighValueOrder());
        assertTrue(complexRes.isRequiresHumanReview());
        assertEquals(3, complexRes.getReasons().size());
    }

    @Test
    void shippedOrderCannotBeCancelledOrAddressUpdatedDirectly() {
        EcOrder shipped = sampleOrder("ORD-SHIP", "BUYER_1001", EcOrderStatusEnum.SHIPPED,
                new BigDecimal("899.00"), null);
        when(ecOrderMapper.selectOne(any(Wrapper.class))).thenReturn(shipped);

        assertThrows(BaseException.class, () -> ecOrderService.cancelOrderForBuyer("BUYER_1001",
                CancelOrderCmd.builder().orderNo("ORD-SHIP").reason("不想要了").build()));
        assertThrows(BaseException.class, () -> ecOrderService.updateShippingAddressForBuyer("BUYER_1001",
                UpdateOrderAddressCmd.builder().orderNo("ORD-SHIP").shippingAddress("新地址").build()));
    }

    @Test
    void logisticsAdvanceToDeliveredSyncsOrderStatus() {
        EcOrder order = sampleOrder("ORD-LOG", "BUYER_1001", EcOrderStatusEnum.SHIPPED,
                new BigDecimal("899.00"), null);
        EcLogistics logistics = new EcLogistics();
        logistics.setId(10L);
        logistics.setUuid("019b8500062070008000000000000001");
        logistics.setOrderId(order.getId());
        logistics.setOrderUuid(order.getUuid());
        logistics.setOrderNo(order.getOrderNo());
        logistics.setCarrierCode("SF");
        logistics.setCarrierName("顺丰速运");
        logistics.setTrackingNo("SF123456");
        logistics.setStatus(EcLogisticsStatusEnum.OUT_FOR_DELIVERY.getValue());
        logistics.setTracks(JsonUtil.createArrayNode());

        when(ecOrderMapper.selectOne(any(Wrapper.class))).thenReturn(order);
        when(ecLogisticsMapper.selectOne(any(Wrapper.class))).thenReturn(logistics);
        when(ecLogisticsMapper.updateById(any(EcLogistics.class))).thenReturn(1);
        when(ecOrderMapper.updateById(any(EcOrder.class))).thenReturn(1);

        EcLogisticsAdvanceReq req = new EcLogisticsAdvanceReq();
        req.setStatus("DELIVERED");
        req.setLocation("杭州市西湖区");
        req.setDescription("本人已签收");

        EcLogisticsDto result = ecLogisticsService.advanceLogisticsByOrderUuid(order.getUuid(), req);

        assertEquals(EcLogisticsStatusEnum.DELIVERED.getValue(), result.getStatus());
        assertEquals(1, result.getTracks().size());
        assertEquals(EcOrderStatusEnum.DELIVERED.getValue(), order.getStatus());
        assertNotNull(order.getDeliveredAt());
        verify(ecOrderMapper).updateById(order);
    }

    @Test
    void afterSaleCreateAndAuditUpdatesOrderState() {
        EcOrder order = sampleOrder("ORD-AS", "BUYER_1002", EcOrderStatusEnum.DELIVERED,
                new BigDecimal("299.00"), LocalDateTime.now().minusDays(2));
        when(ecOrderMapper.selectOne(any(Wrapper.class))).thenReturn(order);
        when(ecAfterSaleMapper.insert(any(EcAfterSale.class))).thenReturn(1);
        when(ecOrderMapper.updateById(any(EcOrder.class))).thenReturn(1);

        EcAfterSaleDto created = ecAfterSaleService.createForBuyer("BUYER_1002", CreateAfterSaleCmd.builder()
                .orderNo("ORD-AS")
                .type("RETURN_REFUND")
                .reason("商品异常")
                .refundAmount(new BigDecimal("299.00"))
                .build());

        assertEquals(EcAfterSaleStatusEnum.PENDING_REVIEW.getValue(), created.getStatus());
        assertEquals(EcOrderStatusEnum.AFTER_SALE.getValue(), order.getStatus());

        EcAfterSale stored = new EcAfterSale();
        stored.setId(5L);
        stored.setUuid(created.getUuid());
        stored.setAfterSaleNo(created.getAfterSaleNo());
        stored.setOrderId(order.getId());
        stored.setOrderUuid(order.getUuid());
        stored.setOrderNo(order.getOrderNo());
        stored.setBuyerId(order.getBuyerId());
        stored.setType("RETURN_REFUND");
        stored.setStatus(EcAfterSaleStatusEnum.PENDING_REVIEW.getValue());
        when(ecAfterSaleMapper.selectOne(any(Wrapper.class))).thenReturn(stored);
        when(ecAfterSaleMapper.updateById(any(EcAfterSale.class))).thenReturn(1);

        EcAfterSaleAuditReq auditReq = new EcAfterSaleAuditReq();
        auditReq.setStatus("REJECTED");
        auditReq.setAuditRemark("不符合退货条件");

        EcAfterSaleDto audited = ecAfterSaleService.audit(created.getUuid(), auditReq, "cs_operator");
        assertEquals(EcAfterSaleStatusEnum.REJECTED.getValue(), audited.getStatus());
        assertEquals(EcOrderStatusEnum.DELIVERED.getValue(), order.getStatus());
    }

    @Test
    void externalDtosNeverExposeDatabaseAutoIncrementId() {
        List<Class<?>> dtoClasses = List.of(
                EcProductDto.class,
                EcProductSkuDto.class,
                EcOrderDto.class,
                EcOrderItemDto.class,
                EcLogisticsDto.class,
                EcAfterSaleDto.class
        );
        for (Class<?> clazz : dtoClasses) {
            for (Field field : clazz.getDeclaredFields()) {
                String name = field.getName();
                assertFalse(name.equals("id"), clazz.getSimpleName() + " must not expose id");
                if (name.endsWith("Id")) {
                    assertEquals("buyerId", name,
                            clazz.getSimpleName() + " must not expose internal DB FK field: " + name);
                }
            }
        }
    }

    private EcOrder sampleOrder(String orderNo, String buyerId, EcOrderStatusEnum status,
                                BigDecimal payAmount, LocalDateTime deliveredAt) {
        EcOrder order = new EcOrder();
        order.setId(1L);
        order.setUuid("019b8500060070008000000000000001");
        order.setOrderNo(orderNo);
        order.setBuyerId(buyerId);
        order.setStatus(status.getValue());
        order.setTotalAmount(payAmount);
        order.setPayAmount(payAmount);
        order.setDeliveredAt(deliveredAt);
        order.setShippingAddress("浙江省杭州市西湖区文三路90号");
        return order;
    }
}
