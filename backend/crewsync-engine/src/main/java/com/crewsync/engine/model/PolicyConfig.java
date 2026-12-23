package com.crewsync.engine.model;

import java.time.ZoneId;
import java.util.Objects;

public record PolicyConfig(
        ZoneId timezone,
        int minRestMinutes,
        int maxDailyMinutes,
        int maxWeeklyMinutes,
        int overtimeThresholdWeeklyMinutes,
        int fairnessLookbackDays,
        int maxChainDepth,
        long searchBudgetMs,
        int maxNodes,
        int beamWidth,
        int maxPlansReturned
) {
    public static final int DEFAULT_MIN_REST_MINUTES = 600;
    public static final int DEFAULT_MAX_DAILY_MINUTES = 540;
    public static final int DEFAULT_MAX_WEEKLY_MINUTES = 2880;
    public static final int DEFAULT_OT_THRESHOLD_MINUTES = 2400;
    public static final int DEFAULT_LOOKBACK_DAYS = 14;
    public static final int DEFAULT_MAX_CHAIN_DEPTH = 2;
    public static final long DEFAULT_SEARCH_BUDGET_MS = 1000L;
    public static final int DEFAULT_MAX_NODES = 10_000;
    public static final int DEFAULT_BEAM_WIDTH = 8;
    public static final int DEFAULT_MAX_PLANS = 3;

    public PolicyConfig {
        Objects.requireNonNull(timezone, "timezone must not be null");
        if (overtimeThresholdWeeklyMinutes > maxWeeklyMinutes) {
            throw new IllegalArgumentException("overtimeThresholdWeeklyMinutes cannot exceed maxWeeklyMinutes");
        }
        if (maxChainDepth < 1 || maxChainDepth > 2) {
            throw new IllegalArgumentException("maxChainDepth must be 1 or 2");
        }
        if (searchBudgetMs <= 0 || maxNodes <= 0 || beamWidth <= 0 || maxPlansReturned <= 0) {
            throw new IllegalArgumentException("Search bounds must be positive");
        }
    }

    public static PolicyConfig demoDefaults() {
        return new PolicyConfig(
                ZoneId.of("Asia/Kolkata"),
                DEFAULT_MIN_REST_MINUTES,
                DEFAULT_MAX_DAILY_MINUTES,
                DEFAULT_MAX_WEEKLY_MINUTES,
                DEFAULT_OT_THRESHOLD_MINUTES,
                DEFAULT_LOOKBACK_DAYS,
                DEFAULT_MAX_CHAIN_DEPTH,
                DEFAULT_SEARCH_BUDGET_MS,
                DEFAULT_MAX_NODES,
                DEFAULT_BEAM_WIDTH,
                DEFAULT_MAX_PLANS
        );
    }
}
