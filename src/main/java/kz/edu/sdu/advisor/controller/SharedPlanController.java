package kz.edu.sdu.advisor.controller;

import kz.edu.sdu.advisor.model.dto.SharedPlanViewDto;
import kz.edu.sdu.advisor.service.PlanDraftService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/**
 * Public read-only shared plan endpoint (US-24).
 */
@Controller
@RequiredArgsConstructor
public class SharedPlanController {

    private final PlanDraftService planDraftService;

    @GetMapping("/shared/plans/{token}")
    public String viewSharedPlan(@PathVariable("token") String token, Model model) {
        try {
            SharedPlanViewDto plan = planDraftService.getSharedPlan(token);
            model.addAttribute("plan", plan);
            model.addAttribute("notFound", false);
        } catch (IllegalArgumentException ex) {
            model.addAttribute("notFound", true);
            model.addAttribute("errorMessage", ex.getMessage());
        }
        return "shared-plan";
    }
}
