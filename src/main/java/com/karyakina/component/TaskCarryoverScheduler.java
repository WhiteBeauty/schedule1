package com.karyakina.component;

import com.karyakina.service.TaskCarryoverService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="app.carryover.enabled",havingValue="true",matchIfMissing=true)
@Component
public class TaskCarryoverScheduler {
    private final TaskCarryoverService carryover;

    public TaskCarryoverScheduler(TaskCarryoverService carryover) {
        this.carryover = carryover;
    }

    @Scheduled(fixedDelay = 60_000)
    public void carryOverUnfinishedWork() {
        carryover.carryOver();
    }
}
