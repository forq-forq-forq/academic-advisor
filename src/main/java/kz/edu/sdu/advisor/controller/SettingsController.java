package kz.edu.sdu.advisor.controller;

import jakarta.servlet.http.HttpSession;
import kz.edu.sdu.advisor.model.Student;
import kz.edu.sdu.advisor.model.dto.AcademicStandingDto;
import kz.edu.sdu.advisor.model.dto.CompletedCourseDto;
import kz.edu.sdu.advisor.service.AuthSessionHelper;
import kz.edu.sdu.advisor.service.CumulativeGpaService;
import kz.edu.sdu.advisor.service.TranscriptService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;

/**
 * Serves the Personalization & Preferences page (/settings) (US-37, US-38).
 */
@Controller
@RequiredArgsConstructor
public class SettingsController {

    public static final List<String> CAREER_PRESETS = List.of(
            "AI / Machine Learning Engineer",
            "Backend Software Engineer",
            "Data Scientist & Analytics",
            "Cloud & DevOps Engineer",
            "Cybersecurity Specialist",
            "Product & Systems Analyst"
    );

    private final AuthSessionHelper authSessionHelper;
    private final TranscriptService transcriptService;
    private final CumulativeGpaService cumulativeGpaService;

    @GetMapping("/settings")
    public String showSettings(HttpSession session, Model model) {
        Student student = authSessionHelper.resolveAuthenticatedStudent(session).orElse(null);
        if (student == null) {
            return "redirect:/login";
        }

        List<CompletedCourseDto> completed = transcriptService.getCompletedCourses(student.getId());
        AcademicStandingDto standing = AcademicStandingDto.of(student, cumulativeGpaService.calculate(completed));

        model.addAttribute("student", student);
        model.addAttribute("standing", standing);
        model.addAttribute("careerPresets", CAREER_PRESETS);
        model.addAttribute("activePage", "settings");
        return "settings";
    }

    @PostMapping("/settings/preferences")
    public String savePreferences(
            @RequestParam(value = "currentSemester", required = false) Integer currentSemester,
            @RequestParam(value = "careerGoal", required = false) String careerGoal,
            @RequestParam(value = "pacingStrategy", required = false) String pacingStrategy,
            @RequestParam(value = "telegramHandle", required = false) String telegramHandle,
            @RequestParam(value = "telegramNotificationsEnabled", defaultValue = "false") boolean telegramNotificationsEnabled,
            HttpSession session,
            RedirectAttributes redirectAttributes) {

        String studentId = authSessionHelper.resolveStudentId(session);
        if (studentId == null) {
            return "redirect:/login";
        }

        try {
            transcriptService.updateAcademicProfile(studentId, currentSemester, careerGoal, pacingStrategy);
            transcriptService.updateTelegramPreferences(studentId, telegramHandle, telegramNotificationsEnabled);
            redirectAttributes.addFlashAttribute("settingsSuccess", "Settings saved successfully.");
        } catch (IllegalArgumentException ex) {
            redirectAttributes.addFlashAttribute("settingsError", ex.getMessage());
        }
        return "redirect:/settings";
    }
}
