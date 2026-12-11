package com.karyakina.service;

import com.karyakina.domain.TaskStatus;
import com.karyakina.domain.User;
import com.karyakina.repository.NotificationRepository;
import com.karyakina.repository.RecurringTaskDefinitionRepository;
import com.karyakina.repository.SupportTaskRepository;
import com.karyakina.repository.UserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class UserAdminService {

    private static final int MIN_PASSWORD_LENGTH = 6;

    private void requireRoleChangeAllowed(Long targetId, User.Role newRole, Long actorId) {
        User actor = repository.findById(actorId)
                .filter(user -> user.getRole() == User.Role.ADMIN)
                .orElseThrow(() -> new org.springframework.security.access.AccessDeniedException("Требуется роль администратора"));
        if (actor.getId().equals(targetId) && newRole != User.Role.ADMIN) {
            throw new IllegalArgumentException("Нельзя снять с самого себя права администратора");
        }
    }

    private final UserRepository repository;
    private final SupportTaskRepository taskRepository;
    private final RecurringTaskDefinitionRepository recurringRepository;
    private final NotificationRepository notificationRepository;
    private final PasswordEncoder passwordEncoder;
    private final SettingsService settingsService;
    private final Clock clock;
    private final com.karyakina.repository.ImportedTaskDraftRepository importedDrafts;

    public UserAdminService(UserRepository repository, SupportTaskRepository taskRepository,
                             RecurringTaskDefinitionRepository recurringRepository,
                             NotificationRepository notificationRepository, PasswordEncoder passwordEncoder,
                             SettingsService settingsService, Clock clock, com.karyakina.repository.ImportedTaskDraftRepository importedDrafts) {
        this.repository = repository;
        this.taskRepository = taskRepository;
        this.recurringRepository = recurringRepository;
        this.notificationRepository = notificationRepository;
        this.passwordEncoder = passwordEncoder;
        this.settingsService = settingsService;
        this.clock = clock;
        this.importedDrafts = importedDrafts;
    }

    @Transactional
    public void setWorkSchedule(Long id,boolean partTime,java.time.LocalTime start,java.time.LocalTime end){
        var operator=repository.findLockedById(id).filter(user->user.getRole()==User.Role.OPERATOR)
                .orElseThrow(()->new IllegalArgumentException("Оператор не найден"));
        operator.setWorkSchedule(partTime,start,end);
    }
    @Transactional
    public void setWorkWithoutConfirmedShift(Long id, boolean allowed) {
        User operator = repository.findById(id).filter(user -> user.getRole() == User.Role.OPERATOR)
                .orElseThrow(() -> new IllegalArgumentException("Оператор не найден"));
        operator.setWorkWithoutConfirmedShift(allowed);
    }

    public List<User> getAllUsers() {
        return repository.findAll().stream().sorted(java.util.Comparator.comparing(User::getUsername)
                .thenComparing(User::getId)).toList();
    }

    @Transactional
    public void setPriorityLimit(Long operatorId, int maximum) {
        User user = repository.findLockedById(operatorId)
                .filter(candidate -> candidate.getRole() == User.Role.OPERATOR)
                .orElseThrow(() -> new IllegalArgumentException("Оператор не найден"));
        user.setMaxPriority(maximum);
    }

    @Transactional
    public void changeRole(Long userId, User.Role newRole, Long actorId) {
        requireRoleChangeAllowed(userId, newRole, actorId);
        User user = repository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден"));

        requireNotDemotingLastAdmin(user, newRole);

        user.setRole(newRole);
        repository.save(user);
    }

    /**
     * Полное редактирование — логин, роль и (опционально) пароль за один раз.
     * Пустой {@code newPassword} означает "оставить как есть" — так форма не
     * заставляет админа каждый раз вводить новый пароль, если он просто чинит
     * опечатку в логине.
     */
    @Transactional
    public void updateUser(Long userId, String newUsername, String newPassword, User.Role newRole, Long actorId) {
        requireRoleChangeAllowed(userId, newRole, actorId);
        User user = repository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден"));

        if (newUsername == null || newUsername.isBlank()) {
            throw new IllegalArgumentException("Логин не может быть пустым");
        }
        if (!newUsername.equals(user.getUsername()) && repository.findByUsername(newUsername).isPresent()) {
            throw new IllegalArgumentException("Такой логин уже занят");
        }
        requireNotDemotingLastAdmin(user, newRole);

        user.setUsername(newUsername);
        user.setRole(newRole);
        if (newPassword != null && !newPassword.isBlank()) {
            if (newPassword.length() < MIN_PASSWORD_LENGTH) {
                throw new IllegalArgumentException("Пароль должен быть не короче " + MIN_PASSWORD_LENGTH + " символов");
            }
            user.setPassword(passwordEncoder.encode(newPassword));
        }
        repository.save(user);
    }

    /**
     * Удалить можно только "пустого" пользователя — без единой заявки/уведомления/цикла
     * в истории (иначе пришлось бы либо рвать внешние ключи, либо стирать историю
     * вместе с ним — оба варианта хуже явного отказа). Для "живых" аккаунтов —
     * смена роли, не удаление.
     */
    @Transactional
    public void deleteUser(Long userId, Long currentAdminId) {
        User user = repository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден"));

        if (user.getId().equals(currentAdminId)) {
            throw new IllegalArgumentException("Нельзя удалить самого себя");
        }
        if (user.getRole() == User.Role.ADMIN && repository.findByRole(User.Role.ADMIN).size() <= 1) {
            throw new IllegalArgumentException("Нельзя удалить последнего администратора");
        }
        if (importedDrafts.existsByOwnerId(userId) || taskRepository.existsByAnyUserRole(userId)
                || recurringRepository.existsByAddressedToIdOrCreatedById(userId, userId)
                || notificationRepository.existsByRecipientId(userId)) {
            throw new IllegalArgumentException(
                    "Нельзя удалить — за пользователем числятся заявки, импорт или уведомления. Смените роль вместо удаления.");
        }

        repository.deleteById(userId);
    }

    /**
     * Ручная правка индивидуального лимита (день 55, её прямая просьба —
     * "функция корректировки должна остаться у админа"). Помечает лимит как
     * выставленный вручную — следующий авторассчёт по выработке эту заявку
     * не тронет, пока админ сам не вызовет {@link #resetLimitToAutomatic}.
     */
    @Transactional
    public void setDailyTaskLimit(Long operatorId, int limit) {
        if (limit < 0) {
            throw new IllegalArgumentException("Дневной лимит не может быть отрицательным");
        }
        User operator = requireOperator(operatorId);
        operator.setDailyTaskLimit(limit);
        operator.setLimitManuallySet(true);
    }

    /** Снять ручную правку — следующий авторассчёт снова учтёт этого оператора (день 55). */
    @Transactional
    public void resetLimitToAutomatic(Long operatorId) {
        User operator = requireOperator(operatorId);
        operator.setDailyTaskLimit(null);
        operator.setLimitManuallySet(false);
    }

    /**
     * Пересчитывает индивидуальный лимит по выработке — средняя выполненная
     * нагрузка за {@code settingsService.getOperatorLimitLookbackDays()} дней,
     * округление вверх (её слова: "рассчитывается исходя из того, сколько
     * выполняет"). Операторов с ручной правкой ({@link User#isLimitManuallySet()})
     * не трогает. У кого нет завершённых заявок за это окно — остаётся на
     * общем лимите из настроек (как у нового оператора без истории).
     * Запускается по кнопке у админа, не автоматически (её выбор).
     */
    @Transactional
    public int recalculateOperatorLimits() {
        int lookbackDays = settingsService.getOperatorLimitLookbackDays();
        LocalDateTime cutoff = LocalDateTime.now(clock).minusDays(lookbackDays);

        List<User> operators = repository.findByRole(User.Role.OPERATOR);
        int updated = 0;
        for (User operator : operators) {
            if (operator.isLimitManuallySet()) {
                continue;
            }

            long completedInWindow = taskRepository.findAllByOperatorIdAndStatus(operator.getId(), TaskStatus.DONE)
                    .stream()
                    .filter(t -> t.getCompletedAt() != null && t.getCompletedAt().isAfter(cutoff))
                    .count();

            Integer newLimit = completedInWindow == 0
                    ? null
                    : (int) Math.max(1, Math.ceil((double) completedInWindow / lookbackDays));

            operator.setDailyTaskLimit(newLimit);
            updated++;
        }
        return updated;
    }

    private User requireOperator(Long operatorId) {
        User operator = repository.findById(operatorId)
                .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден"));
        if (operator.getRole() != User.Role.OPERATOR) {
            throw new IllegalArgumentException("Индивидуальный лимит есть только у операторов");
        }
        return operator;
    }

    private void requireNotDemotingLastAdmin(User user, User.Role newRole) {
        if (user.getRole() == User.Role.ADMIN && newRole != User.Role.ADMIN
                && repository.findByRole(User.Role.ADMIN).size() <= 1) {
            throw new IllegalArgumentException("Нельзя снять роль администратора с последнего администратора");
        }
    }
}
