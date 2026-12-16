package com.karyakina.repository;

import com.karyakina.domain.Notification;
import com.karyakina.domain.NotificationType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    List<Notification> findAllByRecipientIdOrderByCreatedAtDesc(Long recipientId);

    List<Notification> findAllByTypeAndSenderIdOrderByCreatedAtDesc(NotificationType type, Long senderId);

    java.util.Optional<Notification> findTopByRecipientIdOrderByIdDesc(Long recipientId);
    List<Notification> findTop20ByRecipientIdAndIdGreaterThanAndIsReadFalseOrderByIdAsc(Long recipientId, Long after);
    long countByRecipientIdAndIsReadFalse(Long recipientId);

    boolean existsByRecipientId(Long recipientId);

    @Modifying(clearAutomatically = true)
    @Query("update Notification n set n.isRead = true where n.recipient.id = :recipientId and n.isRead = false")
    int markAllReadForRecipient(@Param("recipientId") Long recipientId);
}
