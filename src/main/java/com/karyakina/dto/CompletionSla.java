package com.karyakina.dto;

import com.karyakina.domain.SlaClock;

import java.util.Map;
import java.util.stream.Stream;

public record CompletionSla(SlaClock clock, int toleranceHours, Map<Long, Result> results) {
    public Summary summary() {
        return Summary.of(results.values().stream());
    }

    public record Summary(long withinTolerance, long breached, long unknown, String averageBreach) {
        public static Summary of(Stream<Result> results) {
            long withinTolerance = 0;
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
                    withinTolerance++;
                }
            }
            String averageBreach = breached == 0 ? "—" : formatDuration(Math.round(totalBreachMinutes / breached));
            return new Summary(withinTolerance, breached, unknown, averageBreach);
        }

        public long total() {
            return withinTolerance + breached + unknown;
        }
    }

    public record Result(Long minutes, boolean breached) {
        public String getLabel() {
            if (minutes == null) {
                return "Нет данных";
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
