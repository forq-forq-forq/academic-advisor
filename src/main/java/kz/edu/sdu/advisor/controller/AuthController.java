package kz.edu.sdu.advisor.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import kz.edu.sdu.advisor.model.CurriculumCourse;
import kz.edu.sdu.advisor.model.Faculty;
import kz.edu.sdu.advisor.model.Major;
import kz.edu.sdu.advisor.model.Student;
import kz.edu.sdu.advisor.model.StudentAccount;
import kz.edu.sdu.advisor.model.dto.RegistrationForm;
import kz.edu.sdu.advisor.repository.CurriculumCourseRepository;
import kz.edu.sdu.advisor.repository.FacultyRepository;
import kz.edu.sdu.advisor.repository.MajorRepository;
import kz.edu.sdu.advisor.repository.StudentAccountRepository;
import kz.edu.sdu.advisor.repository.StudentRepository;
import kz.edu.sdu.advisor.service.AuthSessionHelper;
import kz.edu.sdu.advisor.service.DocumentIntelligenceService;
import kz.edu.sdu.advisor.service.StudentRegistrationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Controller;
import org.springframework.util.StringUtils;
import org.springframework.validation.BindingResult;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;

import java.util.Optional;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Handles student authentication via Student ID and password.
 * On success, stores the authenticated student and student ID in the HTTP session.
 */
@Slf4j
@Controller
@RequiredArgsConstructor
public class AuthController {

    private final StudentRepository studentRepository;
    private final StudentAccountRepository studentAccountRepository;
    private final FacultyRepository facultyRepository;
    private final MajorRepository majorRepository;
    private final CurriculumCourseRepository curriculumCourseRepository;
    private final StudentRegistrationService studentRegistrationService;
    private final DocumentIntelligenceService documentIntelligenceService;
    private final AuthSessionHelper authSessionHelper;
    private final PasswordEncoder passwordEncoder;

    @GetMapping("/")
    public String rootRedirect(HttpSession session) {
        if (authSessionHelper.isAuthenticated(session)) {
            return "redirect:/dashboard";
        }
        return "redirect:/login";
    }

    @GetMapping("/login")
    public String showLoginPage(HttpSession session) {
        if (authSessionHelper.isAuthenticated(session)) {
            return "redirect:/dashboard";
        }
        return "login";
    }

    @PostMapping("/login")
    public String processLogin(@RequestParam(value = "studentId", required = false) String studentId,
                               @RequestParam(value = "password", required = false) String password,
                               HttpSession session,
                               Model model) {
        String trimmedStudentId = studentId != null ? studentId.trim() : "";
        model.addAttribute("studentId", trimmedStudentId);

        if (trimmedStudentId.isEmpty() || password == null || password.isEmpty()) {
            model.addAttribute("error", "Invalid Student ID or password");
            return "login";
        }

        Optional<Student> studentOpt = studentRepository.findByStudentId(trimmedStudentId)
                .or(() -> studentRepository.findByEmailIgnoreCase(trimmedStudentId));
        if (studentOpt.isEmpty()) {
            model.addAttribute("error", "Invalid Student ID or password");
            return "login";
        }

        Student student = studentOpt.get();
        String storedHash = student.getEffectivePasswordHash();
        if (storedHash == null || storedHash.isBlank()) {
            Optional<StudentAccount> accountOpt = studentAccountRepository.findByStudentId(trimmedStudentId);
            if (accountOpt.isEmpty() && student.getEmail() != null) {
                accountOpt = studentAccountRepository.findByEmailIgnoreCase(student.getEmail());
            }
            if (accountOpt.isPresent()) {
                storedHash = accountOpt.get().getPasswordHash();
            }
        }

        if (storedHash == null || !passwordEncoder.matches(password, storedHash)) {
            model.addAttribute("error", "Invalid Student ID or password");
            return "login";
        }

        authSessionHelper.establishSession(session, student);
        return "redirect:/dashboard";
    }

    @GetMapping("/register")
    public String showRegistrationPage(HttpSession session, Model model) {
        if (authSessionHelper.isAuthenticated(session)) {
            return "redirect:/dashboard";
        }
        model.addAttribute("registrationForm", new RegistrationForm());
        populateRegistrationOptions(model);
        return "register";
    }

