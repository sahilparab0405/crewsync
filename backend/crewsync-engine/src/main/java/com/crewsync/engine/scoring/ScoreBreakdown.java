package com.crewsync.engine.scoring;

public record ScoreBreakdown(
        double overtimePenalty,
        double perturbationPenalty,
        double fairnessPenalty
) {
    public double total() {
        return round3(overtimePenalty + perturbationPenalty + fairnessPenalty);
    }

    public static double round3(double value) {
        return Math.round(value * 1000.0) / 1000.0;
    }
}
