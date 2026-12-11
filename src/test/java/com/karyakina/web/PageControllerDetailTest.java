package com.karyakina.web;

import com.karyakina.domain.*;
import com.karyakina.repository.UserRepository;
import com.karyakina.service.ScheduleExportService;
import com.karyakina.service.ScheduleService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Проверки карточки без запуска Spring и без подключения к dev-базе. */
class PageControllerDetailTest {
    private final ScheduleService schedules = mock(ScheduleService.class);
    private final UserRepository users = mock(UserRepository.class);
    private final PageController controller = new PageController(schedules, mock(ScheduleExportService.class), users, mock(com.karyakina.service.TaskReminderService.class), mock(com.karyakina.service.TaskDuplicateService.class), mock(com.karyakina.service.TaskAttachmentService.class), new com.karyakina.service.TaskAccessService(), mock(com.karyakina.service.DailyPlanningService.class));
    private final User viewer = mock(User.class);
    private final ExtendedModelMap model = new ExtendedModelMap();
    private final SupportTask task = new SupportTask("Проверка", TaskType.PLANNED,
            LocalDateTime.of(2026, 11, 10, 9, 0), 90);

    @BeforeEach
    void setUp() {
        when(viewer.getId()).thenReturn(10L);
        when(viewer.getRole()).thenReturn(User.Role.USER);
        when(users.findByUsername("viewer")).thenReturn(Optional.of(viewer));
        when(schedules.getTask(1L)).thenReturn(task);
        task.setStatus(TaskStatus.ASSIGNED);
        when(schedules.claimAvailability(task, viewer)).thenReturn(new ScheduleService.ClaimAvailability(false, null));
    }

    private String open() {
        return controller.editTaskForm(1L, "mytasks", null, model,
                new UsernamePasswordAuthenticationToken("viewer", "unused"), new RedirectAttributesModelMap());
    }

    @Test
    void creatorSeesTaskAndItsHistory() {
        task.setCreatedBy(viewer);
        var history = List.of(new TaskHistory(1L, "Проверка", TaskHistoryAction.CREATED,
                "Причина", "viewer", task.getStartTime()));
        when(schedules.getHistory(1L)).thenReturn(history);
        assertEquals("edit-task", open());
        assertSame(task, model.get("task"));
        assertSame(history, model.get("history"));
        assertEquals("/my-tasks", model.get("returnUrl"));
        assertEquals(task.getStartTime().plusMinutes(90), task.getEndTime());
    }

    @Test
    void unrelatedUserCannotReadAssignedTaskOrHistory() {
        assertThrows(AccessDeniedException.class, this::open);
        verify(schedules, never()).getHistory(anyLong());
    }

    @Test
    void adminCanReadTaskWithoutBeingParticipant() {
        when(viewer.getRole()).thenReturn(User.Role.ADMIN);
        assertEquals("edit-task", open());
    }

    @Test
    void assignedOperatorAndAddresseeCanReadTask() {
        when(viewer.getRole()).thenReturn(User.Role.OPERATOR);
        task.setOperator(viewer);
        assertEquals("edit-task", open());
        assertEquals(true, model.get("canDecline"));
        assertEquals(true, model.get("canSetComplexity"));
        task.setOperator(null);
        task.setAddressedTo(viewer);
        assertEquals("edit-task", open());
        assertEquals(false, model.get("canDecline"));
        assertEquals(false, model.get("canSetComplexity"));
    }

    @Test
    void publicQueueTaskRemainsReadable() {
        task.setStatus(TaskStatus.UNASSIGNED);
        when(viewer.getRole()).thenReturn(User.Role.OPERATOR);
        when(schedules.claimAvailability(task, viewer)).thenReturn(new ScheduleService.ClaimAvailability(true, null));
        assertEquals("edit-task", open());
        assertEquals(true, model.get("canClaim"));
        assertEquals(false, model.get("canCancel"));
    }

    @Test
    void completedTabAndApprovalReturnPathsStayInTheirSections() {
        assertEquals("/my-tasks?tab=completed", PageController.returnUrl("mytasks-completed", null));
        assertEquals("/admin/approvals", PageController.returnUrl("approvals", null));
    }

    @Test
    void missingStartDoesNotInventTheoreticalEndOrDeviation() {
        task.setStartTime(null);
        task.setCompletedAt(LocalDateTime.of(2026, 11, 10, 11, 0));
        assertNull(task.getEndTime());
        assertNull(task.getCompletionDeltaMinutes());
    }
}
