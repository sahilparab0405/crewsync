package com.crewsync.engine.scoring;

/**
 * Unit-grounded soft penalty weights where 1 pt ≈ 1 minute of overtime.
 * Initial configurable defaults — NOT empirically proven universal optima.
 */
public record SoftWeights(
        double overtimeMinuteWeight,
        double extraStepPenalty,
        double crossDeptMovePenalty,
        double peakMovePenalty
) {
    public SoftWeights {
        if (overtimeMinuteWeight < 0 || extraStepPenalty < 0 || crossDeptMovePenalty < 0 || peakMovePenalty < 0) {
            throw new IllegalArgumentException("SoftWeights must be non-negative");
        }
    }

    public static SoftWeights defaults() {
        return new SoftWeights(1.0, 30.0, 20.0, 15.0);
    }
}
