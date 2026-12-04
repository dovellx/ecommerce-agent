package com.moyz.adi.ecommerce.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.moyz.adi.common.enums.ErrorEnum;
import com.moyz.adi.common.exception.BaseException;
import com.moyz.adi.common.util.JsonUtil;
import com.moyz.adi.common.util.UuidUtil;
import com.moyz.adi.ecommerce.dto.EcInventoryUpdateReq;
import com.moyz.adi.ecommerce.dto.EcProductDto;
import com.moyz.adi.ecommerce.dto.EcProductSaveReq;
import com.moyz.adi.ecommerce.dto.EcProductSearchReq;
import com.moyz.adi.ecommerce.dto.EcProductSkuDto;
import com.moyz.adi.ecommerce.dto.EcProductSkuSaveReq;
import com.moyz.adi.ecommerce.entity.EcProduct;
import com.moyz.adi.ecommerce.entity.EcProductSku;
import com.moyz.adi.ecommerce.enums.EcProductStatusEnum;
import com.moyz.adi.ecommerce.mapper.EcProductMapper;
import com.moyz.adi.ecommerce.mapper.EcProductSkuMapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Slf4j
@Service
public class EcProductService extends ServiceImpl<EcProductMapper, EcProduct> {

    @Resource
    private EcProductSkuMapper ecProductSkuMapper;

    public Page<EcProductDto> search(EcProductSearchReq req, int currentPage, int pageSize) {
        int safePage = Math.max(1, currentPage);
        int safeSize = Math.min(100, Math.max(1, pageSize));
        LambdaQueryWrapper<EcProduct> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(EcProduct::getIsDeleted, false);
        if (req != null) {
            if (StringUtils.isNotBlank(req.getKeyword())) {
                String kw = req.getKeyword().trim();
                wrapper.and(w -> w.like(EcProduct::getTitle, kw)
                        .or().like(EcProduct::getSpuCode, kw)
                        .or().like(EcProduct::getBrand, kw)
                        .or().like(EcProduct::getHighlights, kw));
            }
            if (StringUtils.isNotBlank(req.getCategory())) {
                wrapper.eq(EcProduct::getCategory, req.getCategory().trim().toUpperCase());
            }
            if (StringUtils.isNotBlank(req.getBrand())) {
                wrapper.like(EcProduct::getBrand, req.getBrand().trim());
            }
            if (StringUtils.isNotBlank(req.getStatus())) {
                EcProductStatusEnum status = EcProductStatusEnum.fromValue(req.getStatus());
                if (status != null) {
                    wrapper.eq(EcProduct::getStatus, status.getValue());
                }
            }
            if (req.getMinPrice() != null) {
                wrapper.ge(EcProduct::getPrice, req.getMinPrice());
            }
            if (req.getMaxPrice() != null) {
                wrapper.le(EcProduct::getPrice, req.getMaxPrice());
            }
        }
        wrapper.orderByDesc(EcProduct::getUpdateTime).orderByDesc(EcProduct::getId);

        Page<EcProduct> entityPage = this.page(new Page<>(safePage, safeSize), wrapper);
        List<EcProduct> products = entityPage.getRecords();
        Map<Long, List<EcProductSku>> skusByProductId = loadSkusByProductIds(
                products.stream().map(EcProduct::getId).toList());

        Page<EcProductDto> result = new Page<>(entityPage.getCurrent(), entityPage.getSize(), entityPage.getTotal());
        result.setRecords(products.stream()
                .map(p -> toDto(p, skusByProductId.getOrDefault(p.getId(), Collections.emptyList())))
                .toList());
        return result;
    }

