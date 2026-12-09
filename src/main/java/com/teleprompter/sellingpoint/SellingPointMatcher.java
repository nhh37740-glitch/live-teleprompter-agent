package com.teleprompter.sellingpoint;

import com.teleprompter.interaction.InteractionResult;

public interface SellingPointMatcher {

    SellingPointMatch match(Product product, InteractionResult interaction);
}
