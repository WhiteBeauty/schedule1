package com.karyakina.service;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskType;
import com.karyakina.domain.User;
import com.karyakina.dto.TaskRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

/** Общий путь создания из веб-формы и API. */
@Service
public class TaskCreationService {
    private final ScheduleService schedule;
    private final HistoricalTaskService historical;
    private final Clock clock;
    private final TaskTiming timing;

    public TaskCreationService(ScheduleService schedule, HistoricalTaskService historical, Clock clock,TaskTiming timing) {
        this.schedule = schedule;
        this.historical = historical;
        this.clock = clock;
        this.timing=timing;
    }

    @Transactional
    public SupportTask create(TaskRequest request, TaskType type, User author) {
        if (author.getRole() != User.Role.ADMIN && author.getRole() != User.Role.USER) {
            throw new IllegalArgumentException("Создавать заявки может пользователь или администратор");
        }
        SupportTask task = buildTask(request, type, author);
        LocalDateTime currentMinute = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MINUTES);
        boolean startsInPast = task.getStartTime() != null && task.getStartTime().isBefore(currentMinute);

        if (startsInPast || request.getCompletedAt() != null) {
            historical.create(task, request.getAddressedToId(), false);
        } else if (request.getAddressedToId() == null) {
            schedule.enqueueTask(task);
        } else if (type == TaskType.PLANNED) {
            schedule.createAddressedOrQueue(task, request.getAddressedToId());
        } else {
            schedule.createAddressedOrQueue(task, request.getAddressedToId());
        }
        return task;
    }

    private SupportTask buildTask(TaskRequest request, TaskType type, User author) {
        if (request.getTitle() == null || request.getTitle().isBlank()) {
            throw new IllegalArgumentException("Укажите название заявки");
        }
        if (request.getDepartment() == null || request.getDepartment().isBlank()) {
            throw new IllegalArgumentException("Укажите отдел");
        }
        schedule.validatePriority(request.getPriority());
        SupportTask task = new SupportTask(request.getTitle(), type, request.getStartTime(), request.durationInMinutes());
        task.setDurationMonths(request.durationMonths());
        task.setRequestedDurationUnit(request.getDurationUnit());
        task.setDepartment(request.getDepartment());
        task.setDescription(request.getDescription());
        task.setPriority(request.getPriority());
        task.setBackdateComment(request.getBackdateComment());
        task.setReportedCompletedAt(request.getCompletedAt());
        task.setCreatedBy(author);
        timing.initialize(task,request);
        return task;
    }
}
