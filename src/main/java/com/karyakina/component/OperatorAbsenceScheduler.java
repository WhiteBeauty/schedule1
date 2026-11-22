package com.karyakina.component;

import com.karyakina.service.OperatorAbsenceService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class OperatorAbsenceScheduler {
    private final OperatorAbsenceService absences;

    public OperatorAbsenceScheduler(OperatorAbsenceService absences) {
        this.absences = absences;
    }

    @Scheduled(fixedDelay = 60_000)
    public void releaseAssignedWork() {
        absences.releaseAtAbsenceStart();
    }
}
