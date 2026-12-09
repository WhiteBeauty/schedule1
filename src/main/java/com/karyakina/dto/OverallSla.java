package com.karyakina.dto;

import com.karyakina.domain.SupportTask;
import java.util.List;

/** Состав общего SLA хранится вместе со счётчиками, чтобы сводку можно было проверить. */
public record OverallSla(List<SupportTask> completedOnTime, List<SupportTask> completedLate,
                         List<SupportTask> openOverdue, List<SupportTask> openWithinDeadline,
                         List<SupportTask> unknown) {
    public long total() {
        return completedOnTime.size() + completedLate.size() + openOverdue.size()
                + openWithinDeadline.size() + unknown.size();
    }
}
