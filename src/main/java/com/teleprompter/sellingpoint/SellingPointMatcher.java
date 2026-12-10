package com.teleprompter.sellingpoint;

import com.teleprompter.interaction.InteractionResult;
import java.util.List;

public interface SellingPointMatcher {

    SellingPointMatch match(Product product, InteractionResult interaction);

    default List<SellingPoint> matchTop(
            Product product, InteractionResult interaction, int maxResults) {
        if (maxResults <= 0) {
            return List.of();
        }
        SellingPointMatch single = match(product, interaction);
        return switch (single) {
            case MatchedSellingPoint(SellingPoint point) -> List.of(point);
            case NoSellingPointMatch(String ignored) -> List.of();
        };
    }
}
