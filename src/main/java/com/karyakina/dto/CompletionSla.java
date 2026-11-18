package com.karyakina.dto;

import com.karyakina.domain.SlaClock;

import java.util.Map;

public record CompletionSla(SlaClock clock, int toleranceHours, Map<Long, Result> results) {
    public record Result(Long minutes, boolean breached) {
        public String getLabel() {
            if (minutes == null) {
                return "Нет данных";
            }
            long absolute = Math.abs(minutes);
            String sign = minutes < 0 ? "−" : minutes > 0 ? "+" : "";
            if (absolute < 60) {
                return sign + absolute + " мин";
            }
            return sign + absolute / 60 + " ч " + absolute % 60 + " мин";
        }
    }
}