    @PostMapping("/register")
    public String processRegistration(@Valid @ModelAttribute("registrationForm") RegistrationForm form,
                                      BindingResult result,
                                      @RequestParam(value = "transcriptFile", required = false) MultipartFile transcriptFile,
                                      HttpSession session,
                                      Model model) {
        if (authSessionHelper.isAuthenticated(session)) {
            return "redirect:/dashboard";
        }

        if (form.getPassword() != null && !form.getPassword().equals(form.getConfirmPassword())) {
            result.rejectValue("confirmPassword", "password.mismatch", "Passwords do not match.");
        }

        String studentId = form.getStudentId() != null ? form.getStudentId().trim() : "";
        String generatedEmail = studentId.isEmpty() ? "" : (studentId + "@sdu.edu.kz").toLowerCase();

        if (!result.hasFieldErrors("studentId")) {
            if (StringUtils.hasText(form.getEmail()) && !form.getEmail().trim().equalsIgnoreCase(generatedEmail)) {
                result.rejectValue("email", "email.mismatch",
                        "Email must match " + generatedEmail + ".");
            }
            if (studentRepository.existsByEmailIgnoreCase(generatedEmail)
                    || studentAccountRepository.existsByEmailIgnoreCase(generatedEmail)
                    || studentRepository.findByStudentId(studentId).isPresent()
                    || studentAccountRepository.existsByStudentId(studentId)) {
                result.rejectValue("studentId", "studentId.duplicate",
                        "This Student ID is already registered.");
            }
        }

        Faculty faculty = null;
        Major major = null;
        if (!result.hasFieldErrors("facultyCode")) {
            faculty = facultyRepository.findByCode(form.getFacultyCode()).orElse(null);
            if (faculty == null) {
                result.rejectValue("facultyCode", "faculty.invalid", "Select a valid faculty.");
            }
        }
        if (!result.hasFieldErrors("majorCode")) {
            major = majorRepository.findByCode(form.getMajorCode()).orElse(null);
            if (major == null) {
                result.rejectValue("majorCode", "major.invalid", "Select a valid major.");
            } else if (faculty != null && !major.getFaculty().getId().equals(faculty.getId())) {
                result.rejectValue("majorCode", "major.faculty.mismatch", "The selected major does not belong to this faculty.");
            }
        }
        if (form.getCatalogYear() == null && !result.hasFieldErrors("studentId")) {
            form.setCatalogYear(StudentRegistrationService.resolveCatalogYear(
                    studentId, curriculumCourseRepository.findDistinctCatalogYears()));
        }
        if (major != null && form.getCatalogYear() != null && !result.hasFieldErrors("catalogYear")) {
            List<CurriculumCourse> curriculum = curriculumCourseRepository
                    .findByMajor_CodeAndCatalogYearOrderBySemesterAsc(major.getCode(), form.getCatalogYear());
            Set<Integer> availableSemesters = curriculum.stream()
                    .map(CurriculumCourse::getSemester)
                    .collect(Collectors.toSet());
            Set<Integer> requiredSemesters = IntStream.rangeClosed(1, 8).boxed().collect(Collectors.toSet());
            if (curriculum.isEmpty()) {
                result.rejectValue("catalogYear", "curriculum.missing", "No curriculum is available for this major and catalog year.");
            } else if (!availableSemesters.containsAll(requiredSemesters)) {
                result.rejectValue("catalogYear", "curriculum.incomplete", "The curriculum for this selection is incomplete.");
            }
        }
        if (result.hasErrors()) {
            populateRegistrationOptions(model);
            return "register";
        }

        StudentAccount account = studentRegistrationService.register(form, major);
        if (transcriptFile != null && !transcriptFile.isEmpty()) {
            try {
                documentIntelligenceService.importTranscriptPdf(account.getStudentId(), transcriptFile, true);
            } catch (Exception ex) {
                log.warn("Optional transcript import skipped during registration for {}: {}",
                        account.getStudentId(), ex.getMessage());
            }
        }

        Student loggedInStudent = studentRepository.findByStudentId(account.getStudentId())
                .orElse(account.getStudent());
        authSessionHelper.establishSession(session, loggedInStudent);
        return "redirect:/dashboard";
    }

    @GetMapping("/register/success")
    public String showRegistrationSuccess(HttpSession session, Model model) {
        Object accountId = session.getAttribute("registeredAccountId");
        if (!(accountId instanceof Long id)) {
            return "redirect:/login";
        }
        session.removeAttribute("registeredAccountId");

        StudentAccount account = studentAccountRepository.findById(id).orElse(null);
        if (account == null || account.getMajor() == null || account.getCatalogYear() == null) {
            return "redirect:/login";
        }
        List<CurriculumCourse> curriculum = curriculumCourseRepository
                .findByMajor_CodeAndCatalogYearOrderBySemesterAsc(account.getMajor().getCode(), account.getCatalogYear());
        model.addAttribute("account", account);
        model.addAttribute("curriculum", curriculum);
        return "registration-success";
    }

    private void populateRegistrationOptions(Model model) {
        model.addAttribute("faculties", facultyRepository.findAll(Sort.by("name")));
        model.addAttribute("majors", majorRepository.findAll(Sort.by("name")));
        model.addAttribute("catalogYears", curriculumCourseRepository.findDistinctCatalogYears());
    }

    @RequestMapping(value = "/logout", method = {RequestMethod.POST, RequestMethod.GET})
    public String logout(HttpServletRequest request) {
        authSessionHelper.clearSession(request.getSession(false));
        return "redirect:/login";
    }
}
