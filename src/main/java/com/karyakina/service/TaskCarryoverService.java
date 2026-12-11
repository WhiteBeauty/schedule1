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
    private final DailyPlanningService planner;

    public TaskCarryoverService(SupportTaskRepository tasks, UserRepository users,
                                TaskHistoryService history, PlatformTransactionManager transactionManager, Clock clock,DailyPlanningService planner) {
        this.tasks = tasks;
        this.users = users;
        this.history = history;
        this.transactions = new TransactionTemplate(transactionManager);
        this.clock = clock;
        this.planner=planner;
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
        planner.plan(tasks.findAssignedForUpdate(operatorId),today);
    }
}
