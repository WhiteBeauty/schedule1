package com.karyakina.web;

import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskStatus;
import com.karyakina.domain.User;
import com.karyakina.repository.SupportTaskRepository;
import com.karyakina.repository.UserRepository;
import org.springframework.format.annotation.DateTimeFormat;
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

    public CalendarController(SupportTaskRepository taskRepository, UserRepository userRepository) {
        this.taskRepository = taskRepository;
        this.userRepository = userRepository;
    }

    @GetMapping("/week")
    public String week(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                        Model model, Authentication authentication) {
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
        model.addAttribute("tasksByDay", groupByDay(flatDays, authentication));
        model.addAttribute("currentMonth", firstOfMonth.getMonthValue());
        model.addAttribute("monthLabel", MONTH_NAMES[firstOfMonth.getMonthValue() - 1] + " " + firstOfMonth.getYear());
        model.addAttribute("prevDate", firstOfMonth.minusMonths(1));
        model.addAttribute("nextDate", firstOfMonth.plusMonths(1));
        model.addAttribute("monthAnchor", firstOfMonth);

        return "calendar-month";
    }

    private Map<LocalDate, List<SupportTask>> groupByDay(List<LocalDate> days, Authentication authentication) {
        LocalDate from = days.get(0);
        LocalDate toExclusive = days.get(days.size() - 1).plusDays(1);

        User me = currentUser(authentication);
        boolean isAdmin = me.getRole() == User.Role.ADMIN;
        boolean isOperator = me.getRole() == User.Role.OPERATOR;

        // Показываем только то, что реально стоит в чьём-то расписании: UNASSIGNED
        // ещё ни у кого не стоит по-настоящему (место появится только когда её
        // возьмут, см. ScheduleService.claimTask), PENDING_APPROVAL/REJECTED —
        // ещё/уже не настоящая задача (день 36, ждёт или не прошла одобрение
        // админа). Оператор видит только свои задачи, пользователь — только им
        // самим созданные, админ — всё (обзорный режим).
        List<SupportTask> tasks = taskRepository.findAllByStartTimeBetween(from.atStartOfDay(), toExclusive.atStartOfDay())
                .stream()
                .filter(t -> t.getStatus() == TaskStatus.ASSIGNED || t.getStatus() == TaskStatus.DONE)
                .filter(t -> isAdmin
                        || (isOperator ? (t.getOperator() != null && t.getOperator().getId().equals(me.getId()))
                                       : (t.getCreatedBy() != null && t.getCreatedBy().getId().equals(me.getId()))))
                .toList();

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
