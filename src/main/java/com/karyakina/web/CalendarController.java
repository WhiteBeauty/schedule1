package com.karyakina.web;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskStatus;
import com.karyakina.repository.SupportTaskRepository;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Controller
@RequestMapping("/schedule/calendar")
public class CalendarController {

    private static final String[] WEEKDAY_NAMES = {
            "Понедельник", "Вторник", "Среда", "Четверг", "Пятница", "Суббота", "Воскресенье"
    };

    private static final String[] MONTH_NAMES = {
            "Январь", "Февраль", "Март", "Апрель", "Май", "Июнь",
            "Июль", "Август", "Сентябрь", "Октябрь", "Ноябрь", "Декабрь"
    };

    private final SupportTaskRepository taskRepository;

    public CalendarController(SupportTaskRepository taskRepository) {
        this.taskRepository = taskRepository;
    }

    @GetMapping("/week")
    public String week(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                        Model model) {
        LocalDate anchor = date != null ? date : LocalDate.now();
        LocalDate weekStart = anchor.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));

        List<LocalDate> days = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            days.add(weekStart.plusDays(i));
        }

        Map<LocalDate, String> dayLabels = new LinkedHashMap<>();
        for (LocalDate day : days) {
            dayLabels.put(day, dayLabel(day));
        }

        model.addAttribute("days", days);
        model.addAttribute("dayLabels", dayLabels);
        model.addAttribute("tasksByDay", groupByDay(days));
        model.addAttribute("weekLabel", formatRange(weekStart, weekStart.plusDays(6)));
        model.addAttribute("prevDate", weekStart.minusDays(7));
        model.addAttribute("nextDate", weekStart.plusDays(7));
        model.addAttribute("weekStart", weekStart);

        return "calendar-week";
    }

    @GetMapping("/month")
    public String month(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                         Model model) {
        LocalDate anchor = date != null ? date : LocalDate.now();
        LocalDate firstOfMonth = anchor.withDayOfMonth(1);
        LocalDate gridStart = firstOfMonth.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate lastOfMonth = firstOfMonth.with(TemporalAdjusters.lastDayOfMonth());
        LocalDate gridEnd = lastOfMonth.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY));

        List<LocalDate> flatDays = new ArrayList<>();
        for (LocalDate day = gridStart; !day.isAfter(gridEnd); day = day.plusDays(1)) {
            flatDays.add(day);
        }

        List<List<LocalDate>> weeks = new ArrayList<>();
        for (int i = 0; i < flatDays.size(); i += 7) {
            weeks.add(flatDays.subList(i, i + 7));
        }

        model.addAttribute("weeks", weeks);
        model.addAttribute("tasksByDay", groupByDay(flatDays));
        model.addAttribute("currentMonth", firstOfMonth.getMonthValue());
        model.addAttribute("monthLabel", MONTH_NAMES[firstOfMonth.getMonthValue() - 1] + " " + firstOfMonth.getYear());
        model.addAttribute("prevDate", firstOfMonth.minusMonths(1));
        model.addAttribute("nextDate", firstOfMonth.plusMonths(1));
        model.addAttribute("monthAnchor", firstOfMonth);

        return "calendar-month";
    }

    private Map<LocalDate, List<SupportTask>> groupByDay(List<LocalDate> days) {
        LocalDate from = days.get(0);
        LocalDate toExclusive = days.get(days.size() - 1).plusDays(1);
        // UNASSIGNED ещё ни у кого в расписании не стоит по-настоящему (место появится
        // только когда её возьмут, см. ScheduleService.claimTask) — в календаре не показываем.
        List<SupportTask> tasks = taskRepository.findAllByStartTimeBetween(from.atStartOfDay(), toExclusive.atStartOfDay())
                .stream().filter(t -> t.getStatus() != TaskStatus.UNASSIGNED).toList();

        Map<LocalDate, List<SupportTask>> result = new LinkedHashMap<>();
        for (LocalDate day : days) {
            result.put(day, new ArrayList<>());
        }
        for (SupportTask task : tasks) {
            result.computeIfAbsent(task.getStartTime().toLocalDate(), d -> new ArrayList<>()).add(task);
        }
        for (List<SupportTask> dayTasks : result.values()) {
            dayTasks.sort(Comparator.comparing(SupportTask::getStartTime));
        }
        return result;
    }

    private String dayLabel(LocalDate day) {
        return WEEKDAY_NAMES[day.getDayOfWeek().getValue() - 1] + ", " + day.format(DateTimeFormatter.ofPattern("dd.MM"));
    }

    private String formatRange(LocalDate from, LocalDate to) {
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("dd.MM.yyyy");
        return from.format(fmt) + " – " + to.format(fmt);
    }
}
