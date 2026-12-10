package com.teleprompter.pipeline;

import com.teleprompter.sellingpoint.Price;
import com.teleprompter.sellingpoint.Product;
import com.teleprompter.sellingpoint.SkuId;
import java.math.BigDecimal;
import java.util.List;

public record CachedProductPayload(
        String skuId,
        String name,
        String spec,
        BigDecimal price,
        List<String> ingredients,
        List<String> benefits,
        List<String> highlights) {

    public static CachedProductPayload from(Product product) {
        return new CachedProductPayload(
                product.skuId().value(),
                product.name(),
                product.spec(),
                product.price().amount(),
                product.ingredients(),
                product.benefits(),
                product.highlights());
    }

    public Product toDomain() {
        return new Product(
                new SkuId(skuId),
                name,
                spec,
                new Price(price),
                ingredients == null ? List.of() : ingredients,
                benefits == null ? List.of() : benefits,
                highlights == null ? List.of() : highlights);
    }
}
