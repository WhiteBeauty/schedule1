package com.karyakina.dto;

import java.util.List;

/** Разбор по стадиям за неделю (день 48) — одна {@link StageStat} на стадию, три строки. */
public record WeekStageStats(List<StageStat> stages) {
}