    public EcProductDto getByUuid(String uuid) {
        EcProduct product = findActiveEntityByUuid(uuid);
        if (product == null) {
            throw new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "商品不存在: " + uuid);
        }
        List<EcProductSku> skus = listActiveSkusByProductId(product.getId());
        return toDto(product, skus);
    }

    public EcProductDto getBySpuCode(String spuCode) {
        if (StringUtils.isBlank(spuCode)) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "SPU 编码不能为空");
        }
        EcProduct product = this.lambdaQuery()
                .eq(EcProduct::getSpuCode, spuCode.trim())
                .eq(EcProduct::getIsDeleted, false)
                .one();
        if (product == null) {
            throw new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "商品不存在: " + spuCode);
        }
        return toDto(product, listActiveSkusByProductId(product.getId()));
    }

    @Transactional(rollbackFor = Exception.class)
    public EcProductDto saveOrUpdateProduct(EcProductSaveReq req) {
        if (req == null || StringUtils.isBlank(req.getTitle())) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "商品标题不能为空");
        }
        EcProductStatusEnum status = resolveStatus(req.getStatus(), EcProductStatusEnum.ON_SALE);

        EcProduct entity;
        boolean isCreate = StringUtils.isBlank(req.getUuid());
        if (isCreate) {
            entity = new EcProduct();
            entity.setUuid(UuidUtil.createShort());
            String spuCode = StringUtils.isNotBlank(req.getSpuCode())
                    ? req.getSpuCode().trim()
                    : "SPU-" + entity.getUuid().substring(entity.getUuid().length() - 8).toUpperCase();
            ensureSpuCodeUnique(spuCode, null);
            entity.setSpuCode(spuCode);
        } else {
            entity = findActiveEntityByUuid(req.getUuid());
            if (entity == null) {
                throw new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "商品不存在: " + req.getUuid());
            }
            if (StringUtils.isNotBlank(req.getSpuCode()) && !req.getSpuCode().trim().equals(entity.getSpuCode())) {
                ensureSpuCodeUnique(req.getSpuCode().trim(), entity.getId());
                entity.setSpuCode(req.getSpuCode().trim());
            }
        }

        entity.setTitle(req.getTitle().trim());
        entity.setCategory(StringUtils.defaultIfBlank(req.getCategory(), "OTHER").trim().toUpperCase());
        entity.setBrand(StringUtils.defaultString(req.getBrand()).trim());
        entity.setPrice(req.getPrice() != null ? req.getPrice() : BigDecimal.ZERO);
        entity.setOriginalPrice(req.getOriginalPrice() != null ? req.getOriginalPrice() : entity.getPrice());
        entity.setStock(req.getStock() != null ? Math.max(0, req.getStock()) : 0);
        entity.setSpecs(req.getSpecs() != null ? req.getSpecs() : JsonUtil.createObjectNode());
        entity.setHighlights(StringUtils.defaultString(req.getHighlights()));
        entity.setAfterSalePolicy(req.getAfterSalePolicy() != null ? req.getAfterSalePolicy() : defaultAfterSalePolicy());
        entity.setImageUrl(StringUtils.defaultString(req.getImageUrl()).trim());
        entity.setStatus(status.getValue());

        if (isCreate) {
            this.save(entity);
        } else {
            this.updateById(entity);
        }

        if (req.getSkus() != null && !req.getSkus().isEmpty()) {
            upsertSkus(entity, req.getSkus());
            recalculateProductFromSkus(entity);
        } else if (isCreate) {
            EcProductSku defaultSku = new EcProductSku();
            defaultSku.setUuid(UuidUtil.createShort());
            defaultSku.setProductId(entity.getId());
            defaultSku.setProductUuid(entity.getUuid());
            defaultSku.setSkuCode(entity.getSpuCode() + "-STD");
            defaultSku.setSkuName("默认规格");
            defaultSku.setSpecValues(JsonUtil.createObjectNode());
            defaultSku.setPrice(entity.getPrice());
            defaultSku.setOriginalPrice(entity.getOriginalPrice());
            defaultSku.setStock(entity.getStock());
            defaultSku.setImageUrl(entity.getImageUrl());
            defaultSku.setStatus(entity.getStatus());
            ecProductSkuMapper.insert(defaultSku);
        }

        return getByUuid(entity.getUuid());
    }

    @Transactional(rollbackFor = Exception.class)
    public EcProductDto updateInventory(String productUuid, EcInventoryUpdateReq req) {
        EcProduct product = findActiveEntityByUuid(productUuid);
        if (product == null) {
            throw new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "商品不存在: " + productUuid);
        }
        if (req == null) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "库存更新参数不能为空");
        }

        if (req.getSkus() != null && !req.getSkus().isEmpty()) {
            Map<String, EcProductSku> skuMap = listActiveSkusByProductId(product.getId()).stream()
                    .collect(Collectors.toMap(EcProductSku::getUuid, s -> s));
            for (EcInventoryUpdateReq.SkuItem item : req.getSkus()) {
                if (StringUtils.isBlank(item.getSkuUuid())) {
                    continue;
                }
                EcProductSku sku = skuMap.get(item.getSkuUuid().trim());
                if (sku == null) {
                    throw new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "SKU 不存在: " + item.getSkuUuid());
                }
                if (item.getPrice() != null) {
                    sku.setPrice(item.getPrice());
                }
                if (item.getStock() != null) {
                    sku.setStock(Math.max(0, item.getStock()));
                }
                if (StringUtils.isNotBlank(item.getStatus())) {
                    EcProductStatusEnum skuStatus = resolveStatus(item.getStatus(), EcProductStatusEnum.ON_SALE);
                    sku.setStatus(skuStatus.getValue());
                } else if (sku.getStock() != null && sku.getStock() == 0
                        && EcProductStatusEnum.ON_SALE.getValue().equals(sku.getStatus())) {
                    sku.setStatus(EcProductStatusEnum.OUT_OF_STOCK.getValue());
                } else if (sku.getStock() != null && sku.getStock() > 0
                        && EcProductStatusEnum.OUT_OF_STOCK.getValue().equals(sku.getStatus())) {
                    sku.setStatus(EcProductStatusEnum.ON_SALE.getValue());
                }
                ecProductSkuMapper.updateById(sku);
            }
            recalculateProductFromSkus(product);
        }

        boolean directChange = false;
        if (req.getPrice() != null && (req.getSkus() == null || req.getSkus().isEmpty())) {
            product.setPrice(req.getPrice());
            directChange = true;
        }
        if (req.getStock() != null && (req.getSkus() == null || req.getSkus().isEmpty())) {
            product.setStock(Math.max(0, req.getStock()));
            directChange = true;
        }
        if (StringUtils.isNotBlank(req.getStatus())) {
            EcProductStatusEnum targetStatus = resolveStatus(req.getStatus(), EcProductStatusEnum.ON_SALE);
            product.setStatus(targetStatus.getValue());
            directChange = true;
        }
        if (directChange) {
            this.updateById(product);
        }
        return getByUuid(productUuid);
    }

    @Transactional(rollbackFor = Exception.class)
    public boolean softDelete(String productUuid) {
        EcProduct product = findActiveEntityByUuid(productUuid);
        if (product == null) {
            throw new BaseException(ErrorEnum.A_DATA_NOT_FOUND.getCode(), "商品不存在: " + productUuid);
        }
        EcProduct patch = new EcProduct();
        patch.setId(product.getId());
        patch.setIsDeleted(true);
        this.updateById(patch);

        List<EcProductSku> skus = listActiveSkusByProductId(product.getId());
        for (EcProductSku sku : skus) {
            EcProductSku skuPatch = new EcProductSku();
            skuPatch.setId(sku.getId());
            skuPatch.setIsDeleted(true);
            ecProductSkuMapper.updateById(skuPatch);
        }
        return true;
    }

    public EcProduct findActiveEntityByUuid(String uuid) {
        if (StringUtils.isBlank(uuid)) {
            return null;
        }
        return this.lambdaQuery()
                .eq(EcProduct::getUuid, uuid.trim())
                .eq(EcProduct::getIsDeleted, false)
                .one();
    }

    public List<EcProductSku> listActiveSkusByProductId(Long productId) {
        if (productId == null || productId <= 0) {
            return Collections.emptyList();
        }
        return ecProductSkuMapper.selectList(new LambdaQueryWrapper<EcProductSku>()
                .eq(EcProductSku::getProductId, productId)
                .eq(EcProductSku::getIsDeleted, false)
                .orderByAsc(EcProductSku::getId));
    }

    private Map<Long, List<EcProductSku>> loadSkusByProductIds(List<Long> productIds) {
        if (productIds == null || productIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<EcProductSku> skus = ecProductSkuMapper.selectList(new LambdaQueryWrapper<EcProductSku>()
                .in(EcProductSku::getProductId, productIds)
                .eq(EcProductSku::getIsDeleted, false)
                .orderByAsc(EcProductSku::getId));
        Map<Long, List<EcProductSku>> grouped = new HashMap<>();
        for (EcProductSku sku : skus) {
            grouped.computeIfAbsent(sku.getProductId(), k -> new ArrayList<>()).add(sku);
        }
        return grouped;
    }

    private void upsertSkus(EcProduct product, List<EcProductSkuSaveReq> skuReqs) {
        Map<String, EcProductSku> existingMap = listActiveSkusByProductId(product.getId()).stream()
                .collect(Collectors.toMap(EcProductSku::getUuid, s -> s));
        int idx = 1;
        for (EcProductSkuSaveReq skuReq : skuReqs) {
            EcProductSku sku = StringUtils.isNotBlank(skuReq.getUuid())
                    ? existingMap.get(skuReq.getUuid().trim())
                    : null;
            boolean isNew = (sku == null);
            if (isNew) {
                sku = new EcProductSku();
                sku.setUuid(UuidUtil.createShort());
                sku.setProductId(product.getId());
                sku.setProductUuid(product.getUuid());
                String code = StringUtils.isNotBlank(skuReq.getSkuCode())
                        ? skuReq.getSkuCode().trim()
                        : product.getSpuCode() + "-SKU" + idx + "-" + sku.getUuid().substring(sku.getUuid().length() - 4).toUpperCase();
                sku.setSkuCode(code);
            } else if (StringUtils.isNotBlank(skuReq.getSkuCode())) {
                sku.setSkuCode(skuReq.getSkuCode().trim());
            }
            sku.setSkuName(StringUtils.defaultIfBlank(skuReq.getSkuName(), "规格" + idx).trim());
            sku.setSpecValues(skuReq.getSpecValues() != null ? skuReq.getSpecValues() : JsonUtil.createObjectNode());
            sku.setPrice(skuReq.getPrice() != null ? skuReq.getPrice() : product.getPrice());
            sku.setOriginalPrice(skuReq.getOriginalPrice() != null ? skuReq.getOriginalPrice() : sku.getPrice());
            sku.setStock(skuReq.getStock() != null ? Math.max(0, skuReq.getStock()) : 0);
            sku.setImageUrl(StringUtils.defaultIfBlank(skuReq.getImageUrl(), product.getImageUrl()).trim());
            EcProductStatusEnum skuStatus = resolveStatus(skuReq.getStatus(),
                    sku.getStock() > 0 ? EcProductStatusEnum.ON_SALE : EcProductStatusEnum.OUT_OF_STOCK);
            sku.setStatus(skuStatus.getValue());
            if (isNew) {
                ecProductSkuMapper.insert(sku);
            } else {
                ecProductSkuMapper.updateById(sku);
            }
            idx++;
        }
    }

    private void recalculateProductFromSkus(EcProduct product) {
        List<EcProductSku> skus = listActiveSkusByProductId(product.getId());
        if (skus.isEmpty()) {
            return;
        }
        int totalStock = skus.stream().mapToInt(s -> s.getStock() != null ? s.getStock() : 0).sum();
        BigDecimal minPrice = skus.stream()
                .map(EcProductSku::getPrice)
                .filter(p -> p != null && p.compareTo(BigDecimal.ZERO) >= 0)
                .min(BigDecimal::compareTo)
                .orElse(product.getPrice());
        product.setStock(totalStock);
        product.setPrice(minPrice);
        if (!EcProductStatusEnum.OFF_SHELF.getValue().equals(product.getStatus())) {
            product.setStatus(totalStock > 0
                    ? EcProductStatusEnum.ON_SALE.getValue()
                    : EcProductStatusEnum.OUT_OF_STOCK.getValue());
        }
        this.updateById(product);
    }

    private void ensureSpuCodeUnique(String spuCode, Long excludeId) {
        LambdaQueryWrapper<EcProduct> wrapper = new LambdaQueryWrapper<EcProduct>()
                .eq(EcProduct::getSpuCode, spuCode);
        if (excludeId != null) {
            wrapper.ne(EcProduct::getId, excludeId);
        }
        if (this.count(wrapper) > 0) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "SPU 编码已存在: " + spuCode);
        }
    }

    private EcProductStatusEnum resolveStatus(String raw, EcProductStatusEnum fallback) {
        if (StringUtils.isBlank(raw)) {
            return fallback;
        }
        EcProductStatusEnum parsed = EcProductStatusEnum.fromValue(raw);
        if (parsed == null) {
            throw new BaseException(ErrorEnum.A_PARAMS_ERROR.getCode(), "无效的商品状态: " + raw);
        }
        return parsed;
    }

    private JsonNode defaultAfterSalePolicy() {
        var node = JsonUtil.createObjectNode();
        node.put("support_7day_return", true);
        node.put("warranty_months", 12);
        node.put("return_condition", "保持包装及商品完好");
        node.put("notes", "支持7天无理由退换货");
        return node;
    }

    public EcProductDto toDto(EcProduct entity, List<EcProductSku> skus) {
        EcProductDto dto = new EcProductDto();
        dto.setUuid(entity.getUuid());
        dto.setSpuCode(entity.getSpuCode());
        dto.setTitle(entity.getTitle());
        dto.setCategory(entity.getCategory());
        dto.setBrand(entity.getBrand());
        dto.setPrice(entity.getPrice());
        dto.setOriginalPrice(entity.getOriginalPrice());
        dto.setStock(entity.getStock());
        dto.setSpecs(entity.getSpecs());
        dto.setHighlights(entity.getHighlights());
        dto.setAfterSalePolicy(entity.getAfterSalePolicy());
        dto.setSupport7dayReturn(extractSupport7DayReturn(entity.getAfterSalePolicy()));
        dto.setWarrantyMonths(extractWarrantyMonths(entity.getAfterSalePolicy()));
        dto.setImageUrl(entity.getImageUrl());
        dto.setStatus(entity.getStatus());
        dto.setCreateTime(entity.getCreateTime());
        dto.setUpdateTime(entity.getUpdateTime());
        if (skus != null) {
            dto.setSkus(skus.stream().map(this::toSkuDto).toList());
        }
        return dto;
    }

    public EcProductSkuDto toSkuDto(EcProductSku sku) {
        EcProductSkuDto dto = new EcProductSkuDto();
        dto.setUuid(sku.getUuid());
        dto.setProductUuid(sku.getProductUuid());
        dto.setSkuCode(sku.getSkuCode());
        dto.setSkuName(sku.getSkuName());
        dto.setSpecValues(sku.getSpecValues());
        dto.setPrice(sku.getPrice());
        dto.setOriginalPrice(sku.getOriginalPrice());
        dto.setStock(sku.getStock());
        dto.setImageUrl(sku.getImageUrl());
        dto.setStatus(sku.getStatus());
        return dto;
    }

    private Boolean extractSupport7DayReturn(JsonNode policy) {
        if (policy != null && policy.has("support_7day_return")) {
            return policy.get("support_7day_return").asBoolean(true);
        }
        return true;
    }

    private Integer extractWarrantyMonths(JsonNode policy) {
        if (policy != null && policy.has("warranty_months")) {
            return policy.get("warranty_months").asInt(0);
        }
        return 0;
    }
}
