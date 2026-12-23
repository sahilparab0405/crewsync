package com.crewsync.settings;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public final class SettingsDtos {

    private SettingsDtos() {}

    public record SettingsResponse(
            String restaurantName,
            String timezone,
            int minRestMinutes,
            int maxDailyMinutes,
            int maxWeeklyMinutes,
            int overtimeThresholdWeeklyMinutes,
            int fairnessLookbackDays,
            short maxChainDepth,
            int consentTimeoutMinutes,
            Instant updatedAt
    ) {
        public static SettingsResponse from(RestaurantSettings s) {
            return new SettingsResponse(
                    s.getRestaurantName(),
                    s.getTimezone(),
                    s.getMinRestMinutes(),
                    s.getMaxDailyMinutes(),
                    s.getMaxWeeklyMinutes(),
                    s.getOvertimeThresholdWeeklyMinutes(),
                    s.getFairnessLookbackDays(),
                    s.getMaxChainDepth(),
                    s.getConsentTimeoutMinutes(),
                    s.getUpdatedAt()
            );
        }
    }

    public record UpdateSettingsRequest(
            @NotBlank @Size(max = 100) String restaurantName,
            @NotBlank @Size(max = 64) String timezone,
            @Min(0) @Max(1440) int minRestMinutes,
            @Min(60) @Max(960) int maxDailyMinutes,
            @Min(60) @Max(4320) int maxWeeklyMinutes,
            @Min(1) @Max(4320) int overtimeThresholdWeeklyMinutes,
            @Min(7) @Max(90) int fairnessLookbackDays,
            @Min(1) @Max(2) short maxChainDepth,
            @Min(15) @Max(1440) int consentTimeoutMinutes
    ) {}
}
