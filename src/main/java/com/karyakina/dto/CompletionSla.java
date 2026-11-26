package com.karyakina.dto;

import com.karyakina.domain.SlaClock;

import java.util.Map;
import java.util.stream.Stream;

public record CompletionSla(SlaClock clock, Map<Long, Result> results) {
    public Summary summary() {
        return Summary.of(results.values().stream());
    }

    public record Summary(long onTime, long breached, long unknown, String averageBreach) {
        public static Summary of(Stream<Result> results) {
            long onTime = 0;
            long breached = 0;
            long unknown = 0;
            double totalBreachMinutes = 0;
            for (var iterator = results.iterator(); iterator.hasNext(); ) {
                Result result = iterator.next();
                if (result.minutes() == null) {
                    unknown++;
                } else if (result.breached()) {
                    breached++;
                    totalBreachMinutes += result.minutes();
                } else {
                    onTime++;
                }
            }
            long averageMinutes = breached == 0 ? 0 : Math.round(totalBreachMinutes / breached);
            String averageBreach = breached == 0 ? "—"
                    : averageMinutes == 0 ? "+менее 1 мин" : formatDuration(averageMinutes);
            return new Summary(onTime, breached, unknown, averageBreach);
        }

        public long total() {
            return onTime + breached + unknown;
        }
    }

    public record Result(Long minutes, boolean breached) {
        public String getLabel() {
            if (minutes == null) {
                return "Нет данных";
            }
            if (minutes == 0 && breached) {
                return "+менее 1 мин";
            }
            return formatDuration(minutes);
        }
    }

    private static String formatDuration(long minutes) {
        long absolute = Math.abs(minutes);
        String sign = minutes < 0 ? "−" : minutes > 0 ? "+" : "";
        if (absolute < 60) {
            return sign + absolute + " мин";
        }
        return sign + absolute / 60 + " ч " + absolute % 60 + " мин";
    }
}
