package com.karyakina.web;

import com.karyakina.domain.User;
import com.karyakina.repository.UserRepository;
import com.karyakina.service.ScheduleService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

import java.util.Optional;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TaskFieldControllerTest {
    private final ScheduleService schedules = mock(ScheduleService.class);
    private final UserRepository users = mock(UserRepository.class);
    private final User actor = mock(User.class);
    private final TaskFieldController controller = new TaskFieldController(schedules, users);
    private final UsernamePasswordAuthenticationToken authentication =
            new UsernamePasswordAuthenticationToken("operator", "unused");

    @BeforeEach
    void setUp() {
        when(users.findByUsername("operator")).thenReturn(Optional.of(actor));
        when(actor.getId()).thenReturn(2L);
        when(actor.getRole()).thenReturn(User.Role.OPERATOR);
    }

    @Test
    void savesForAuthenticatedOperatorAndReturnsConfirmedValue() {
        var result = controller.saveComplexity(1L, 5, authentication);
        assertEquals(200, result.getStatusCode().value());
        assertEquals(5, ((Map<?, ?>) result.getBody()).get("value"));
        verify(schedules).setComplexity(1L, 2L, 5);
    }

    @Test
    void adminCannotUseOperatorFieldEndpoint() {
        when(actor.getRole()).thenReturn(User.Role.ADMIN);
        assertEquals(403, controller.saveComplexity(1L, 5, authentication).getStatusCode().value());
        verifyNoInteractions(schedules);
    }

    @Test
    void missingValueIsNotSaved() {
        assertEquals(400, controller.saveComplexity(1L, null, authentication).getStatusCode().value());
        verifyNoInteractions(schedules);
    }

    @Test
    void serviceRejectionIsReturnedAsErrorInsteadOfSuccess() {
        doThrow(new IllegalArgumentException("Заявка больше недоступна"))
                .when(schedules).setComplexity(1L, 2L, 5);
        var result = controller.saveComplexity(1L, 5, authentication);
        assertEquals(400, result.getStatusCode().value());
        assertEquals("Заявка больше недоступна", ((Map<?, ?>) result.getBody()).get("message"));
    }
}
