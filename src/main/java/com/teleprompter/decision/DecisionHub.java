package com.teleprompter.decision;

import java.util.List;

public interface DecisionHub {

    DecisionResult decide(List<LiveAdvice> proposals);
}
