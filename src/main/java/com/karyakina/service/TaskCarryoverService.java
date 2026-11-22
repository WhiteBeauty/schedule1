package com.karyakina.service;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskHistoryAction;
import com.karyakina.domain.User;
import com.karyakina.repository.SupportTaskRepository;
import com.karyakina.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;

@Service
public class TaskCarryoverService {
    private final SupportTaskRepository tasks;
    private final UserRepository users;
    private final TaskHistoryService history;
    private final TransactionTemplate transactions;
    private final Clock clock;

    public TaskCarryoverService(SupportTaskRepository tasks, UserRepository users,
                                TaskHistoryService history, PlatformTransactionManager transactionManager, Clock clock) {
        this.tasks = tasks;
        this.users = users;
        this.history = history;
        this.transactions = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    public void carryOver() {
        LocalDate today = LocalDate.now(clock);
        for (User operator : users.findByRole(User.Role.OPERATOR)) {
            transactions.executeWithoutResult(status -> {
                if (users.findLockedById(operator.getId()).isPresent()) {
                    carryOperator(operator.getId(), today);
                }
            });
        }
    }

    private void carryOperator(Long operatorId, LocalDate today) {
        var assigned = tasks.findAssignedForUpdate(operatorId);
        var carried = new ArrayList<SupportTask>();
        for (SupportTask task : assigned) {
            if (task.getStartTime() == null || !task.getStartTime().toLocalDate().isBefore(today)
                    || task.getDurationMonths() != null || task.getDurationMinutes() >= 1440) {
                continue;
            }
            long elapsed = WorkCalendar.workingMinutesBetween(task.getStartTime(), today.atStartOfDay());
            int remaining = (int) Math.max(0, task.getDurationMinutes() - elapsed);
            if (remaining > 0) {
                task.setCompletionDueAt(task.getCompletionDeadline());
                task.setDurationMinutes(remaining);
                carried.add(task);
            }
        }
        if (carried.isEmpty()) {
            return;
        }
        LocalDateTime cursor = today.atTime(WorkCalendar.WORK_START);
        for (SupportTask task : carried) {
            task.setStartTime(cursor);
            cursor = WorkCalendar.fitIntoWorkingWindowAnyDay(task.getEndTime(), 1);
            history.record(task, TaskHistoryAction.UPDATED,
                    "Остаток перенесён на " + today + ": " + task.getDurationMinutes() + " мин", null);
        }
        for (SupportTask task : assigned) {
            if (carried.contains(task) || task.getStartTime() == null || !task.getEndTime().isAfter(today.atStartOfDay())) {
                continue;
            }
            if (task.getStartTime().isBefore(cursor)) {
                task.setStartTime(WorkCalendar.fitIntoWorkingWindowAnyDay(cursor, task.getDurationMinutes()));
                cursor = WorkCalendar.fitIntoWorkingWindowAnyDay(task.getEndTime(), 1);
                history.record(task, TaskHistoryAction.UPDATED, "Сдвиг после перенесённого остатка работы", null);
            }
        }
    }
}
