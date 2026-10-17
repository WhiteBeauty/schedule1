package com.karyakina.web;

import com.karyakina.dto.RegisterRequest;
import com.karyakina.service.RegistrationService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class AuthController {

    private final RegistrationService registrationService;

    public AuthController(RegistrationService registrationService) {
        this.registrationService = registrationService;
    }

    @GetMapping("/login")
    public String loginPage() {
        return "login";
    }

    @GetMapping("/register")
    public String registerForm(Model model) {
        model.addAttribute("registerRequest", new RegisterRequest());
        return "register";
    }

    @PostMapping("/register")
    public String register(@ModelAttribute RegisterRequest registerRequest, Model model,
                            RedirectAttributes redirectAttributes) {
        try {
            registrationService.register(registerRequest.getUsername(), registerRequest.getPassword(),
                    registerRequest.getConfirmPassword(), registerRequest.getRole());
            redirectAttributes.addFlashAttribute("registered", true);
            return "redirect:/login";
        } catch (IllegalArgumentException e) {
            model.addAttribute("registerRequest", registerRequest);
            model.addAttribute("registerError", e.getMessage());
            return "register";
        }
    }
}
