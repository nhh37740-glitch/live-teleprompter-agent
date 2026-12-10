package com.teleprompter.sellingpoint;

import java.util.List;
import java.util.Objects;

public record Product(
        SkuId skuId,
        String name,
        String spec,
        Price price,
        List<String> ingredients,
        List<String> benefits,
        List<String> highlights) {

    public Product(
            SkuId skuId,
            String name,
            String spec,
            Price price,
            List<String> ingredients,
            List<String> benefits) {
        this(skuId, name, spec, price, ingredients, benefits, List.of());
    }

    public Product {
        Objects.requireNonNull(skuId, "skuId must not be null");
        Objects.requireNonNull(name, "name must not be null");
        Objects.requireNonNull(spec, "spec must not be null");
        Objects.requireNonNull(price, "price must not be null");
        Objects.requireNonNull(ingredients, "ingredients must not be null");
        Objects.requireNonNull(benefits, "benefits must not be null");
        if (name.isBlank()) {
            throw new IllegalArgumentException("name must not be blank");
        }
        if (spec.isBlank()) {
            throw new IllegalArgumentException("spec must not be blank");
        }
        ingredients = ingredients.stream().filter(item -> item != null && !item.isBlank()).toList();
        benefits = benefits.stream().filter(item -> item != null && !item.isBlank()).toList();
        highlights =
                highlights == null
                        ? List.of()
                        : highlights.stream()
                                .filter(item -> item != null && !item.isBlank())
                                .toList();
        if (benefits.isEmpty()) {
            throw new IllegalArgumentException("benefits must not be empty");
        }
    }
}
