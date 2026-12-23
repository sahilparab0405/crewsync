package com.crewsync.settings;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "restaurant_settings")
public class RestaurantSettings {

    public static final short SINGLETON_ID = 1;

    @Id
    private Short id;

    @Column(name = "restaurant_name", nullable = false, length = 100)
    private String restaurantName;

    @Column(name = "timezone", nullable = false, length = 64)
    private String timezone;

    @Column(name = "min_rest_minutes", nullable = false)
    private int minRestMinutes;

    @Column(name = "max_daily_minutes", nullable = false)
    private int maxDailyMinutes;

    @Column(name = "max_weekly_minutes", nullable = false)
    private int maxWeeklyMinutes;

    @Column(name = "overtime_threshold_weekly_minutes", nullable = false)
    private int overtimeThresholdWeeklyMinutes;

    @Column(name = "fairness_lookback_days", nullable = false)
    private int fairnessLookbackDays;

    @Column(name = "max_chain_depth", nullable = false)
    private short maxChainDepth;

    @Column(name = "consent_timeout_minutes", nullable = false)
    private int consentTimeoutMinutes;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected RestaurantSettings() {
    }

    public RestaurantSettings(Short id,
                              String restaurantName,
                              String timezone,
                              int minRestMinutes,
                              int maxDailyMinutes,
                              int maxWeeklyMinutes,
                              int overtimeThresholdWeeklyMinutes,
                              int fairnessLookbackDays,
                              short maxChainDepth,
                              int consentTimeoutMinutes,
                              Instant updatedAt) {
        this.id = id;
        this.restaurantName = restaurantName;
        this.timezone = timezone;
        this.minRestMinutes = minRestMinutes;
        this.maxDailyMinutes = maxDailyMinutes;
        this.maxWeeklyMinutes = maxWeeklyMinutes;
        this.overtimeThresholdWeeklyMinutes = overtimeThresholdWeeklyMinutes;
        this.fairnessLookbackDays = fairnessLookbackDays;
        this.maxChainDepth = maxChainDepth;
        this.consentTimeoutMinutes = consentTimeoutMinutes;
        this.updatedAt = updatedAt;
    }

    public void update(String restaurantName,
                       String timezone,
                       int minRestMinutes,
                       int maxDailyMinutes,
                       int maxWeeklyMinutes,
                       int overtimeThresholdWeeklyMinutes,
                       int fairnessLookbackDays,
                       short maxChainDepth,
                       int consentTimeoutMinutes,
                       Instant updatedAt) {
        this.restaurantName = restaurantName;
        this.timezone = timezone;
        this.minRestMinutes = minRestMinutes;
        this.maxDailyMinutes = maxDailyMinutes;
        this.maxWeeklyMinutes = maxWeeklyMinutes;
        this.overtimeThresholdWeeklyMinutes = overtimeThresholdWeeklyMinutes;
        this.fairnessLookbackDays = fairnessLookbackDays;
        this.maxChainDepth = maxChainDepth;
        this.consentTimeoutMinutes = consentTimeoutMinutes;
        this.updatedAt = updatedAt;
    }

    public Short getId() { return id; }
    public String getRestaurantName() { return restaurantName; }
    public String getTimezone() { return timezone; }
    public int getMinRestMinutes() { return minRestMinutes; }
    public int getMaxDailyMinutes() { return maxDailyMinutes; }
    public int getMaxWeeklyMinutes() { return maxWeeklyMinutes; }
    public int getOvertimeThresholdWeeklyMinutes() { return overtimeThresholdWeeklyMinutes; }
    public int getFairnessLookbackDays() { return fairnessLookbackDays; }
    public short getMaxChainDepth() { return maxChainDepth; }
    public int getConsentTimeoutMinutes() { return consentTimeoutMinutes; }
    public Instant getUpdatedAt() { return updatedAt; }
}
