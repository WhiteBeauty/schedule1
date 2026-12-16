package com.karyakina.service;

import com.karyakina.domain.*;
import com.karyakina.dto.TaskRequest;
import com.karyakina.repository.*;
import java.io.*;
import java.time.*;
import java.util.*;
import javax.imageio.ImageIO;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class TaskAttachmentService {
    public static final long FILE_LIMIT = 10 * 1024 * 1024, TOTAL_LIMIT = 20 * 1024 * 1024;
    public static final int COUNT_LIMIT = 10;
    private final TaskAttachmentRepository files;
    private final TaskAccessService access;
    private final Clock clock;
    public TaskAttachmentService(TaskAttachmentRepository files, TaskAccessService access, Clock clock) {
        this.files = files;
        this.access = access;
        this.clock = clock;
    }
    /** Собственная транзакция: при ошибке создания заявки файлы остаются в черновике на сутки. */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
    public void stage(TaskRequest request, User author) {
        List<TaskAttachment> existing = drafts(request.getAttachmentIds(), author);
        var incoming = request.getAttachments().stream().filter(file -> !file.isEmpty()).toList();
        if (existing.size() + incoming.size() > COUNT_LIMIT)
            throw new IllegalArgumentException("Не больше 10 вложений");
        long total = existing.stream().mapToLong(TaskAttachment::getSize).sum();
        List<TaskAttachment> prepared = new ArrayList<>();
        for (MultipartFile file : incoming) {
            if (file.getSize() > FILE_LIMIT)
                throw new IllegalArgumentException("Каждый файл — не больше 10 МБ");
            total += file.getSize();
            if (total > TOTAL_LIMIT)
                throw new IllegalArgumentException("Вложения вместе — не больше 20 МБ");
            try {
                byte[] content = file.getBytes();
                String type = detectFile(content, file.getOriginalFilename());
                prepared.add(new TaskAttachment(UUID.randomUUID().toString(), author.getId(),
                    safeName(file.getOriginalFilename()), type, content,
                    LocalDateTime.now(clock).plusDays(1)));
            } catch (IOException ex) {
                throw new IllegalArgumentException("Не удалось прочитать вложение", ex);
            }
        }
        files.saveAll(prepared);
        var ids = new ArrayList<>(request.getAttachmentIds());
        prepared.forEach(file -> ids.add(file.getId()));
        request.setAttachmentIds(ids);
        request.setAttachments(List.of());
    }
    private String detectFile(byte[] data, String filename) throws IOException {
        try {
            return detect(data);
        } catch (IllegalArgumentException | IOException invalidKnownFormat) {
            String name = filename == null ? "" : filename.toLowerCase(java.util.Locale.ROOT);
            if (name.endsWith(".png") || name.endsWith(".jpg") || name.endsWith(".jpeg")
                || name.endsWith(".pdf"))
                throw new IllegalArgumentException(
                    "Проверьте содержимое изображения или PDF", invalidKnownFormat);
            // Never trust a client-supplied MIME type for arbitrary content.
            return "application/octet-stream";
        }
    }

    private String detect(byte[] data) throws IOException {
        String header =
            new String(data, 0, Math.min(data.length, 8), java.nio.charset.StandardCharsets.US_ASCII);
        if (header.startsWith("%PDF-")
            && new String(data, Math.max(0, data.length - 1024), Math.min(1024, data.length),
                java.nio.charset.StandardCharsets.US_ASCII)
                   .contains("%%EOF"))
            return "application/pdf";
        try (var stream = ImageIO.createImageInputStream(new ByteArrayInputStream(data))) {
            if (stream != null) {
                var readers = ImageIO.getImageReaders(stream);
                if (readers.hasNext()) {
                    var reader = readers.next();
                    try {
                        reader.setInput(stream);
                        String format = reader.getFormatName();
                        if ((format.equalsIgnoreCase("PNG") || format.equalsIgnoreCase("JPEG"))
                            && (long) reader.getWidth(0) * reader.getHeight(0) <= 16_000_000
                            && reader.read(0) != null)
                            return format.equalsIgnoreCase("PNG") ? "image/png" : "image/jpeg";
                    } finally {
                        reader.dispose();
                    }
                }
            }
        }
        throw new IllegalArgumentException(
            "Разрешены неповреждённые JPEG, PNG и PDF. Проверьте содержимое файла");
    }
    private String safeName(String name) {
        String result = name == null ? "Вложение" : name.replace((char) 92, '/');
        result = result.substring(result.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}]", "");
        if (result.isBlank())
            result = "Вложение";
        return result.substring(0, Math.min(150, result.length()));
    }
    @Transactional(readOnly = true)
    public List<TaskAttachment> drafts(List<String> ids, User owner) {
        if (ids == null || ids.size() > COUNT_LIMIT || new HashSet<>(ids).size() != ids.size())
            throw new IllegalArgumentException("Некорректный список вложений черновика");
        List<TaskAttachment> result = new ArrayList<>();
        for (String id : ids) {
            TaskAttachment file = files.findById(id).orElseThrow(
                () -> new IllegalArgumentException("Вложение черновика истекло; выберите файл заново"));
            if (!file.getOwnerId().equals(owner.getId()) || !file.isDraft())
                throw new org.springframework.security.access.AccessDeniedException(
                    "Нет доступа к вложению черновика");
            if (file.getExpiresAt().isBefore(LocalDateTime.now(clock)))
                throw new IllegalArgumentException(
                    "Черновик вложений хранится 24 часа; выберите файлы заново");
            result.add(file);
        }
        return result;
    }
    @Transactional
    public void bind(TaskRequest request, User owner, Long taskId, Long definitionId) {
        for (String id : request.getAttachmentIds().stream().sorted().toList()) {
            files.findLockedById(id).orElseThrow(() -> new IllegalArgumentException("Вложение не найдено"));
        }
        for (TaskAttachment file : drafts(request.getAttachmentIds(), owner))
            file.attach(taskId, definitionId);
    }
    @Transactional(readOnly = true)
    public List<TaskAttachment> forTask(SupportTask task, User viewer) {
        access.requireRead(task, viewer);
        return files.forTask(task.getId(), task.getRecurringDefinitionId());
    }
    @Transactional(readOnly = true)
    public TaskAttachment read(SupportTask task, String id, User viewer) {
        access.requireRead(task, viewer);
        return forTask(task, viewer)
            .stream()
            .filter(file -> file.getId().equals(id))
            .findFirst()
            .orElseThrow(()
                             -> new org.springframework.web.server.ResponseStatusException(
                                 org.springframework.http.HttpStatus.NOT_FOUND));
    }
    @Scheduled(fixedDelay = 3600000)
    @Transactional
    public void removeExpiredDrafts() {
        files.deleteExpiredDrafts(LocalDateTime.now(clock));
    }
}
