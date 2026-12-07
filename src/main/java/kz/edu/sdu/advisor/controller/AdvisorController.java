package kz.edu.sdu.advisor.controller;

import kz.edu.sdu.advisor.model.dto.AdvisorSubmissionDto;
import kz.edu.sdu.advisor.repository.StudentRepository;
import kz.edu.sdu.advisor.service.AuthSessionHelper;
import kz.edu.sdu.advisor.service.PlanDraftService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import jakarta.servlet.http.HttpSession;
import java.util.List;

/**
 * Role-protected advisor workspace endpoint with plan review queue & approval workflow (US-47, US-48).
 */
@Controller
@RequestMapping("/advisor")
@PreAuthorize("hasAnyRole('ADVISOR', 'ADMIN')")
@RequiredArgsConstructor
public class AdvisorController {

    private final StudentRepository studentRepository;
    private final AuthSessionHelper authSessionHelper;
    private final PlanDraftService planDraftService;

    @GetMapping
    public String showAdvisorPortal(HttpSession session, Model model) {
        var students = studentRepository.findAll();
        List<AdvisorSubmissionDto> submissions = planDraftService.getAdvisorSubmissions();
        long pendingCount = submissions.stream().filter(s -> "SUBMITTED".equals(s.approvalStatus())).count();
        long approvedCount = submissions.stream().filter(s -> "APPROVED".equals(s.approvalStatus())).count();
        long rejectedCount = submissions.stream().filter(s -> "REJECTED".equals(s.approvalStatus())).count();

        authSessionHelper.resolveAuthenticatedStudent(session)
                .ifPresent(s -> model.addAttribute("student", s));
        model.addAttribute("studentCount", students.size());
        model.addAttribute("students", students);
        model.addAttribute("submissions", submissions);
        model.addAttribute("pendingCount", pendingCount);
        model.addAttribute("approvedCount", approvedCount);
        model.addAttribute("rejectedCount", rejectedCount);
        model.addAttribute("activePage", "advisor");
        return "advisor";
    }

    @PostMapping("/drafts/{draftId}/review")
    public String reviewStudentDraft(
            @PathVariable("draftId") Long draftId,
            @RequestParam("decision") String decision,
            @RequestParam(value = "comment", required = false) String comment,
            HttpSession session,
            Authentication authentication,
            RedirectAttributes redirectAttributes) {
        String reviewerName = authSessionHelper.resolveAuthenticatedStudent(session)
                .map(s -> s.getName())
                .orElse(authentication != null ? authentication.getName() : "Faculty Advisor");

        try {
            AdvisorSubmissionDto updated = planDraftService.reviewDraft(draftId, reviewerName, decision, comment);
            redirectAttributes.addFlashAttribute("advisorSuccess",
                    "Marked \"" + updated.draftName() + "\" (" + updated.studentName() + ") as " + updated.approvalStatus() + ".");
        } catch (IllegalArgumentException ex) {
            redirectAttributes.addFlashAttribute("advisorError", ex.getMessage());
        }
        return "redirect:/advisor";
    }
}
