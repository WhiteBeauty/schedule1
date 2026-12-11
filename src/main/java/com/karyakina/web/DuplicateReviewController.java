package com.karyakina.web;
import com.karyakina.service.TaskDuplicateService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
@Controller
public class DuplicateReviewController {
    private final TaskDuplicateService duplicates;
    public DuplicateReviewController(TaskDuplicateService duplicates) {
        this.duplicates = duplicates;
    }
    @GetMapping("/admin/duplicates")
    public String review(Model model) {
        model.addAttribute("duplicateGroups", duplicates.groupsForReview());
        return "duplicate-review";
    }
}
