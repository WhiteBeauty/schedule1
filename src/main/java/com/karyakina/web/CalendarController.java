package com.karyakina.web;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskStatus;
import com.karyakina.domain.User;
import com.karyakina.dto.CalendarEntry;
import com.karyakina.repository.SupportTaskRepository;
import com.karyakina.repository.UserRepository;
import com.karyakina.service.ScheduleExportService;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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

/**
 * Личное расписание: оператор видит только свои взятые/адресованные задачи,
 * обычный пользователь — только им самим созданные, администратор — всё
 * (обзорный режим). Неделя/месяц — те же данные, разный вид.
 */
@Controller
@RequestMapping("/schedule/calendar")
public class CalendarController {
    private static final String[] WEEKDAY_NAMES = {
        "Понедельник", "Вторник", "Среда", "Четверг", "Пятница", "Суббота", "Воскресенье"};

    private static final String[] MONTH_NAMES = {"Январь", "Февраль", "Март", "Апрель", "Май", "Июнь", "Июль",
        "Август", "Сентябрь", "Октябрь", "Ноябрь", "Декабрь"};

    private final SupportTaskRepository taskRepository;
    private final UserRepository userRepository;
    private final ScheduleExportService scheduleExportService;
    private final java.time.Clock clock;
    private final com.karyakina.service.TaskCarryoverService carryover;
    private final com.karyakina.repository.TaskDailyWorkRepository work;
    private final com.karyakina.service.TaskAccessService access;

    private final com.karyakina.service.ProductionCalendarService productionCalendar;

    public CalendarController(SupportTaskRepository taskRepository, UserRepository userRepository,
        ScheduleExportService scheduleExportService, java.time.Clock clock,
        com.karyakina.service.ProductionCalendarService productionCalendar,
        com.karyakina.service.TaskCarryoverService carryover,
        com.karyakina.repository.TaskDailyWorkRepository work,
        com.karyakina.service.TaskAccessService access) {
        this.taskRepository = taskRepository;
        this.userRepository = userRepository;
        this.scheduleExportService = scheduleExportService;
        this.clock = clock;
        this.productionCalendar = productionCalendar;
        this.carryover = carryover;
        this.work = work;
        this.access = access;
    }

    @GetMapping("/week")
    public String week(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                       LocalDate date, Model model, Authentication authentication) {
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

        addCalendarDays(model, days, authentication);
        model.addAttribute("days", days);
        model.addAttribute("dayLabels", dayLabels);
        model.addAttribute("calendarNow", java.time.LocalDateTime.now(clock));
        model.addAttribute("tasksByDay", groupByDay(days, authentication));
        model.addAttribute("weekLabel", formatRange(weekStart, weekStart.plusDays(6)));
        model.addAttribute("prevDate", weekStart.minusDays(7));
        model.addAttribute("nextDate", weekStart.plusDays(7));
        model.addAttribute("weekStart", weekStart);
        model.addAttribute("weekOptions",
            java.util.stream.IntStream.rangeClosed(-26, 26)
                .mapToObj(offset -> weekStart.plusWeeks(offset))
                .toList());

        return "calendar-week";
    }

    @GetMapping("/month")
    public String month(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                        LocalDate date, Model model, Authentication authentication) {
        LocalDate anchor = date != null ? date : LocalDate.now(clock);
        LocalDate firstOfMonth = anchor.withDayOfMonth(1);
        List<LocalDate> flatDays = monthGridDays(firstOfMonth);

        List<List<LocalDate>> weeks = new ArrayList<>();
        for (int i = 0; i < flatDays.size(); i += 7) {
            weeks.add(flatDays.subList(i, i + 7));
        }

        addCalendarDays(model, flatDays, authentication);
        model.addAttribute("weeks", weeks);
        model.addAttribute("calendarNow", java.time.LocalDateTime.now(clock));
        model.addAttribute("tasksByDay", groupByDay(flatDays, authentication));
        model.addAttribute("currentMonth", firstOfMonth.getMonthValue());
        model.addAttribute(
            "monthLabel", MONTH_NAMES[firstOfMonth.getMonthValue() - 1] + " " + firstOfMonth.getYear());
        model.addAttribute("prevDate", firstOfMonth.minusMonths(1));
        model.addAttribute("nextDate", firstOfMonth.plusMonths(1));
        model.addAttribute("monthAnchor", firstOfMonth);
        model.addAttribute("monthOptions",
            java.util.stream.IntStream.rangeClosed(-12, 12)
                .mapToObj(offset -> firstOfMonth.plusMonths(offset))
                .toList());

        return "calendar-month";
    }

