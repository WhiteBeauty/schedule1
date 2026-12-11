package com.karyakina.web;

import com.karyakina.domain.RecurrenceUnit;
import com.karyakina.dto.TaskRequest;
import jakarta.servlet.http.HttpSession;
import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.web.util.WebUtils;

/** Последние успешные отправки формы в текущей сессии. Ошибка не расходует ключ. */
final class TaskSubmissionGuard {
    private static final String ATTRIBUTE = TaskSubmissionGuard.class.getName();
    private static final int MAX_RESULTS = 100;

    private TaskSubmissionGuard() {}

    private record Snapshot(String title, String department, String description, int duration,
        RecurrenceUnit durationUnit, LocalDateTime start, LocalDateTime completed, String backdateComment,
        int priority, Long operator, boolean recurring, int interval, RecurrenceUnit recurrenceUnit,
        String attachments,Integer estimate,LocalDateTime due) implements Serializable {
        static Snapshot of(TaskRequest request) {
            return new Snapshot(request.getTitle(), request.getDepartment(), request.getDescription(),
                request.getDurationMinutes(), request.getDurationUnit(), request.getStartTime(),
                request.getCompletedAt(), request.getBackdateComment(), request.getPriority(),
                request.getAddressedToId(), request.isRecurring(), request.getIntervalAmount(),
                request.getRecurrenceUnit(), fingerprint(request),request.getEstimatedWorkMinutes(),request.getCompletionDueAt());
        }
    }
    private static String fingerprint(TaskRequest request) {
        try {
            var digest = java.security.MessageDigest.getInstance("SHA-256");
            for (String id : request.getAttachmentIds())
                digest.update(id.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            for (var file : request.getAttachments()) {
                digest.update(String.valueOf(file.getOriginalFilename())
                                  .getBytes(java.nio.charset.StandardCharsets.UTF_8));
                digest.update(file.getBytes());
            }
            return java.util.HexFormat.of().formatHex(digest.digest());
        } catch (java.io.IOException | java.security.NoSuchAlgorithmException ex) {
            throw new IllegalArgumentException("Не удалось прочитать вложения", ex);
        }
    }
    private record Result(Snapshot snapshot, String message) implements Serializable {}
    private static final class Results extends LinkedHashMap<String, Result> implements Serializable {}

    static final class ReusedFormException extends IllegalArgumentException {
        ReusedFormException() {
            super(
                "Эта форма уже отправлена с другими данными. Черновик сохранён; повторите отправку новой заявки.");
        }
    }

    static String execute(HttpSession session, Long ownerId, String kind, String requestId,
        TaskRequest request, Supplier<String> action) {
        // Старые клиенты без ключа сохраняют прежний контракт; веб-форма всегда передаёт UUID.
        if (requestId == null || requestId.isBlank())
            return action.get();
        try {
            UUID.fromString(requestId);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Обновите страницу и повторите отправку");
        }
        synchronized (WebUtils.getSessionMutex(session)) {
            Results results = (Results) session.getAttribute(ATTRIBUTE);
            if (results == null) {
                results = new Results();
                session.setAttribute(ATTRIBUTE, results);
            }
            String key = ownerId + ":" + kind + ":" + requestId;
            Snapshot snapshot = Snapshot.of(request);
            Result previous = results.get(key);
            if (previous != null) {
                if (!previous.snapshot().equals(snapshot))
                    throw new ReusedFormException();
                return previous.message();
            }
            String message = action.get();
            results.put(key, new Result(snapshot, message));
            if (results.size() > MAX_RESULTS)
                results.remove(results.keySet().iterator().next());
            return message;
        }
    }
}
