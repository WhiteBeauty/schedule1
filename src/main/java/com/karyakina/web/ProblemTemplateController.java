package com.karyakina.web;
import com.karyakina.domain.ProblemTemplate;
import com.karyakina.repository.ProblemTemplateRepository;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
@Controller
@RequestMapping("/admin/problem-templates")
public class ProblemTemplateController {
    private final ProblemTemplateRepository templates;
    public ProblemTemplateController(ProblemTemplateRepository templates) {
        this.templates = templates;
    }
    @GetMapping
    public String page(Model model) {
        model.addAttribute("templates", templates.findAll());
        return "problem-templates";
    }
    @PostMapping
    @Transactional
    public String save(@RequestParam(required = false) Long id, @RequestParam String title,
        @RequestParam String description, @RequestParam(defaultValue = "false") boolean active,
        RedirectAttributes flash) {
        try {
            if (id == null) {
                var row = new ProblemTemplate(title, description);
                row.update(title, description, active);
                templates.save(row);
            } else {
                var row = templates.findById(id).orElseThrow(
                    () -> new IllegalArgumentException("Шаблон не найден"));
                row.update(title, description, active);
            }
            flash.addFlashAttribute("importMessage", "Шаблон сохранён");
        } catch (IllegalArgumentException ex) {
            flash.addFlashAttribute("importError", ex.getMessage());
        }
        return "redirect:/admin/problem-templates";
    }
}
