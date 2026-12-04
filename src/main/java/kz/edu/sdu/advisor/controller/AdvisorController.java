package kz.edu.sdu.advisor.controller;

import jakarta.servlet.http.HttpSession;
import kz.edu.sdu.advisor.repository.StudentRepository;
import kz.edu.sdu.advisor.service.AuthSessionHelper;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * Role-protected advisor workspace endpoint (T-06 RBAC verification).
 */
@Controller
@RequestMapping("/advisor")
@PreAuthorize("hasAnyRole('ADVISOR', 'ADMIN')")
@RequiredArgsConstructor
public class AdvisorController {

    private final StudentRepository studentRepository;
    private final AuthSessionHelper authSessionHelper;

    @GetMapping
    public String showAdvisorPortal(HttpSession session, Model model) {
        var students = studentRepository.findAll();
        authSessionHelper.resolveAuthenticatedStudent(session)
                .ifPresent(s -> model.addAttribute("student", s));
        model.addAttribute("studentCount", students.size());
        model.addAttribute("students", students);
        model.addAttribute("activePage", "advisor");
        return "advisor";
    }
}
