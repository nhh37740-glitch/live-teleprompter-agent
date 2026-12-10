package com.teleprompter.pipeline;

import com.teleprompter.persistence.ProductRepository;
import com.teleprompter.sellingpoint.Product;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/live/products")
public class ProductCatalogController {

    private final ProductRepository productRepository;

    public ProductCatalogController(ProductRepository productRepository) {
        this.productRepository =
                Objects.requireNonNull(productRepository, "productRepository must not be null");
    }

    @GetMapping
    public List<ProductSummaryResponse> listProducts(
            @RequestParam(name = "q", required = false) String query,
            @RequestParam(name = "limit", defaultValue = "60") int limit) {
        return productRepository.findCatalog(query, limit).stream()
                .map(ProductSummaryResponse::from)
                .toList();
    }

    public record ProductSummaryResponse(
            String skuId,
            String name,
            String spec,
            BigDecimal price,
            List<String> ingredients,
            List<String> benefits,
            List<String> highlights) {

        static ProductSummaryResponse from(Product product) {
            return new ProductSummaryResponse(
                    product.skuId().value(),
                    product.name(),
                    product.spec(),
                    product.price().amount(),
                    product.ingredients(),
                    product.benefits(),
                    product.highlights());
        }
    }
}
