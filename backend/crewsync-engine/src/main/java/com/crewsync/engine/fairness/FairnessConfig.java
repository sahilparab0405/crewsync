package com.crewsync.engine.fairness;

/**
 * Initial configurable parameters for the 2-factor fairness burden index.
 * These are engineering defaults, NOT empirically proven universal optima.
 */
public record FairnessConfig(
        double weekLoadWeight,
        double lookbackExtraWeight,
        double maxRatioClamp,
        double overloadThreshold,
        double spreadScale,
        double overloadTaxScale
) {
    public FairnessConfig {
        if (weekLoadWeight < 0 || lookbackExtraWeight < 0 || maxRatioClamp <= 0
                || overloadThreshold < 0 || spreadScale < 0 || overloadTaxScale < 0) {
            throw new IllegalArgumentException("Fairness parameters must be non-negative (maxRatioClamp > 0)");
        }
    }

    public static FairnessConfig defaults() {
        return new FairnessConfig(0.60, 0.40, 2.5, 1.15, 80.0, 60.0);
    }
}
