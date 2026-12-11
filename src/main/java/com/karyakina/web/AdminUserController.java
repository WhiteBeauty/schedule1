package com.karyakina.web;

import com.karyakina.domain.User;
import com.karyakina.repository.UserRepository;
import com.karyakina.service.NotificationService;
import com.karyakina.service.UserAdminService;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/admin/users")
public class AdminUserController {
    private final UserAdminService userAdminService;
    private final NotificationService notificationService;
    private final UserRepository userRepository;
    private final com.karyakina.service.PriorityPromotionService promotions;

    public AdminUserController(UserAdminService userAdminService, NotificationService notificationService,
        UserRepository userRepository, com.karyakina.service.PriorityPromotionService promotions) {
        this.userAdminService = userAdminService;
        this.notificationService = notificationService;
        this.userRepository = userRepository;
        this.promotions = promotions;
    }

    @PostMapping("/{id}/promotion-policy")
    public String promotionPolicy(@PathVariable Long id,
        @RequestParam(defaultValue = "false") boolean disabled, Authentication auth,
        RedirectAttributes flash) {
        try {
            promotions.setDisabled(id, disabled, currentUser(auth).getId());
            flash.addFlashAttribute("settingsMessage", "Настройка предложений сохранена");
        } catch (IllegalArgumentException exception) {
            flash.addFlashAttribute("settingsError", exception.getMessage());
        }
        return "redirect:/admin/users";
    }
    @PostMapping("/{id}/promote-priority")
    public String approvePromotion(@PathVariable Long id, @RequestParam int expectedPriority,
        Authentication auth, RedirectAttributes flash) {
        try {
            promotions.approve(id, expectedPriority, currentUser(auth).getId());
            flash.addFlashAttribute("settingsMessage", "Допуск повышен на один уровень");
        } catch (IllegalArgumentException ex) {
            flash.addFlashAttribute("settingsError", ex.getMessage());
        }
        return "redirect:/admin/users";
    }

    @PostMapping("/{id}/work-schedule")
    public String workSchedule(@PathVariable Long id,@RequestParam(defaultValue="false") boolean partTime,
            @RequestParam java.time.LocalTime start,@RequestParam java.time.LocalTime end,RedirectAttributes flash){
        try{userAdminService.setWorkSchedule(id,partTime,start,end);flash.addFlashAttribute("settingsMessage","Рабочее время сохранено");}
        catch(IllegalArgumentException ex){flash.addFlashAttribute("settingsError",ex.getMessage());}
        return "redirect:/admin/users";
    }
    @GetMapping
    public String usersPage(Model model, Authentication authentication) {
        model.addAttribute("promotionOffers", promotions.offers());
        model.addAttribute("users", userAdminService.getAllUsers());
        model.addAttribute("roles", User.Role.values());
        model.addAttribute("currentAdminId", currentUser(authentication).getId());
        return "admin-users";
    }

    @PostMapping("/{id}/edit")
    public String editUser(@PathVariable Long id, @RequestParam String username,
        @RequestParam(required = false) String password, @RequestParam User.Role role,
        Authentication authentication, RedirectAttributes redirectAttributes) {
        try {
            userAdminService.updateUser(id, username, password, role, currentUser(authentication).getId());
            redirectAttributes.addFlashAttribute("settingsMessage", "Пользователь обновлён");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("settingsError", e.getMessage());
        }
        return "redirect:/admin/users";
    }

    @PostMapping("/{id}/delete")
    public String deleteUser(
        @PathVariable Long id, Authentication authentication, RedirectAttributes redirectAttributes) {
        try {
            userAdminService.deleteUser(id, currentUser(authentication).getId());
            redirectAttributes.addFlashAttribute("settingsMessage", "Пользователь удалён");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("settingsError", e.getMessage());
        }
        return "redirect:/admin/users";
    }

    @PostMapping("/{id}/message")
    public String sendMessage(@PathVariable Long id, @RequestParam String text, Authentication authentication,
                               RedirectAttributes redirectAttributes) {
        try {
            User recipient = userRepository.findById(id)
                    .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден"));
            boolean delivered = notificationService.sendAdminMessage(recipient, text, currentUser(authentication));
            redirectAttributes.addFlashAttribute(delivered ? "settingsMessage" : "settingsError",
                    delivered ? "Сообщение отправлено" : "Сообщение не доставлено: получатель отключил сообщения администратора");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("settingsError", e.getMessage());
        }
        return "redirect:/admin/users";
    }

    /** Ручная правка индивидуального лимита оператора (день 55) — держится, пока админ сам не поменяет. */
    @PostMapping("/{id}/priority-limit")
    public String setPriorityLimit(@PathVariable Long id, @RequestParam int maxPriority, RedirectAttributes flash) {
        try {
            userAdminService.setPriorityLimit(id, maxPriority);
            flash.addFlashAttribute("settingsMessage", "Допуск по приоритету сохранён");
        } catch (IllegalArgumentException exception) {
            flash.addFlashAttribute("settingsError", exception.getMessage());
        }
        return "redirect:/admin/users";
    }

    @PostMapping("/{id}/work-policy")
    public String setWorkPolicy(@PathVariable Long id,
                                @RequestParam(defaultValue = "false") boolean allowed,
                                RedirectAttributes flash) {
        try {
            userAdminService.setWorkWithoutConfirmedShift(id, allowed);
            flash.addFlashAttribute("settingsMessage", "Правило подтверждения смены сохранено");
        } catch (IllegalArgumentException exception) {
            flash.addFlashAttribute("settingsError", exception.getMessage());
        }
        return "redirect:/admin/users";
    }

    @PostMapping("/{id}/limit")
    public String setLimit(@PathVariable Long id, @RequestParam int dailyTaskLimit, RedirectAttributes redirectAttributes) {
        try {
            userAdminService.setDailyTaskLimit(id, dailyTaskLimit);
            redirectAttributes.addFlashAttribute("settingsMessage", "Лимит обновлён");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("settingsError", e.getMessage());
        }
        return "redirect:/admin/users";
    }

    /** Снять ручную правку — лимит снова будет пересчитываться по выработке (день 55). */
    @PostMapping("/{id}/limit/reset")
    public String resetLimit(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        try {
            userAdminService.resetLimitToAutomatic(id);
            redirectAttributes.addFlashAttribute("settingsMessage", "Лимит снова авторасчётный");
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("settingsError", e.getMessage());
        }
        return "redirect:/admin/users";
    }

    /** Пересчитать лимиты всех операторов без ручной правки по их выработке (день 55). */
    @PostMapping("/recalculate-limits")
    public String recalculateLimits(RedirectAttributes redirectAttributes) {
        int updated = userAdminService.recalculateOperatorLimits();
        redirectAttributes.addFlashAttribute("settingsMessage", "Пересчитано лимитов: " + updated);
        return "redirect:/admin/users";
    }

    private User currentUser(Authentication authentication) {
        return userRepository.findByUsername(authentication.getName())
                .orElseThrow(() -> new IllegalStateException("Текущий пользователь не найден: " + authentication.getName()));
    }
}
