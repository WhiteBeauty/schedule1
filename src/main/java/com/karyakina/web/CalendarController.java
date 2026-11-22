package com.karyakina.web;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskStatus;
import com.karyakina.domain.User;
import com.karyakina.repository.SupportTaskRepository;
import com.karyakina.repository.UserRepository;
import com.karyakina.service.ScheduleExportService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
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

/**
 * Личное расписание: оператор видит только свои взятые/адресованные задачи,
 * обычный пользователь — только им самим созданные, администратор — всё
 * (обзорный режим). Неделя/месяц — те же данные, разный вид.
 */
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
    private final UserRepository userRepository;
    private final ScheduleExportService scheduleExportService;
    private final java.time.Clock clock;

    public CalendarController(SupportTaskRepository taskRepository, UserRepository userRepository,
                               ScheduleExportService scheduleExportService, java.time.Clock clock) {
        this.taskRepository = taskRepository;
        this.userRepository = userRepository;
        this.scheduleExportService = scheduleExportService;
        this.clock = clock;
    }

    @GetMapping("/week")
    public String week(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                        Model model, Authentication authentication) {
        LocalDate anchor = date != null ? date : LocalDate.now(clock);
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
        model.addAttribute("calendarNow", java.time.LocalDateTime.now(clock));
        model.addAttribute("tasksByDay", groupByDay(days, authentication));
        model.addAttribute("weekLabel", formatRange(weekStart, weekStart.plusDays(6)));
        model.addAttribute("prevDate", weekStart.minusDays(7));
        model.addAttribute("nextDate", weekStart.plusDays(7));
        model.addAttribute("weekStart", weekStart);

        return "calendar-week";
    }

    @GetMapping("/month")
    public String month(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                         Model model, Authentication authentication) {
        LocalDate anchor = date != null ? date : LocalDate.now(clock);
        LocalDate firstOfMonth = anchor.withDayOfMonth(1);
        List<LocalDate> flatDays = monthGridDays(firstOfMonth);

        List<List<LocalDate>> weeks = new ArrayList<>();
        for (int i = 0; i < flatDays.size(); i += 7) {
            weeks.add(flatDays.subList(i, i + 7));
        }

        model.addAttribute("weeks", weeks);
        model.addAttribute("calendarNow", java.time.LocalDateTime.now(clock));
        model.addAttribute("tasksByDay", groupByDay(flatDays, authentication));
        model.addAttribute("currentMonth", firstOfMonth.getMonthValue());
        model.addAttribute("monthLabel", MONTH_NAMES[firstOfMonth.getMonthValue() - 1] + " " + firstOfMonth.getYear());
        model.addAttribute("prevDate", firstOfMonth.minusMonths(1));
        model.addAttribute("nextDate", firstOfMonth.plusMonths(1));
        model.addAttribute("monthAnchor", firstOfMonth);

        return "calendar-month";
    }

    /**
     * Экспорт месяца календарной сеткой (день 52, по её просьбе — "в экспорте
     * месяца надо как месяц экспортировать", не плоским списком, как было).
     * У оператора только его задачи, у админа все (день 45, видимость не меняли).
     */
    @GetMapping("/month/export")
    public ResponseEntity<byte[]> exportMonth(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                                               Authentication authentication) {
        LocalDate anchor = date != null ? date : LocalDate.now(clock);
        LocalDate firstOfMonth = anchor.withDayOfMonth(1);
        List<LocalDate> flatDays = monthGridDays(firstOfMonth);

        List<List<LocalDate>> weeks = new ArrayList<>();
        for (int i = 0; i < flatDays.size(); i += 7) {
            weeks.add(flatDays.subList(i, i + 7));
        }

        Map<LocalDate, List<SupportTask>> tasksByDay = groupByDay(flatDays, authentication);
        String monthLabel = MONTH_NAMES[firstOfMonth.getMonthValue() - 1] + " " + firstOfMonth.getYear();
        byte[] xlsx = scheduleExportService.exportMonthGrid(monthLabel, weeks, tasksByDay);

        String filename = "schedule-" + firstOfMonth.getYear() + "-" + String.format("%02d", firstOfMonth.getMonthValue()) + ".xlsx";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(xlsx);
    }

    private List<LocalDate> monthGridDays(LocalDate firstOfMonth) {
        LocalDate gridStart = firstOfMonth.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate lastOfMonth = firstOfMonth.with(TemporalAdjusters.lastDayOfMonth());
        LocalDate gridEnd = lastOfMonth.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY));

        List<LocalDate> flatDays = new ArrayList<>();
        for (LocalDate day = gridStart; !day.isAfter(gridEnd); day = day.plusDays(1)) {
            flatDays.add(day);
        }
        return flatDays;
    }

    /**
     * Показываем только то, что реально стоит в чьём-то расписании: UNASSIGNED
     * ещё ни у кого не стоит по-настоящему (место появится только когда её
     * возьмут, см. ScheduleService.claimTask), PENDING_APPROVAL/REJECTED —
     * ещё/уже не настоящая задача (день 36, ждёт или не прошла одобрение
     * админа). Оператор видит только свои задачи, пользователь — только им
     * самим созданные, админ — всё (обзорный режим).
     */
    private List<SupportTask> visibleTasks(List<LocalDate> days, Authentication authentication) {
        LocalDate from = days.get(0);
        LocalDate toExclusive = days.get(days.size() - 1).plusDays(1);

        User me = currentUser(authentication);
        boolean isAdmin = me.getRole() == User.Role.ADMIN;
        boolean isOperator = me.getRole() == User.Role.OPERATOR;

        return taskRepository.findAllByOrderByStartTimeAsc()
                .stream()
                .filter(t -> t.getStartTime() != null && t.getStartTime().isBefore(toExclusive.atStartOfDay()))
                .filter(t -> t.getStatus() == TaskStatus.ASSIGNED
                        || (t.getStatus() == TaskStatus.DONE && !t.getStartTime().toLocalDate().isBefore(from)))
                .filter(t -> isAdmin
                        || (isOperator ? (t.getOperator() != null && t.getOperator().getId().equals(me.getId()))
                                       : (t.getCreatedBy() != null && t.getCreatedBy().getId().equals(me.getId()))))
                .sorted(Comparator.comparing(SupportTask::getStartTime))
                .toList();
    }

    private Map<LocalDate, List<SupportTask>> groupByDay(List<LocalDate> days, Authentication authentication) {
        List<SupportTask> tasks = visibleTasks(days, authentication);

        Map<LocalDate, List<SupportTask>> result = new LinkedHashMap<>();
        for (LocalDate day : days) {
            result.put(day, new ArrayList<>());
        }
        for (SupportTask task : tasks) {
            for (LocalDate day : days) {
                LocalDate lastDay = task.getStatus() == TaskStatus.DONE ? task.getStartTime().toLocalDate()
                        : task.getEndTime().minusNanos(1).toLocalDate();
                if (task.getStatus() == TaskStatus.ASSIGNED && lastDay.isBefore(LocalDate.now(clock))) {
                    lastDay = LocalDate.now(clock);
                }
                if (!day.isBefore(task.getStartTime().toLocalDate()) && !day.isAfter(lastDay)) {
                    result.get(day).add(task);
                }
            }
        }
        for (List<SupportTask> dayTasks : result.values()) {
            dayTasks.sort(Comparator.comparing(SupportTask::getStartTime));
        }
        return result;
    }

    private User currentUser(Authentication authentication) {
        return userRepository.findByUsername(authentication.getName())
                .orElseThrow(() -> new IllegalStateException("Текущий пользователь не найден: " + authentication.getName()));
    }

    private String dayLabel(LocalDate day) {
        return WEEKDAY_NAMES[day.getDayOfWeek().getValue() - 1] + ", " + day.format(DateTimeFormatter.ofPattern("dd.MM"));
    }

    private String formatRange(LocalDate from, LocalDate to) {
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("dd.MM.yyyy");
        return from.format(fmt) + " – " + to.format(fmt);
    }
}
