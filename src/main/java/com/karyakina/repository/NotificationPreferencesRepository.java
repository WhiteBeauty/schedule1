package com.karyakina.repository;

import com.karyakina.domain.NotificationPreferences;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import jakarta.persistence.LockModeType;
import java.util.Optional;

public interface NotificationPreferencesRepository extends JpaRepository<NotificationPreferences, Long> {
    @Modifying
    @Query(value = "insert into notification_preferences (user_id) values (:userId) on conflict (user_id) do nothing", nativeQuery = true)
    void ensureExists(Long userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from NotificationPreferences p where p.userId = :userId")
    Optional<NotificationPreferences> findLockedByUserId(Long userId);
}