    /**
     * Экспорт месяца календарной сеткой (день 52, по её просьбе — "в экспорте
     * месяца надо как месяц экспортировать", не плоским списком, как было).
     * У оператора только его задачи, у админа все (день 45, видимость не меняли).
     */
    @GetMapping("/month/export")
    public ResponseEntity<byte[]> exportMonth(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
        Authentication authentication) {
        LocalDate anchor = date != null ? date : LocalDate.now(clock);
        LocalDate firstOfMonth = anchor.withDayOfMonth(1);
        List<LocalDate> flatDays = monthGridDays(firstOfMonth);

        List<List<LocalDate>> weeks = new ArrayList<>();
        for (int i = 0; i < flatDays.size(); i += 7) {
            weeks.add(flatDays.subList(i, i + 7));
        }

        Map<LocalDate, List<CalendarEntry>> tasksByDay = groupByDay(flatDays, authentication);
        String monthLabel = MONTH_NAMES[firstOfMonth.getMonthValue() - 1] + " " + firstOfMonth.getYear();
        byte[] xlsx = scheduleExportService.exportCalendarEntries(
            monthLabel, weeks, tasksByDay, calendarLabels(flatDays));

        String filename = "schedule-" + firstOfMonth.getYear() + "-"
            + String.format("%02d", firstOfMonth.getMonthValue()) + ".xlsx";
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
            .contentType(
                MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
            .body(xlsx);
    }

    private Map<LocalDate, String> calendarLabels(List<LocalDate> dates) {
        var data = productionCalendar.range(dates.getFirst(), dates.getLast());
        Map<LocalDate, String> labels = new LinkedHashMap<>();
        data.forEach((date, day) -> {
            if (day.getKind() != com.karyakina.domain.ProductionCalendarDay.Kind.WORKING
                || date.getDayOfWeek().getValue() >= 6 || day.isManualOverride())
                labels.put(date, day.getTitle());
        });
        return labels;
    }
    private void addCalendarDays(Model model, List<LocalDate> dates, Authentication auth) {
        var data = productionCalendar.range(dates.getFirst(), dates.getLast());
        var nonWorking = new java.util.HashSet<LocalDate>();
        var shortened = new java.util.HashSet<LocalDate>();
        var holidays = new java.util.HashSet<LocalDate>();
        for (var date : dates) {
            var day = data.get(date);
            if (day != null ? day.isNonWorking() : date.getDayOfWeek().getValue() >= 6)
                nonWorking.add(date);
            if (day != null && day.getKind() == com.karyakina.domain.ProductionCalendarDay.Kind.SHORTENED)
                shortened.add(date);
            if (day != null
                && (day.getKind() == com.karyakina.domain.ProductionCalendarDay.Kind.HOLIDAY
                    || day.getKind() == com.karyakina.domain.ProductionCalendarDay.Kind.TRANSFERRED_DAY_OFF))
                holidays.add(date);
        }
        model.addAttribute("holidayDays", holidays);
        model.addAttribute("nonWorkingDays", nonWorking);
        model.addAttribute("shortenedDays", shortened);
        model.addAttribute("calendarDayLabels", calendarLabels(dates));
        model.addAttribute("calendarMissingYears", productionCalendar.missingYears(dates));
        model.addAttribute("calendarAdmin", currentUser(auth).getRole() == User.Role.ADMIN);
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
            .filter(t
                -> t.getStatus() == TaskStatus.ASSIGNED
                    || (t.getStatus() == TaskStatus.DONE && !t.getStartTime().toLocalDate().isBefore(from)))
            .filter(t
                -> isAdmin
                    || (isOperator
                            ? (t.getOperator() != null && t.getOperator().getId().equals(me.getId()))
                            : (t.getCreatedBy() != null && t.getCreatedBy().getId().equals(me.getId()))))
            .sorted(Comparator.comparing(SupportTask::getStartTime))
            .toList();
    }

    private Map<LocalDate, List<CalendarEntry>> groupByDay(List<LocalDate> days, Authentication auth) {
        carryover.carryOver();
        var viewer = currentUser(auth);
        boolean admin = viewer.getRole() == User.Role.ADMIN;
        var now = java.time.LocalDateTime.now(clock);
        var today = now.toLocalDate();
        Map<LocalDate, List<CalendarEntry>> result = new LinkedHashMap<>();
        days.forEach(day -> result.put(day, new ArrayList<>()));
        var all = taskRepository.findAll();
        var byId = all.stream().collect(java.util.stream.Collectors.toMap(SupportTask::getId, task -> task));
        var marks = admin ? work.findAll() : work.findAllByOperatorId(viewer.getId());
        for (var mark : marks) {
            if (!result.containsKey(mark.getWorkDate()))
                continue;
            var task = byId.get(mark.getTaskId());
            if (task != null && task.getOperator() != null
                && task.getOperator().getId().equals(mark.getOperatorId())
                && (task.getStatus() == TaskStatus.ASSIGNED && mark.getWorkDate().equals(today)
                    || task.getStatus() == TaskStatus.DONE && task.getCompletedAt() != null
                        && mark.getWorkDate().equals(task.getCompletedAt().toLocalDate())))
                continue;
            result.get(mark.getWorkDate())
                .add(new CalendarEntry(mark.getTaskId(), mark.getNumber(), mark.getTitle(),
                    mark.getPriority(), mark.getType(), mark.getOperatorName(), mark.getStartedAt(), null,
                    null, true, false, canRead(task, viewer), true, false, false, null));
        }
        for (var task : all) {
            if (task.getOperator() == null || !admin && !task.getOperator().getId().equals(viewer.getId()))
                continue;
            java.time.LocalDateTime start, end;
            LocalDate day;
            boolean done = task.getStatus() == TaskStatus.DONE;
            if (done) {
                if (task.getCompletedAt() == null)
                    continue;
                start = task.getCompletedAt();
                end = null;
                day = start.toLocalDate();
            } else if (task.getStatus() == TaskStatus.ASSIGNED) {
                start = task.getScheduledStart() != null ? task.getScheduledStart() : task.getStartTime();
                if (start == null)
                    continue;
                end = task.getScheduledEnd();
                day = start.toLocalDate();
                if (task.getPlanningConflict() != null && !task.getStartTime().toLocalDate().isAfter(today)) {
                    day = today;
                    start = today.atTime(task.getStartTime().toLocalTime());
                    end = null;
                }
            } else
                continue;
            if (!result.containsKey(day))
                continue;
            var due = task.getCompletionDeadline();
            boolean late = !done && due != null && due.isBefore(now);
            boolean soon = !done && !late && due != null && !due.isAfter(now.plusDays(1));
            final var displayDay = day;
            boolean began = marks.stream().anyMatch(mark
                -> mark.getTaskId().equals(task.getId()) && mark.getWorkDate().equals(displayDay)
                    && mark.getOperatorId().equals(task.getOperator().getId()));
            result.get(day).add(new CalendarEntry(task.getId(), task.getNumber(), task.getDisplayTitle(),
                task.getPriority(), task.getType(), task.getOperatorUsername(), start, end, due, false, done,
                canRead(task, viewer), began, late, soon, task.getPlanningConflict()));
        }
        result.values().forEach(entries
            -> entries.sort(Comparator.comparing(CalendarEntry::history)
                                .thenComparing(Comparator.comparingInt(CalendarEntry::priority).reversed())
                                .thenComparing(CalendarEntry::start)
                                .thenComparing(CalendarEntry::id)));
        return result;
    }
    private boolean canRead(SupportTask task, User user) {
        if (task == null)
            return false;
        try {
            access.requireRead(task, user);
            return true;
        } catch (org.springframework.security.access.AccessDeniedException ex) {
            return false;
        }
    }

    private User currentUser(Authentication authentication) {
        return userRepository.findByUsername(authentication.getName())
            .orElseThrow(()
                             -> new IllegalStateException(
                                 "Текущий пользователь не найден: " + authentication.getName()));
    }

    private String dayLabel(LocalDate day) {
        return WEEKDAY_NAMES[day.getDayOfWeek().getValue() - 1] + ", "
            + day.format(DateTimeFormatter.ofPattern("dd.MM"));
    }

    private String formatRange(LocalDate from, LocalDate to) {
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("dd.MM.yyyy");
        return from.format(fmt) + " – " + to.format(fmt);
    }
}
