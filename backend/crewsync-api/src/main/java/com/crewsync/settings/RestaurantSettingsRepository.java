package com.crewsync.settings;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

public interface RestaurantSettingsRepository extends JpaRepository<RestaurantSettings, Short> {

    /**
     * Acquires a PostgreSQL FOR UPDATE lock on the singleton restaurant_settings row (id = 1).
     * Used as a serialization fence so recovery commit validation and snapshot-invalidating
     * writes cannot interleave across unrelated shifts, phantom inserts, or policy/staff edits.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM RestaurantSettings s WHERE s.id = 1")
    Optional<RestaurantSettings> findSingletonForUpdate();
}
