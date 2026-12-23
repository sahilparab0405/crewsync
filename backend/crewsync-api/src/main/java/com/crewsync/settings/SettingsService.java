package com.crewsync.settings;

import com.crewsync.shared.ApiException;
import com.crewsync.shared.AuditService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.UUID;

@Service
public class SettingsService {

    private static final UUID SETTINGS_AUDIT_ENTITY_ID =
            UUID.nameUUIDFromBytes("restaurant_settings:1".getBytes(StandardCharsets.UTF_8));

    private final RestaurantSettingsRepository repository;
    private final AuditService auditService;
    private final Clock clock;

    public SettingsService(RestaurantSettingsRepository repository,
                           AuditService auditService,
                           Clock clock) {
        this.repository = repository;
        this.auditService = auditService;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public SettingsDtos.SettingsResponse get() {
        RestaurantSettings settings = repository.findById(RestaurantSettings.SINGLETON_ID)
                .orElseThrow(() -> ApiException.notFound("Restaurant settings have not been initialized yet."));
        return SettingsDtos.SettingsResponse.from(settings);
    }

    @Transactional
    public SettingsDtos.SettingsResponse update(SettingsDtos.UpdateSettingsRequest request, UUID actorUserId) {
        validateTimezone(request.timezone());
        if (request.overtimeThresholdWeeklyMinutes() > request.maxWeeklyMinutes()) {
            throw ApiException.businessRule(
                    "INVALID_SETTINGS",
                    "Overtime threshold cannot exceed the maximum weekly hard cap."
            );
        }

        // Acquire singleton serialization fence before mutating policy rules
        RestaurantSettings settings = repository.findSingletonForUpdate()
                .orElseThrow(() -> ApiException.notFound("Restaurant settings have not been initialized yet."));

        SettingsDtos.SettingsResponse before = SettingsDtos.SettingsResponse.from(settings);
        settings.update(
                request.restaurantName().trim(),
                request.timezone().trim(),
                request.minRestMinutes(),
                request.maxDailyMinutes(),
                request.maxWeeklyMinutes(),
                request.overtimeThresholdWeeklyMinutes(),
                request.fairnessLookbackDays(),
                request.maxChainDepth(),
                request.consentTimeoutMinutes(),
                Instant.now(clock)
        );
        repository.save(settings);

        SettingsDtos.SettingsResponse after = SettingsDtos.SettingsResponse.from(settings);
        auditService.record(actorUserId, "SETTINGS_UPDATED", "RESTAURANT_SETTINGS", SETTINGS_AUDIT_ENTITY_ID, before, after);
        return after;
    }

    private void validateTimezone(String timezone) {
        try {
            ZoneId.of(timezone.trim());
        } catch (DateTimeException ex) {
            throw ApiException.businessRule("INVALID_TIMEZONE", "Unknown IANA timezone: " + timezone);
        }
    }
}
