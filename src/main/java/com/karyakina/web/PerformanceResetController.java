package com.karyakina.web;
import com.karyakina.repository.UserRepository;
import com.karyakina.service.PerformanceResetService;
import org.springframework.stereotype.Controller;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
@Controller
public class PerformanceResetController {
    private final PerformanceResetService resets;private final UserRepository users;
    public PerformanceResetController(PerformanceResetService resets,UserRepository users){this.resets=resets;this.users=users;}
    @PostMapping("/admin/performance/{id}/reset")
    public String reset(@PathVariable Long id,Authentication auth,RedirectAttributes flash){
        try{resets.reset(id,users.findByUsername(auth.getName()).orElseThrow());flash.addFlashAttribute("importMessage","Статистика сброшена к 4,00. Новый расчёт — по заявкам, взятым после сброса. История сохранена");}
        catch(IllegalArgumentException ex){flash.addFlashAttribute("importError",ex.getMessage());}
        return "redirect:/performance/"+id;
    }
}
