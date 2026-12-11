package com.karyakina.service;
import com.karyakina.domain.*;
import com.karyakina.dto.TaskRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
@Service
public class WebTaskSubmissionService {
    private final TaskCreationService creation;
    private final RecurringPlacementService recurring;
    private final TaskAttachmentService attachments;
    public WebTaskSubmissionService(TaskCreationService creation, RecurringPlacementService recurring,
        TaskAttachmentService attachments) {
        this.creation = creation;
        this.recurring = recurring;
        this.attachments = attachments;
    }
    @Transactional
    public String create(TaskRequest request, TaskType type, User author) {
        if (author.getRole() != User.Role.USER && author.getRole() != User.Role.ADMIN)
            throw new IllegalArgumentException("Создавать заявки может пользователь или администратор");
        attachments.stage(request, author);
        if (type == TaskType.PLANNED && request.isRecurring()) {
            if (request.getCompletedAt() != null)
                throw new IllegalArgumentException("Выполненную работу внесите без повторения");
            var definition =
                recurring.registerRecurringPlanned(request.getTitle(), request.durationInMinutes(),
                    request.getDepartment(), request.getPriority(), request.getAddressedToId(),
                    author.getId(), request.getIntervalAmount(), request.getRecurrenceUnit(),
                    request.durationMonths(), request.getStartTime(), request.getDescription(),request.getEstimatedWorkMinutes(),request.getCompletionDueAt(),request.getDurationUnit());
            attachments.bind(request, author, null, definition.getId());
            return "Повторяющаяся работа сохранена; выбранный исполнитель закреплён";
        }
        var task = creation.create(request, type, author);
        attachments.bind(request, author, task.getId(), null);
        if (task.getStatus() == TaskStatus.DONE)
            return "Выполненная работа сохранена";
        if (task.getStatus() == TaskStatus.PLACEMENT_PENDING)
            return "Заявка сохранена в очереди неразмещённых: " + task.getPlacementFailure();
        if (task.getStatus() == TaskStatus.ASSIGNED)
            return "Заявка назначена оператору " + task.getOperator().getUsername();
        return "Заявка добавлена в общий пул";
    }
}
