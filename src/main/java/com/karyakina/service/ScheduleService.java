package com.karyakina.service;

import com.karyakina.domain.NotificationType;
import com.karyakina.domain.SupportTask;
import com.karyakina.domain.TaskHistory;
import com.karyakina.domain.TaskHistoryAction;
import com.karyakina.domain.TaskQualityReview;
import com.karyakina.domain.TaskStatus;
import com.karyakina.domain.TaskType;
import com.karyakina.domain.User;
import com.karyakina.repository.SupportTaskRepository;
import com.karyakina.repository.UserRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ScheduleService {
    private final SupportTaskRepository repository;
    private final UserRepository userRepository;
    private final SettingsService settingsService;
    private final NotificationService notificationService;
    private final TaskHistoryService taskHistoryService;
    private final PerformanceEvidenceService performanceEvidence;
    private final Clock clock;
    private final CompletionShiftService completionShifts;
    private final HistoricalTaskService historicalTasks;
    private final OperatorWorkPolicy workPolicy;
    private final TaskReminderService reminders;
    private final DailyPlanningService dailyPlanning;

    public ScheduleService(SupportTaskRepository repository, UserRepository userRepository,
        SettingsService settingsService, NotificationService notificationService,
        TaskHistoryService taskHistoryService, Clock clock, PerformanceEvidenceService performanceEvidence,
        CompletionShiftService completionShifts, HistoricalTaskService historicalTasks,
        OperatorWorkPolicy workPolicy, TaskReminderService reminders, DailyPlanningService dailyPlanning) {
        this.repository = repository;
        this.userRepository = userRepository;
        this.settingsService = settingsService;
        this.notificationService = notificationService;
        this.taskHistoryService = taskHistoryService;
        this.performanceEvidence = performanceEvidence;
        this.clock = clock;
        this.completionShifts = completionShifts;
        this.historicalTasks = historicalTasks;
        this.workPolicy = workPolicy;
        this.reminders = reminders;
        this.dailyPlanning = dailyPlanning;
    }

    /**
     * История изменений заявки (день 53, API-требование "нужна история") — отдаётся через REST, см.
     * SupportTaskController.
     */
    @Transactional
    public void recoverOrphanToPool(Long id, User actor) {
        if (actor.getRole() != User.Role.ADMIN)
            throw new org.springframework.security.access.AccessDeniedException(
                "Исправление доступно администратору");
        var task = lockTask(id);
        if (task.getStatus() != TaskStatus.ASSIGNED || task.getOperator() != null)
            throw new IllegalArgumentException("Исправлять можно только заявку в работе без исполнителя");
        task.setAddressedTo(null);
        task.setStatus(TaskStatus.UNASSIGNED);
        task.placementSucceeded();
        taskHistoryService.record(task, TaskHistoryAction.UPDATED,
            "Исправлена заявка без исполнителя: возвращена в общий пул", actor);
    }
    public List<SupportTask> linkedDuplicates(Long id) {
        return repository.findAllByDuplicateOfIdOrderByIdAsc(id);
    }

    public List<TaskHistory> getHistory(Long taskId) {
        return taskHistoryService.findForTask(taskId);
    }

    public List<TaskHistory> getOperatorDeclines() {
        return taskHistoryService.findDeclines();
    }

    public Map<Long, Long> taskNumbers(List<Long> ids) {
        return repository.findAllById(ids)
            .stream()
            .filter(task -> task.getNumber() != null)
            .collect(Collectors.toMap(SupportTask::getId, SupportTask::getNumber));
    }

    public Set<Long> findExistingTaskIds(List<Long> taskIds) {
        return repository.findAllById(taskIds)
            .stream()
            .filter(task -> !task.isDeleted())
            .map(SupportTask::getId)
            .collect(Collectors.toSet());
    }

    public List<SupportTask> getTasks() {
        return repository.findAllByOrderByStartTimeAsc();
    }

    public List<SupportTask> getTasks(User viewer) {
        return getTasks()
            .stream()
            .filter(task
                -> task.getStatus() != TaskStatus.UNASSIGNED || viewer.getRole() != User.Role.OPERATOR
                    || task.getPriority() <= viewer.getMaxPriority())
            .filter(task
                -> task.getStatus() != TaskStatus.PLACEMENT_PENDING || viewer.getRole() == User.Role.ADMIN
                    || task.getCreatedBy() != null && viewer.getId().equals(task.getCreatedBy().getId())
                    || task.getAddressedTo() != null && viewer.getId().equals(task.getAddressedTo().getId()))
            .toList();
    }

    /** Общий список — пул неадресованных срочных заявок, которые ещё никто не взял. */
    public List<SupportTask> getUnassignedTasks() {
        return repository.findAllByStatusOrderByPriorityDescStartTimeAsc(TaskStatus.UNASSIGNED)
            .stream()
            .sorted(Comparator.comparingInt(SupportTask::getPriority)
                        .reversed()
                        .thenComparing(SupportTask::getCompletionDeadline,
                            Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(SupportTask::getId))
            .toList();
    }

    public List<SupportTask> getUnassignedTasks(User viewer) {
        return getUnassignedTasks()
            .stream()
            .filter(task
                -> viewer.getRole() != User.Role.OPERATOR || task.getPriority() <= viewer.getMaxPriority())
            .toList();
    }

    @Transactional
    public void enqueueTask(SupportTask task) {
        validateTitle(task.getTitle());
        validateDuration(task.getDurationMinutes());
        validatePriority(task.getPriority());
        validateDepartment(task.getDepartment());
        LocalDateTime now = LocalDateTime.now(clock);
        if (task.getStartTime() == null)
            task.setStartTime(now);
        task.setSubmittedAt(now);
        task.setBackdateComment(null);
        if (task.getType() == TaskType.URGENT)
            task.setRequestedAt(now);
        prepareForPool(task, now);
        task.assignNumber(repository.nextPublicNumber());
        repository.save(task);
        taskHistoryService.record(
            task, TaskHistoryAction.CREATED, "Добавлена в общий пул", task.getCreatedBy());
    }

    @Transactional
    public void releasePendingToPool(Long id) {
        SupportTask task = lockTask(id);
        if (task.getStatus() != TaskStatus.PENDING_APPROVAL)
            return;
        if (task.isHistoricalEntry()) {
            historicalTasks.approve(task);
        } else {
            prepareForPool(task, LocalDateTime.now(clock));
            taskHistoryService.record(task, TaskHistoryAction.UPDATED,
                "Согласование отменено: заявка переведена в общий пул", null);
        }
    }

    private void prepareForPool(SupportTask task, LocalDateTime now) {
        task.setStatus(TaskStatus.UNASSIGNED);
        task.setApprovedAt(now);
        task.setOperator(null);
        task.setAddressedTo(null);
        task.setClaimedAt(null);
    }

    /**
     * {@code @SQLRestriction} на {@link SupportTask} фильтрует настоящие SQL-запросы,
     * но не ретроактивно прячет сущность, уже загруженную в текущую сессию Hibernate
     * (если её удалили и перечитали в той же транзакции — она отдастся из кэша
     * первого уровня без нового запроса). Явная проверка здесь делает soft-delete
     * надёжным независимо от границ транзакции, не только "обычно работает".
     */
    public SupportTask getTask(Long id) {
        if (org.springframework.transaction.support.TransactionSynchronizationManager
                .isActualTransactionActive()
            && !org.springframework.transaction.support.TransactionSynchronizationManager
                    .isCurrentTransactionReadOnly())
            return lockTask(id);
        SupportTask task =
            repository.findById(id).orElseThrow(() -> new IllegalArgumentException("Задача не найдена"));
        if (task.isDeleted()) {
            throw new IllegalArgumentException("Задача не найдена");
        }
        return task;
    }

    /**
     * Автоматическое размещение без адресации — для системных источников задач
     * (повторяющиеся по расписанию, импорт из файла, сидер): там нет человека,
     * который выбирает конкретного оператора, поэтому система сама берёт
     * наименее загруженного. Человеческая форма создания заявки использует
     * {@link #addPlannedTask(SupportTask, Long)} с явной адресацией.
     */
    @Transactional
    public void addPlannedTask(SupportTask task) {
        addTaskAutoAssigned(task);
    }

    @Transactional
    public void addUrgentTask(SupportTask task) {
        LocalDateTime now = LocalDateTime.now(clock);
        if (task.getStartTime() == null) {
            task.setStartTime(now);
        }
        task.setRequestedAt(now);

        addTaskAutoAssigned(task);
    }

    /** Плановая задача обязательно адресуется конкретному оператору при создании. */
    @Transactional
    public void addPlannedTask(SupportTask task, Long addressedToId) {
        addTaskAddressed(task, addressedToId, true, LocalDateTime.now(clock));
    }

    /**
     * Срочная задача может быть адресована конкретному оператору (сразу попадает
     * в его личное расписание) или оставлена без адресата — тогда она висит в
     * общем списке со статусом UNASSIGNED, пока кто-то из операторов её не возьмёт
     * (см. день 25).
     */
    @Transactional
    public void createAddressedOrQueue(SupportTask task, Long operatorId) {
        createAddressedOrQueue(task, operatorId, false);
    }

    private void createAddressedOrQueue(SupportTask task, Long operatorId, boolean recurring) {
        validateTitle(task.getTitle());
        validateDepartment(task.getDepartment());
        validateDuration(task.getDurationMinutes());
        validatePriority(task.getPriority());
        User operator = requireOperator(operatorId);
        requirePriorityAccess(operator, task.getPriority());
        LocalDateTime now = LocalDateTime.now(clock);
        if (task.getStartTime() == null)
            task.setStartTime(now);
        if (!recurring)
            validateBackdating(task.getStartTime(), task.getBackdateComment(), now);
        String reason = workPolicy.unavailableReason(operator);
        if (task.getType() == TaskType.URGENT)
            task.setRequestedAt(now);
        if (reason == null) {
            addTaskAddressed(task, operatorId, true, now, recurring);
            return;
        }
        task.setAddressedTo(operator);
        task.setStatus(TaskStatus.PLACEMENT_PENDING);
        task.setSubmittedAt(now);
        task.setApprovedAt(now);
        task.placementFailed(reason, now);
        task.assignNumber(repository.nextPublicNumber());
        repository.save(task);
        taskHistoryService.record(
            task, TaskHistoryAction.CREATED, "Ожидает размещения. " + reason, task.getCreatedBy());
    }

    @Transactional
    public void retryPlacement(Long id) {
        SupportTask task = lockTask(id);
        if (task.getStatus() != TaskStatus.PLACEMENT_PENDING)
            return;
        User operator = task.getAddressedTo();
        if (operator == null)
            throw new IllegalArgumentException("Не указан исполнитель");
        operator = requireOperator(operator.getId());
        requirePriorityAccess(operator, task.getPriority());
        workPolicy.requireCanTakeWork(operator);
        task.setOperator(operator);
        task.setStatus(TaskStatus.ASSIGNED);
        LocalDateTime now = LocalDateTime.now(clock);
        task.setClaimedAt(now);
        task.setCompletionDueAt(task.getCompletionDeadline());
        LocalDateTime planned = task.getStartTime().isBefore(now) ? now : task.getStartTime();
        task.setStartTime(fitStart(task, planned));
        task.placementSucceeded();
        taskHistoryService.record(
            task, TaskHistoryAction.UPDATED, "Размещена из очереди неразмещённых", null);
        notificationService.notify(operator, NotificationType.TASK_ASSIGNED,
            "Вам размещена заявка №" + task.getNumber() + " «" + task.getTitle() + "»", myTasksLink(task));
        resolveOverlaps(task.getOperator() == null ? null : task.getOperator().getId());
        performanceEvidence.onAssigned(task, LocalDateTime.now(clock));
        notifyAbsenceWarning(operator, task);
    }

    @Transactional
    public void addRecurringInstance(SupportTask task, Long operatorId) {
        createAddressedOrQueue(task, operatorId, true);
    }

    @Transactional
    public void addUrgentTask(SupportTask task, Long addressedToId) {
        LocalDateTime now = LocalDateTime.now(clock);
        if (task.getStartTime() == null) {
            task.setStartTime(now);
        }
        task.setRequestedAt(now);

        // Передаём именно этот now дальше (не даём addTaskAddressed вычислить
        // свежий) — иначе startTime, только что выставленный в "сейчас" строкой
        // выше, редко но воспроизводимо оказывался "раньше" следующего now(),
        // вычисленного чуть позже внутри validateBackdating (день 57, живая
        // проверка поймала это как изредка падающее "нужно указать комментарий"
        // для заявки без явной даты вообще).
        addTaskAddressed(task, addressedToId, false, now);
    }

    /**
     * Заявка от пользователя (не от админа) — сразу не становится активной,
     * уходит в очередь на одобрение админу (день 36, по просьбе Елизаветы —
     * "всё всё всё проходит через админа"). Админ одобряет (заявка становится
     * обычной UNASSIGNED/ASSIGNED как раньше) либо отклоняет с комментарием.
     * Создание самим админом эту очередь не проходит — см. {@link #addPlannedTask(SupportTask, Long)}.
     */
    @Transactional
    public SupportTask submitPlannedForApproval(SupportTask task, Long addressedToId) {
        return submitForApproval(task, addressedToId, true, LocalDateTime.now(clock));
    }

    /**
     * То же самое для срочной — адресация необязательна, как и у обычного
     * {@link #addUrgentTask(SupportTask, Long)}. requestedAt (для расчёта SLA)
     * намеренно НЕ ставится здесь — таймер реакции стартует только с момента
     * одобрения ({@link #approveTask}), иначе время на рассмотрение админом
     * несправедливо съедало бы бюджет 15 минут.
     */
    @Transactional
    public SupportTask submitUrgentForApproval(SupportTask task, Long addressedToId) {
        LocalDateTime now = LocalDateTime.now(clock);
        if (task.getStartTime() == null) {
            task.setStartTime(now);
        }
        // Тот же now, не даём submitForApproval вычислить свежий — см. пояснение в addUrgentTask.
        return submitForApproval(task, addressedToId, false, now);
    }

    private SupportTask submitForApproval(
        SupportTask task, Long addressedToId, boolean addressingRequired, LocalDateTime now) {
        validateTitle(task.getTitle());
        validateDuration(task.getDurationMinutes());
        validatePriority(task.getPriority());
        validateDepartment(task.getDepartment());
        if (task.getStartTime() == null)
            task.setStartTime(now);
        validateBackdating(task.getStartTime(), task.getBackdateComment(), now);
        if (!task.getStartTime().isBefore(now.truncatedTo(java.time.temporal.ChronoUnit.MINUTES))) {
            task.setBackdateComment(null);
        }

        if (addressedToId != null) {
            User addressed = requireOperator(addressedToId);
            requirePriorityAccess(addressed, task.getPriority());
            task.setAddressedTo(addressed);
        } else if (addressingRequired) {
            throw new IllegalArgumentException("Плановую задачу нужно адресовать конкретному оператору");
        }

        // Момент подачи — стадия 1 (создание → одобрение, день 48) стартует
        // здесь; approvedAt/claimedAt появятся только при решении админа.
        task.setSubmittedAt(now);
        task.setStatus(TaskStatus.PENDING_APPROVAL);
        task.assignNumber(repository.nextPublicNumber());
        repository.save(task);
        taskHistoryService.record(
            task, TaskHistoryAction.CREATED, "Подана на рассмотрение", task.getCreatedBy());
        return task;
    }

    public List<SupportTask> getPendingApprovalTasks() {
        return repository.findAllByStatusOrderByPriorityDescStartTimeAsc(TaskStatus.PENDING_APPROVAL);
    }

    /**
     * Одобрить заявку, ожидающую рассмотрения — она становится обычной
     * UNASSIGNED (если не адресована) или ASSIGNED (если адресована, с
     * уведомлением оператору — ровно как при обычном создании). Для срочной
     * здесь же, в момент одобрения, а не создания, стартует её SLA-таймер
     * (requestedAt) — см. {@link #submitUrgentForApproval}.
     */
    @Transactional
    public void approveTask(Long taskId) {
        SupportTask task = lockTask(taskId);
        if (task.getStatus() != TaskStatus.PENDING_APPROVAL) {
            throw new IllegalArgumentException("Заявка не ожидает одобрения");
        }

        LocalDateTime now = LocalDateTime.now(clock);
        if (task.getType() == TaskType.URGENT) {
            task.setRequestedAt(now);
        }
        if (task.isHistoricalEntry()) {
            historicalTasks.approve(task);
            taskHistoryService.record(
                task, TaskHistoryAction.APPROVED, "Подтверждена историческая работа", null);
            return;
        }
        // Стадия 1 (создание → одобрение, день 48) завершается здесь.
        task.setApprovedAt(now);

        User operator = task.getAddressedTo();
        if (operator != null) {
            requirePriorityAccess(operator, task.getPriority());
            task.setOperator(operator);
            task.setStatus(TaskStatus.ASSIGNED);
            LocalDateTime baseline = task.getType() == TaskType.URGENT ? now : task.getStartTime();
            task.setStartTime(fitStart(task, baseline));
            // Адресована — исполнитель появляется в тот же момент, что и одобрение.
            task.setClaimedAt(now);
            notificationService.notify(operator, NotificationType.TASK_ASSIGNED,
                "Вам адресована новая задача «" + task.getTitle() + "»", myTasksLink(task));
        } else {
            task.setStatus(TaskStatus.UNASSIGNED);
            if (task.getType() == TaskType.URGENT) {
                task.setStartTime(now);
            }
        }

        taskHistoryService.record(task, TaskHistoryAction.APPROVED, null, null);
        resolveOverlaps(task.getOperator() == null ? null : task.getOperator().getId());
        performanceEvidence.onAssigned(task, now);
        if (task.getOperator() != null)
            notifyAbsenceWarning(task.getOperator(), task);
    }

    /** Отклонить заявку, ожидающую рассмотрения — терминально, с комментарием для создателя. */
    @Transactional
    public void rejectTask(Long taskId, String comment) {
        if (comment == null || comment.isBlank()) {
            throw new IllegalArgumentException("Нужно указать причину отклонения");
        }

        SupportTask task = getTask(taskId);
        if (task.getStatus() != TaskStatus.PENDING_APPROVAL) {
            throw new IllegalArgumentException("Заявка не ожидает одобрения");
        }

        task.setStatus(TaskStatus.REJECTED);
        reminders.cancelForTask(task.getId());
        task.setRejectionComment(comment);
        taskHistoryService.record(task, TaskHistoryAction.REJECTED, comment, null);

        if (task.getCreatedBy() != null) {
            notificationService.notify(task.getCreatedBy(), NotificationType.TASK_REJECTED,
                "Заявка «" + task.getTitle() + "» отклонена: " + comment, myTasksLink(task));
        }
    }

    /**
     * Создатель просит отменить уже взятую (ASSIGNED) заявку — пока ждёт
     * решения админа, заявка остаётся как есть и продолжает выполняться
     * (день 37). Отменить напрямую свою ещё не взятую (UNASSIGNED/PENDING_APPROVAL)
     * заявку можно и так, см. {@link #canEditOrDelete} — этот путь только для
     * того, что уже невозможно удалить самостоятельно.
     */
    /**
     * Создатель отменяет уже взятую заявку — сразу, без одобрения админа (день
     * 46: раньше это был запрос, который решал админ, по итогам фидбэка Елизаветы
     * "он не должен подтверждать" эту кнопку сделали прямым действием). Оператор,
     * который вёл заявку, узнаёт об отмене.
     */
    @Transactional
    public void cancelTask(Long taskId, Long creatorId) {
        SupportTask task = lockTask(taskId);
        if (task.getCreatedBy() == null || !task.getCreatedBy().getId().equals(creatorId)) {
            throw new IllegalArgumentException("Отменить можно только свою заявку");
        }
        if (task.getStatus() != TaskStatus.ASSIGNED) {
            throw new IllegalArgumentException("Отменить можно только уже взятую в работу заявку");
        }

        performanceEvidence.onReleased(task, LocalDateTime.now(clock), false);
        task.setStatus(TaskStatus.CANCELLED);
        reminders.cancelForTask(task.getId());
        taskHistoryService.record(task, TaskHistoryAction.CANCELLED, null, task.getCreatedBy());
        if (task.getOperator() != null) {
            notificationService.notify(task.getOperator(), NotificationType.TASK_CANCELLED,
                "Создатель отменил заявку «" + task.getTitle() + "», которую вы вели", myTasksLink(task));
        }

        resolveOverlaps(task.getOperator() == null ? null : task.getOperator().getId());
    }

    /**
     * Оператор снимает с себя любую свою текущую (ASSIGNED) заявку, с
     * обязательной причиной — сразу, без одобрения админа (день 46, та же
     * правка, что и у {@link #cancelTask}). Заявка возвращается в общий список
     * (UNASSIGNED), создатель узнаёт, что придётся подождать, пока её возьмёт
     * кто-то другой.
     */
    @Transactional
    public void declineTask(Long taskId, Long operatorId, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("Нужно указать причину отказа");
        }

        SupportTask task = lockTask(taskId);
        if (task.getOperator() == null || !task.getOperator().getId().equals(operatorId)) {
            throw new IllegalArgumentException("Отказаться может только оператор, который ведёт эту заявку");
        }
        if (task.getStatus() != TaskStatus.ASSIGNED) {
            throw new IllegalArgumentException("Отказаться можно только от заявки, которая сейчас в работе");
        }

        User decliningOperator = task.getOperator();
        performanceEvidence.onReleased(task, LocalDateTime.now(clock), false);
        String comment = reason.trim();
        task.setOperator(null);
        task.setAddressedTo(null);
        task.setClaimedAt(null);
        task.setComplexity(null);
        task.setStatus(TaskStatus.UNASSIGNED);
        reminders.cancelForTask(taskId);
        taskHistoryService.record(task, TaskHistoryAction.DECLINED, comment, decliningOperator);
        String message = "Оператор " + decliningOperator.getUsername() + " отказался от заявки «"
            + task.getTitle() + "». Причина: " + comment;
        for (User admin : userRepository.findByRole(User.Role.ADMIN)) {
            notificationService.notify(admin, NotificationType.TASK_DECLINED, message,
                "/schedule/" + taskId + "/edit?from=declines");
        }
        if (task.getCreatedBy() != null && task.getCreatedBy().getRole() != User.Role.ADMIN) {
            notificationService.notify(task.getCreatedBy(), NotificationType.TASK_DECLINED,
                message + ". Заявка снова в общем списке", myTasksLink(task));
        }

        resolveOverlaps(decliningOperator.getId());
    }

    @Transactional
    public void releaseForAbsence(Long operatorId, LocalDateTime assignedBefore, String reason) {
        LocalDateTime now = LocalDateTime.now(clock);
        for (SupportTask task : repository.findAssignedForUpdate(operatorId)) {
            if (task.getClaimedAt() != null && !task.getClaimedAt().isBefore(assignedBefore)) {
                continue;
            }
            User operator = task.getOperator();
            performanceEvidence.onReleased(task, now, false);
            task.setCompletionDueAt(task.getCompletionDeadline());
            if (task.getDurationMonths() == null && task.getDurationMinutes() < 1440) {
                long elapsed = WorkCalendar.workingMinutesBetween(task.getStartTime(), now);
                long remaining = task.getDurationMinutes() - elapsed;
                if (remaining > 0)
                    task.setDurationMinutes((int) remaining);
            }
            task.setOperator(null);
            task.setAddressedTo(null);
            task.setClaimedAt(null);
            task.setComplexity(null);
            task.setStatus(TaskStatus.UNASSIGNED);
            reminders.cancelForTask(task.getId());
            taskHistoryService.record(task, TaskHistoryAction.UPDATED, reason, null);
            String message = "Заявка «" + task.getTitle() + "» возвращена в общий список. " + reason;
            notificationService.notify(
                operator, NotificationType.ADMIN_MESSAGE, message, "/schedule/" + task.getId() + "/edit");
            if (task.getCreatedBy() != null && !task.getCreatedBy().getId().equals(operatorId)) {
                notificationService.notify(task.getCreatedBy(), NotificationType.ADMIN_MESSAGE, message,
                    "/schedule/" + task.getId() + "/edit");
            }
        }
    }

    public String absenceWarning(Long operatorId) {
        return performanceEvidence.absenceWarning(operatorId);
    }

    private SupportTask lockTask(Long taskId) {
        repository.findOperatorId(taskId).ifPresent(operatorId -> {
            userRepository.findLockedById(operatorId);
            repository.findAssignedForUpdate(operatorId);
        });
        return repository.findLockedById(taskId)
            .filter(task -> !task.isDeleted())
            .orElseThrow(() -> new IllegalArgumentException("Задача не найдена"));
    }

    @Transactional
    public void updateTask(Long id, String title, int durationMinutes, LocalDateTime newStartTime,
        String department, int priority, String description, String backdateComment, Long currentUserId) {
        updateTask(id, title, durationMinutes, null, newStartTime, department, priority, description,
            backdateComment, currentUserId);
    }

    @Transactional
    public void updateTask(Long id, String title, int durationMinutes, Integer durationMonths,
        LocalDateTime newStartTime, String department, int priority, String description,
        String backdateComment, Long currentUserId) {
        updateTask(id, title, durationMinutes, durationMonths, newStartTime, department, priority,
            description, backdateComment, currentUserId, null);
    }

    @Transactional
    public void updateTask(Long id, String title, int durationMinutes, Integer durationMonths,
        LocalDateTime newStartTime, String department, int priority, String description,
        String backdateComment, Long currentUserId, String changeComment) {
        updateTask(id, title, durationMinutes, durationMonths, newStartTime, department, priority,
            description, backdateComment, currentUserId, changeComment, null, null);
    }

    @Transactional
    public void updateTask(Long id, String title, int durationMinutes, Integer durationMonths,
        LocalDateTime newStartTime, String department, int priority, String description,
        String backdateComment, Long currentUserId, String changeComment, Integer estimatedMinutes,
        LocalDateTime due) {
        updateTask(id, title, durationMinutes, durationMonths, newStartTime, department, priority,
            description, backdateComment, currentUserId, changeComment, estimatedMinutes, due, null);
    }
    @Transactional
    public void updateTask(Long id, String title, int durationMinutes, Integer durationMonths,
        LocalDateTime newStartTime, String department, int priority, String description,
        String backdateComment, Long currentUserId, String changeComment, Integer estimatedMinutes,
        LocalDateTime due, com.karyakina.domain.RecurrenceUnit unit) {
        if (changeComment != null && changeComment.length() > 2000)
            throw new IllegalArgumentException("Пояснение — не больше 2000 символов");
        SupportTask task = getTask(id);
        requireCanManage(task, currentUserId);

        validateTitle(title);
        validateDuration(durationMinutes);
        validatePriority(priority);
        validateDepartment(department);

        TaskContent previousContent = TaskContent.of(task);
        task.setTitle(title);
        task.setDurationMinutes(durationMinutes);
        task.setDurationMonths(durationMonths);
        task.setDepartment(department);
        if (priority != task.getPriority() && task.getOperator() != null) {
            requirePriorityAccess(task.getOperator(), priority);
        }
        task.setPriority(priority);
        task.setDescription(description);

        LocalDateTime originalStart = task.getStartTime();
        LocalDateTime targetStart =
            (task.getType() == TaskType.PLANNED && newStartTime != null) ? newStartTime : originalStart;
        // Только для плановых, и только если дату реально ДВИГАЮТ — у срочных
        // startTime всегда "сейчас" на момент создания и со временем неизбежно
        // оказывается в прошлом просто от течения времени; и если плановую
        // просто перередактировали (title/описание), не трогая дату, которая
        // уже была в прошлом на момент создания — заново оправдываться не нужно,
        // "задним числом" — это именно ДЕЙСТВИЕ переноса даты назад (день 49).
        if (task.getType() == TaskType.PLANNED && !targetStart.equals(originalStart)) {
            validateBackdating(targetStart, backdateComment, LocalDateTime.now(clock));
            task.setBackdateComment(backdateComment);
        }
        task.setStartTime(fitStart(task, targetStart));
        if (unit != null)
            task.setRequestedDurationUnit(unit);
        if (estimatedMinutes != null)
            task.setEstimatedWorkMinutes(estimatedMinutes);
        if (due != null) {
            var previousDue = task.getCompletionDeadline();
            if (previousDue == null
                || !due.equals(previousDue.truncatedTo(java.time.temporal.ChronoUnit.MINUTES)))
                task.setCompletionDueAt(due);
        }

        if (!java.util.Objects.equals(previousContent.due(), task.getCompletionDeadline()))
            performanceEvidence.reviseActiveDeadline(task);
        boolean contentChanged = !previousContent.equals(TaskContent.of(task));
        if (contentChanged || changeComment != null && !changeComment.isBlank()) {
            User actor = actorOrNull(currentUserId);
            if (contentChanged)
                task.markContentEdited(LocalDateTime.now(clock), actor == null ? null : actor.getUsername());
            taskHistoryService.record(task, TaskHistoryAction.UPDATED,
                describeChanges(previousContent, TaskContent.of(task), changeComment), actor);
        }
        resolveOverlaps(task.getOperator() == null ? null : task.getOperator().getId());
    }

    /**
     * Оператор берёт неадресованную заявку из общего списка в своё личное
     * расписание. Проверяет дневной лимит и атомарно клеймит задачу на уровне
     * БД ({@link SupportTaskRepository#claim}) — если два оператора жмут
     * "Взять" одновременно, второй получит понятную ошибку, а не задвоение.
     * Реальное место в расписании задача получает только сейчас (в момент
     * взятия), а не в момент создания — до этого она нигде не стояла.
     */
    @Transactional
    public void claimTask(Long taskId, Long operatorId) {
        takeTask(taskId, operatorId, null);
    }

    @Transactional
    public void assignTask(Long taskId, Long operatorId, User admin) {
        if (admin.getRole() != User.Role.ADMIN) {
            throw new IllegalArgumentException("Назначить заявку может только администратор");
        }
        takeTask(taskId, operatorId, admin);
    }

    private void takeTask(Long taskId, Long operatorId, User admin) {
        User operator = userRepository.findLockedById(operatorId)
                            .filter(candidate -> candidate.getRole() == User.Role.OPERATOR)
                            .orElseThrow(() -> new IllegalArgumentException("Оператор не найден"));
        SupportTask task = lockTask(taskId);
        if (task.getStatus() != TaskStatus.UNASSIGNED) {
            throw new IllegalArgumentException("Заявка уже взята или недоступна для взятия");
        }

        // "Взять" теперь разрешено и по выходным (день 35) — здесь сдвигаем только
        // по часам (08:00-16:00), не по дням недели. Дневной лимит проверяем именно
        // на тот день, куда задача в итоге встанет — иначе подсчёт "на сегодня" и
        // фактическое размещение расходятся, и лимит можно было бы обойти.
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime placedStart = fitStart(task,
            task.getStartTime() != null && task.getStartTime().isAfter(now) ? task.getStartTime() : now);

        requirePriorityAccess(operator, task.getPriority());
        workPolicy.requireCanTakeWork(operator);
        int limit = effectiveDailyLimit(operator);
        if (limit > 0 && countActiveTasksOnDay(operator, placedStart.toLocalDate()) >= limit) {
            throw new IllegalArgumentException("Дневной лимит заявок исчерпан (" + limit + " в день)");
        }

        // claimedAt — реальный момент взятия (не placedStart, которое подогнано
        // под рабочее окно и может быть в будущем) — стадия 2 (день 48) заканчивается здесь.
        int updated = repository.claim(taskId, operator, placedStart, now);
        if (updated == 0) {
            throw new IllegalArgumentException("Заявку уже взяли — обновите список");
        }
        SupportTask assigned = getTask(taskId);
        if (admin != null) {
            assigned.setAddressedTo(operator);
            notificationService.notify(operator, NotificationType.TASK_ASSIGNED,
                "Вам назначена заявка «" + task.getTitle() + "»", myTasksLink(task));
        }
        taskHistoryService.record(assigned, TaskHistoryAction.CLAIMED,
            admin == null ? null : "Назначено оператору " + operator.getUsername(),
            admin == null ? operator : admin);
        if (task.getCreatedBy() != null) {
            notificationService.notify(task.getCreatedBy(), NotificationType.TASK_CLAIMED,
                "Ваша заявка «" + task.getTitle() + "» в работе у оператора " + operator.getUsername(),
                myTasksLink(task));
        }

        resolveOverlaps(operator.getId());
        performanceEvidence.onAssigned(assigned, now);
        notifyAbsenceWarning(operator, assigned);
    }

    public record ClaimAvailability(boolean allowed, String reason) {}

    public ClaimAvailability claimAvailability(SupportTask task, User viewer) {
        if (task.getStatus() != TaskStatus.UNASSIGNED)
            return new ClaimAvailability(false, null);
        if (viewer.getRole() != User.Role.OPERATOR) {
            return new ClaimAvailability(
                false, "Взять заявку в работу может пользователь с ролью «Оператор»");
        }
        if (task.getPriority() > viewer.getMaxPriority()) {
            return new ClaimAvailability(false,
                "Ваш допуск — до приоритета " + viewer.getMaxPriority() + ". Приоритет этой заявки выше.");
        }
        String shiftReason = workPolicy.unavailableReason(viewer);
        if (shiftReason != null)
            return new ClaimAvailability(false, shiftReason);
        LocalDate day =
            WorkCalendar.fitIntoWorkingWindowAnyDay(LocalDateTime.now(clock), task.getDurationMinutes())
                .toLocalDate();
        int limit = effectiveDailyLimit(viewer);
        if (limit > 0 && countActiveTasksOnDay(viewer, day) >= limit) {
            return new ClaimAvailability(false,
                "Дневной лимит заявок исчерпан (" + limit + " в день) на "
                    + day.format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy")));
        }
        return new ClaimAvailability(true, null);
    }

    /** Сколько активных (не DONE) задач уже стоит сегодня у оператора — для дневного лимита. */
    public long countActiveTasksToday(User operator) {
        return countActiveTasksOnDay(operator, LocalDateTime.now(clock).toLocalDate());
    }

    public boolean isDueSoon(SupportTask task) {
        return task.getCompletionDeadline() != null
            && !task.getCompletionDeadline().isAfter(LocalDateTime.now(clock).plusDays(1));
    }

    public boolean canPromote(SupportTask task, User user) {
        return task.getType() == TaskType.PLANNED
            && (task.getStatus() == TaskStatus.ASSIGNED || task.getStatus() == TaskStatus.UNASSIGNED)
            && isDueSoon(task)
            && (user.getRole() == User.Role.ADMIN
                || (task.getOperator() != null && user.getId().equals(task.getOperator().getId()))
                || (task.getCreatedBy() != null && user.getId().equals(task.getCreatedBy().getId())));
    }

    @Transactional
    public void promote(Long taskId, User actor) {
        SupportTask task = lockTask(taskId);
        if (!canPromote(task, actor)) {
            throw new IllegalArgumentException(
                "Повысить срочность можно для активной плановой заявки с близким сроком");
        }
        task.setType(TaskType.URGENT);
        task.markContentEdited(LocalDateTime.now(clock), actor.getUsername());
        task.setRequestedAt(LocalDateTime.now(clock));
        taskHistoryService.record(task, TaskHistoryAction.UPDATED, "Заявка переведена в срочные", actor);
    }

    public TaskQualityReview qualityReview(Long taskId) {
        return performanceEvidence.reviewFor(taskId);
    }

    /**
     * Действующий дневной лимит оператора (день 55) — свой индивидуальный,
     * если он задан (вручную админом или авторассчётом по выработке), иначе
     * общий из настроек (так начинает каждый новый оператор, пока за ним
     * нет истории).
     */
    private void notifyAbsenceWarning(User operator, SupportTask task) {
        String warning = absenceWarning(operator.getId());
        if (warning != null) {
            notificationService.notify(operator, NotificationType.ADMIN_MESSAGE, warning, myTasksLink(task));
        }
    }

    public int effectiveDailyLimit(User operator) {
        return operator.getDailyTaskLimit() != null ? operator.getDailyTaskLimit()
                                                    : settingsService.getOperatorDailyTaskLimit();
    }

    private long countActiveTasksOnDay(User operator, LocalDate day) {
        LocalDateTime startOfDay = day.atStartOfDay();
        LocalDateTime endOfDay = startOfDay.plusDays(1);

        return repository.findAllByStartTimeBetween(startOfDay, endOfDay)
            .stream()
            .filter(t -> t.getOperator() != null && t.getOperator().getId().equals(operator.getId()))
            .filter(t -> t.getStatus() != TaskStatus.DONE && t.getStatus() != TaskStatus.CANCELLED)
            .count();
    }

    /**
     * Завершить заявку может либо оператор, который её ведёт, либо пользователь,
     * который её создал — больше никто. Завершить можно только то, что уже
     * взято в работу (ASSIGNED); неадресованную заявку из общего списка
     * завершать нечего — над ней ещё никто не работает.
     */
    @Transactional
    public void completeTask(Long taskId, Long currentUserId) {
        SupportTask task = lockTask(taskId);

        if (task.getStatus() == TaskStatus.UNASSIGNED) {
            throw new IllegalArgumentException("Заявку сначала нужно взять в работу");
        }
        if (task.getStatus() == TaskStatus.DONE) {
            throw new IllegalArgumentException("Заявка уже завершена");
        }
        if (task.getStatus() != TaskStatus.ASSIGNED) {
            throw new IllegalArgumentException("Завершить можно только заявку в работе");
        }

        boolean isAssignedOperator =
            task.getOperator() != null && task.getOperator().getId().equals(currentUserId);
        boolean isCreator = task.getCreatedBy() != null && task.getCreatedBy().getId().equals(currentUserId);
        if (!isAssignedOperator && !isCreator) {
            throw new IllegalArgumentException(
                "Завершить заявку может только оператор, который её ведёт, или её создатель");
        }

        User currentUser = userRepository.findById(currentUserId)
                               .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден"));

        LocalDateTime theoreticalEnd = task.getEndTime();

        task.setStatus(TaskStatus.DONE);
        reminders.cancelForTask(task.getId());
        task.setCompletedAt(LocalDateTime.now(clock));
        completionShifts.record(task, task.getCompletedAt());
        task.setCompletionDueAt(task.getCompletionDeadline());
        performanceEvidence.onReleased(task, task.getCompletedAt(), true);
        task.setCompletedBy(currentUser);
        taskHistoryService.record(task, TaskHistoryAction.COMPLETED,
            Boolean.TRUE.equals(task.getCompletedOutsideShift())
                ? "Завершено вне смены. " + task.getCompletionShiftLabel()
                : null,
            currentUser);

        // Создатель узнаёт, что заявку закончили — если завершил не он сам (день
        // 46: этого уведомления не было вовсе, баг из фидбэка Елизаветы).
        if (task.getCreatedBy() != null && !task.getCreatedBy().getId().equals(currentUserId)) {
            notificationService.notify(task.getCreatedBy(), NotificationType.TASK_COMPLETED,
                "Ваша заявка «" + task.getTitle() + "» завершена", myTasksLink(task));
        }

        for (SupportTask duplicate : repository.findAllByDuplicateOfIdOrderByIdAsc(taskId)) {
            if (duplicate.getCreatedBy() != null) {
                notificationService.notify(duplicate.getCreatedBy(), NotificationType.TASK_COMPLETED,
                    "Основная заявка №" + task.getNumber() + " для вашей заявки №" + duplicate.getNumber()
                        + " завершена",
                    "/schedule/" + duplicate.getId() + "/edit");
            }
        }
        if (task.getEstimatedWorkMinutes() == null)
            rescheduleFollowingTasks(task, theoreticalEnd);
        else
            resolveOverlaps(task.getOperator() == null ? null : task.getOperator().getId());
    }

    /**
     * День 39: если заявку завершили раньше или позже теоретического конца
     * (startTime + durationMinutes), последующие задачи того же оператора
     * сдвигаются на ту же разницу — закончил раньше, значит расписание
     * сжимается, закончил позже — всё, что после, отъезжает на то же время.
     * Перенос на следующий рабочий день при выходе за пределы текущего
     * делает сам {@link WorkCalendar#fitIntoWorkingWindow}. Чужих операторов
     * не трогаем — у каждого своя независимая шкала времени (как и в
     * {@link #resolveOverlaps()}).
     */
    private void rescheduleFollowingTasks(SupportTask completedTask, LocalDateTime theoreticalEnd) {
        if (completedTask.getOperator() == null) {
            return;
        }
        Duration delta = Duration.between(theoreticalEnd, completedTask.getCompletedAt());
        if (delta.isZero()) {
            return;
        }

        List<SupportTask> following =
            repository.findAllByOrderByStartTimeAsc()
                .stream()
                .filter(t
                    -> t.getOperator() != null
                        && t.getOperator().getId().equals(completedTask.getOperator().getId()))
                .filter(t -> t.getStatus() == TaskStatus.ASSIGNED && !t.isCarriedOver())
                .filter(t -> t.getStartTime().isAfter(completedTask.getStartTime()))
                .sorted(Comparator.comparing(SupportTask::getStartTime))
                .toList();

        if (following.isEmpty()) {
            return;
        }

        for (SupportTask task : following) {
            task.setStartTime(fitStart(task, task.getStartTime().plus(delta)));
        }

        resolveOverlaps(completedTask.getOperator() == null ? null : completedTask.getOperator().getId());
    }

    /**
     * Сложность (1–7) — субъективная оценка оператора, который ведёт задачу
     * (день 33), в отличие от приоритета, который ставит создатель. Можно
     * указать, как только задача у него в работе (ASSIGNED), и поменять потом,
     * даже после завершения (DONE) — если оператор "не угадал" заранее.
     */
    @Transactional
    public void setComplexity(Long taskId, Long operatorId, int complexity) {
        if (complexity < SupportTask.MIN_COMPLEXITY || complexity > SupportTask.MAX_COMPLEXITY) {
            throw new IllegalArgumentException("Сложность должна быть от " + SupportTask.MIN_COMPLEXITY
                + " до " + SupportTask.MAX_COMPLEXITY);
        }

        SupportTask task = getTask(taskId);
        if (task.getStatus() != TaskStatus.ASSIGNED && task.getStatus() != TaskStatus.DONE) {
            throw new IllegalArgumentException(
                "Сложность можно указать только для заявки, которая уже в работе");
        }
        if (task.getOperator() == null || !task.getOperator().getId().equals(operatorId)) {
            throw new IllegalArgumentException(
                "Указать сложность может только оператор, который ведёт эту заявку");
        }

        task.setComplexity(complexity);
    }

    /**
     * Soft-delete (день 53, API-требование "нельзя удалять БД") — заявка
     * помечается удалённой и перестаёт быть видна (см. {@code @SQLRestriction}
     * на {@link SupportTask}), но физически остаётся в таблице вместе со всей
     * своей историей.
     */
    @Transactional
    public void deleteTask(Long id, Long currentUserId) {
        SupportTask task = lockTask(id);
        requireCanManage(task, currentUserId);
        if (repository.existsByDuplicateOfId(id)) {
            throw new IllegalArgumentException("Нельзя удалить основную заявку, пока с ней связаны дубли");
        }
        performanceEvidence.onDeleted(task, LocalDateTime.now(clock));
        taskHistoryService.record(task, TaskHistoryAction.DELETED, null, actorOrNull(currentUserId));
        task.setDeleted(true);
        reminders.cancelForTask(task.getId());
    }

    private User actorOrNull(Long userId) {
        return userId == null ? null : userRepository.findById(userId).orElse(null);
    }

    /**
     * Редактировать/удалять свою заявку можно только пока её не взял оператор
     * (status == UNASSIGNED) или пока она ещё ждёт одобрения (PENDING_APPROVAL,
     * день 36 — это ведь ещё целиком её черновик, никто её не видел) — дальше
     * ей распоряжается тот, кто её ведёт. REJECTED — намеренно не сюда: это
     * терминальный статус, заявку не редактируют, создают заново (день 36).
     * Администратор может управлять любой заявкой в любом статусе.
     */
    public boolean canEditOrDelete(SupportTask task, Long userId) {
        if (task.getStatus() == TaskStatus.DUPLICATE)
            return false;
        User user = userRepository.findById(userId).orElse(null);
        if (user != null && user.getRole() == User.Role.ADMIN) {
            return true;
        }
        boolean isCreator = task.getCreatedBy() != null && task.getCreatedBy().getId().equals(userId);
        return isCreator
            && (task.getStatus() == TaskStatus.UNASSIGNED || task.getStatus() == TaskStatus.PENDING_APPROVAL
                || task.getStatus() == TaskStatus.PLACEMENT_PENDING);
    }

    private void requireCanManage(SupportTask task, Long currentUserId) {
        if (!canEditOrDelete(task, currentUserId)) {
            throw new IllegalArgumentException(
                "Редактировать или удалить можно только свою заявку, пока её не взял оператор");
        }
    }

    /** Импорт не выбирает исполнителя: после распределения работа доступна для ручного взятия. */
    @Transactional
    public void addImportedTaskToPool(SupportTask task) {
        validateTitle(task.getTitle());
        validateDuration(task.getDurationMinutes());
        validatePriority(task.getPriority());
        LocalDateTime now = LocalDateTime.now(clock);
        if (task.getStartTime() == null)
            task.setStartTime(now);
        task.setSubmittedAt(now);
        task.setApprovedAt(now);
        task.setOperator(null);
        task.setAddressedTo(null);
        task.setClaimedAt(null);
        task.setStatus(TaskStatus.UNASSIGNED);
        task.assignNumber(repository.nextPublicNumber());
        repository.save(task);
        taskHistoryService.record(
            task, TaskHistoryAction.CREATED, "Распределена из импорта в общий список", task.getCreatedBy());
    }

    private void addTaskAutoAssigned(SupportTask task) {
        validateTitle(task.getTitle());
        validateDuration(task.getDurationMinutes());
        validatePriority(task.getPriority());

        // Системный/админский путь без модерации — все три стадии (день 48)
        // наступают в один момент, разница по стадиям для таких заявок нулевая.
        LocalDateTime now = LocalDateTime.now(clock);
        task.setSubmittedAt(now);
        task.setApprovedAt(now);
        task.setClaimedAt(now);

        task.setOperator(pickLeastLoadedOperator(task.getPriority()));
        task.setStatus(TaskStatus.ASSIGNED);
        task.setStartTime(fitStart(task, task.getStartTime()));
        task.assignNumber(repository.nextPublicNumber());
        repository.save(task);
        taskHistoryService.record(
            task, TaskHistoryAction.CREATED, "Автоматическое размещение", task.getCreatedBy());
        resolveOverlaps(task.getOperator() == null ? null : task.getOperator().getId());
        performanceEvidence.onAssigned(task, now);
        if (task.getOperator() != null)
            notifyAbsenceWarning(task.getOperator(), task);
    }

    private void addTaskAddressed(
        SupportTask task, Long addressedToId, boolean addressingRequired, LocalDateTime now) {
        addTaskAddressed(task, addressedToId, addressingRequired, now, false);
    }

    private void addTaskAddressed(SupportTask task, Long addressedToId, boolean addressingRequired,
        LocalDateTime now, boolean systemInstance) {
        validateTitle(task.getTitle());
        validateDuration(task.getDurationMinutes());
        validatePriority(task.getPriority());
        validateDepartment(task.getDepartment());
        if (task.getStartTime() == null)
            task.setStartTime(now);
        if (!systemInstance)
            validateBackdating(task.getStartTime(), task.getBackdateComment(), now);
        if (!task.getStartTime().isBefore(now.truncatedTo(java.time.temporal.ChronoUnit.MINUTES))) {
            task.setBackdateComment(null);
        }

        // Создание админом напрямую — без модерации, одобрение наступает в тот
        // же момент, что и подача (день 48).
        task.setSubmittedAt(now);
        task.setApprovedAt(now);

        User operator = null;
        if (addressedToId != null) {
            operator = requireOperator(addressedToId);
            requirePriorityAccess(operator, task.getPriority());
            workPolicy.requireCanTakeWork(operator);
            task.setAddressedTo(operator);
            task.setOperator(operator);
            task.setStatus(TaskStatus.ASSIGNED);
            task.setStartTime(fitStart(task, task.getStartTime()));
            // Адресована — значит исполнитель появился в тот же момент, что и одобрение.
            task.setClaimedAt(now);
        } else if (addressingRequired) {
            throw new IllegalArgumentException("Плановую задачу нужно адресовать конкретному оператору");
        } else {
            task.setStatus(TaskStatus.UNASSIGNED);
        }

        // Сохраняем ДО уведомления — иначе у новой задачи (IDENTITY-генерация) ещё
        // нет id, а ссылка в уведомлении на него опирается (myTasksLink, день 46).
        task.assignNumber(repository.nextPublicNumber());
        repository.save(task);
        taskHistoryService.record(task, TaskHistoryAction.CREATED, null, task.getCreatedBy());

        if (operator != null) {
            notificationService.notify(operator, NotificationType.TASK_ASSIGNED,
                "Вам адресована новая задача «" + task.getTitle() + "»", myTasksLink(task));
        }

        resolveOverlaps(task.getOperator() == null ? null : task.getOperator().getId());
        performanceEvidence.onAssigned(task, now);
        if (task.getOperator() != null)
            notifyAbsenceWarning(task.getOperator(), task);
    }

    /**
     * Ссылка в уведомлении на конкретную задачу в "Моём расписании" — чтобы её можно было подсветить (день
     * 46).
     */
    private String myTasksLink(SupportTask task) {
        return "/my-tasks?highlight=" + task.getId();
    }

    private void requirePriorityAccess(User operator, int priority) {
        if (priority > operator.getMaxPriority()) {
            throw new IllegalArgumentException("Допуск оператора — до приоритета " + operator.getMaxPriority()
                + ". Приоритет заявки — " + priority);
        }
    }

    User requireOperator(Long operatorId) {
        User user = userRepository.findById(operatorId)
                        .orElseThrow(() -> new IllegalArgumentException("Оператор не найден"));
        if (user.getRole() != User.Role.OPERATOR) {
            throw new IllegalArgumentException("Адресовать заявку можно только оператору");
        }
        return user;
    }

    /**
     * Пока нет смен — операторы считаются одинаково доступными все рабочие часы.
     * Новая заявка уходит тому из пользователей с ролью OPERATOR, у кого сейчас
     * меньше всего задач в расписании (администраторы и обычные пользователи
     * заявки не ведут — см. User.Role).
     */
    private User pickLeastLoadedOperator(int priority) {
        List<User> operators = userRepository.findByRole(User.Role.OPERATOR);
        if (operators.isEmpty()) {
            throw new IllegalStateException("Нет зарегистрированных операторов — некому назначить задачу");
        }

        Map<Long, Long> loadByOperatorId =
            repository.findAllByOrderByStartTimeAsc()
                .stream()
                .filter(task -> task.getOperator() != null)
                .collect(Collectors.groupingBy(task -> task.getOperator().getId(), Collectors.counting()));

        return operators.stream()
            .filter(operator -> priority <= operator.getMaxPriority())
            .min(Comparator.comparingLong((User user) -> loadByOperatorId.getOrDefault(user.getId(), 0L))
                     .thenComparing(User::getId))
            .orElseThrow(() -> new IllegalArgumentException("Нет оператора с допуском к этому приоритету"));
    }

    void validateTitle(String title) {
        if (title == null || title.isBlank()) {
            throw new IllegalArgumentException("Название задачи не может быть пустым");
        }
    }

    void validateDepartment(String department) {
        if (department == null || department.isBlank()) {
            throw new IllegalArgumentException("Нужно указать отдел");
        }
    }

    void validatePriority(int priority) {
        if (priority < SupportTask.MIN_PRIORITY || priority > SupportTask.MAX_PRIORITY) {
            throw new IllegalArgumentException(
                "Приоритет должен быть от " + SupportTask.MIN_PRIORITY + " до " + SupportTask.MAX_PRIORITY);
        }
    }

    private void validateBackdating(LocalDateTime startTime, String backdateComment, LocalDateTime now) {
        if (startTime != null && startTime.isBefore(now.truncatedTo(java.time.temporal.ChronoUnit.MINUTES))
            && (backdateComment == null || backdateComment.isBlank())) {
            throw new IllegalArgumentException(
                "Чтобы поставить задачу задним числом, нужно указать комментарий с причиной");
        }
    }

    /**
     * Верхней границы больше нет (день 48, по просьбе Елизаветы — "убери вообще
     * ограничение в 15,20 минут"): реальные заявки живут часами и днями, а не
     * укладываются в 20-минутный норматив колл-центра, который был в исходном ТЗ.
     */
    void validateDuration(int durationMinutes) {
        if (durationMinutes <= 0) {
            throw new IllegalArgumentException("Длительность должна быть больше нуля");
        }
    }

    /**
     * Конфликты разрешаются отдельно для каждого оператора — у каждого своя
     * независимая шкала времени. Задачи разных операторов друг другу не мешают,
     * даже если по времени пересекаются: их обрабатывают разные люди параллельно.
     * Неадресованные задачи (operator == null, висят в общем списке) в разрешении
     * конфликтов не участвуют — у них ещё нет места в чьём-либо расписании.
     * Завершённые (DONE) и отменённые (CANCELLED, день 37) тоже не участвуют —
     * это уже история, их слот свободен.
     */
    private void resolveOverlaps(Long operatorId) {
        if (operatorId == null)
            return;
        Map<Long, List<SupportTask>> byOperator =
            repository.findAllByOrderByStartTimeAsc()
                .stream()
                .filter(task -> task.getOperator() != null && task.getOperator().getId().equals(operatorId))
                .filter(
                    task -> task.getStatus() != TaskStatus.DONE && task.getStatus() != TaskStatus.CANCELLED)
                .collect(Collectors.groupingBy(task -> task.getOperator().getId()));

        for (List<SupportTask> operatorTasks : byOperator.values()) {
            var modern =
                operatorTasks.stream().filter(task -> task.getEstimatedWorkMinutes() != null).toList();
            if (!modern.isEmpty()
                || operatorTasks.stream().anyMatch(
                    task -> task.getPriority() >= 6 || task.getOperator().isPartTime()))
                dailyPlanning.plan(operatorTasks, java.time.LocalDate.now(clock));
            else
                resolveOverlapsForOneOperator(operatorTasks);
        }
    }

    private void resolveOverlapsForOneOperator(List<SupportTask> tasks) {
        boolean changed = true;
        while (changed) {
            changed = false;
            tasks.sort(Comparator.comparing(SupportTask::getStartTime).thenComparing(SupportTask::getId));

            for (int i = 0; i < tasks.size() - 1; i++) {
                SupportTask current = tasks.get(i);
                SupportTask next = tasks.get(i + 1);

                if (next.getStartTime().isBefore(current.getEndTime())) {
                    if ((next.isCarriedOver() && !current.isCarriedOver())
                        || (!current.isCarriedOver() && current.getType() == TaskType.PLANNED
                            && next.getType() == TaskType.URGENT)) {
                        current.setStartTime(WorkCalendar.fitIntoWorkingWindowAnyDay(
                            next.getEndTime(), current.getDurationMinutes()));
                    } else {
                        next.setStartTime(WorkCalendar.fitIntoWorkingWindowAnyDay(
                            current.getEndTime(), next.getDurationMinutes()));
                    }
                    changed = true;
                }
            }
        }
    }
    private LocalDateTime fitStart(SupportTask task, LocalDateTime desired) {
        return task.getEstimatedWorkMinutes() != null
            ? desired
            : WorkCalendar.fitIntoWorkingWindowAnyDay(desired, task.getDurationMinutes());
    }
    private static String describeChanges(TaskContent before, TaskContent after, String comment) {
        var changes = new java.util.ArrayList<String>();
        addChange(changes, "Название", before.title(), after.title());
        addChange(changes, "Описание", before.description(), after.description());
        addChange(changes, "Отдел", before.department(), after.department());
        addChange(changes, "Приоритет", before.priority(), after.priority());
        addChange(changes, "Начало", before.start(), after.start());
        addChange(changes, "Теоретическое завершение", before.due(), after.due());
        addChange(changes, "Длительность, минут", before.durationMinutes(), after.durationMinutes());
        addChange(changes, "Длительность, месяцев", before.durationMonths(), after.durationMonths());
        addChange(
            changes, "Предполагаемая работа, минут", before.estimatedMinutes(), after.estimatedMinutes());
        if (changes.isEmpty())
            return comment == null ? null : comment.trim();
        if (comment != null && !comment.isBlank())
            changes.add("Комментарий: " + comment.trim());
        return String.join("\n", changes);
    }
    private static void addChange(java.util.List<String> changes, String label, Object before, Object after) {
        if (!java.util.Objects.equals(before, after))
            changes.add(label + ": «" + java.util.Objects.toString(before, "не указано") + "» → «"
                + java.util.Objects.toString(after, "не указано") + "»");
    }

    @Transactional(readOnly = true)
    public LocalDateTime personalDeadlineFor(Long taskId) {
        return performanceEvidence.personalDeadlineFor(taskId);
    }

    private record TaskContent(String title, int durationMinutes, Integer durationMonths, LocalDateTime start,
        String department, int priority, String description, Integer estimatedMinutes, LocalDateTime due,
        com.karyakina.domain.RecurrenceUnit unit) {
        static TaskContent of(SupportTask task) {
            return new TaskContent(task.getTitle(), task.getDurationMinutes(), task.getDurationMonths(),
                task.getStartTime(), task.getDepartment(), task.getPriority(), task.getDescription(),
                task.getEstimatedWorkMinutes(), task.getCompletionDeadline(),
                task.getRequestedDurationUnit());
        }
    }
}
