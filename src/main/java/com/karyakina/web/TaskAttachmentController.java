package com.karyakina.web;
import com.karyakina.repository.UserRepository;
import com.karyakina.service.*;
import java.nio.charset.StandardCharsets;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;
@Controller
public class TaskAttachmentController {
    private final TaskAttachmentService files;
    private final ScheduleService schedule;
    private final UserRepository users;
    public TaskAttachmentController(
        TaskAttachmentService files, ScheduleService schedule, UserRepository users) {
        this.files = files;
        this.schedule = schedule;
        this.users = users;
    }
    @GetMapping("/schedule/{taskId}/attachments/{fileId}")
    public ResponseEntity<byte[]> download(@PathVariable Long taskId, @PathVariable String fileId,
        @RequestParam(defaultValue = "false") boolean inline, Authentication auth) {
        var user = users.findByUsername(auth.getName()).orElseThrow();
        com.karyakina.domain.SupportTask task;
        try {task=schedule.getTask(taskId);}
        catch(IllegalArgumentException exception){throw new org.springframework.web.server.ResponseStatusException(HttpStatus.NOT_FOUND);}
        var file = files.read(task, fileId, user);
        var disposition =
            (inline && file.isImage() ? ContentDisposition.inline() : ContentDisposition.attachment())
                .filename(file.getFilename(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType(file.getContentType()))
            .contentLength(file.getSize())
            .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
            .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
            .header("X-Content-Type-Options", "nosniff")
            .header("Content-Security-Policy", "default-src 'none'; sandbox")
            .body(file.getContent());
    }
}
