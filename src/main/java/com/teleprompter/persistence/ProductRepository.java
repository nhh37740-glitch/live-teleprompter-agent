package com.teleprompter.persistence;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.teleprompter.sellingpoint.Price;
import com.teleprompter.sellingpoint.Product;
import com.teleprompter.sellingpoint.SkuId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Repository;

@Repository
public class ProductRepository {

    private static final TypeReference<List<String>> STRING_LIST_TYPE = new TypeReference<>() {};

    private final ProductMapper productMapper;
    private final ObjectMapper objectMapper;

    public ProductRepository(ProductMapper productMapper, ObjectMapper objectMapper) {
        this.productMapper =
                Objects.requireNonNull(productMapper, "productMapper must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    }

    public Optional<Product> findBySkuId(SkuId skuId) {
        Objects.requireNonNull(skuId, "skuId must not be null");
        ProductEntity entity =
                productMapper.selectOne(
                        Wrappers.<ProductEntity>lambdaQuery()
                                .eq(ProductEntity::getSkuId, skuId.value()));
        if (entity == null) {
            return Optional.empty();
        }
        return Optional.of(toDomain(entity));
    }

    public List<Product> findCatalog(String query, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 100));
        var wrapper = Wrappers.<ProductEntity>lambdaQuery();
        if (query != null && !query.isBlank()) {
            String trimmed = query.trim();
            wrapper.and(
                    w ->
                            w.like(ProductEntity::getName, trimmed)
                                    .or()
                                    .like(ProductEntity::getSkuId, trimmed)
                                    .or()
                                    .like(ProductEntity::getSpec, trimmed));
        } else {
            wrapper.notLike(ProductEntity::getName, "（");
        }
        wrapper.orderByAsc(ProductEntity::getId).last("LIMIT " + safeLimit);
        return productMapper.selectList(wrapper).stream().map(this::toDomain).toList();
    }

    private Product toDomain(ProductEntity entity) {
        return new Product(
                new SkuId(entity.getSkuId()),
                entity.getName(),
                entity.getSpec(),
                new Price(entity.getPrice()),
                parseStringList(entity.getIngredients()),
                parseStringList(entity.getBenefits()),
                parseStringList(entity.getHighlights()));
    }

    private List<String> parseStringList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<String> parsed = objectMapper.readValue(json, STRING_LIST_TYPE);
            return parsed == null ? List.of() : parsed;
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to parse product JSON array: " + json, ex);
        }
    }
}
