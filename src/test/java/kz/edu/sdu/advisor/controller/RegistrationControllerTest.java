package kz.edu.sdu.advisor.controller;

import kz.edu.sdu.advisor.model.Faculty;
import kz.edu.sdu.advisor.model.Major;
import kz.edu.sdu.advisor.model.Student;
import kz.edu.sdu.advisor.model.StudentAccount;
import kz.edu.sdu.advisor.repository.FacultyRepository;
import kz.edu.sdu.advisor.repository.MajorRepository;
import kz.edu.sdu.advisor.repository.StudentAccountRepository;
import kz.edu.sdu.advisor.repository.StudentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RegistrationControllerTest {

    private static final String STUDENT_ID = "240103888";
    private static final String EMAIL = "240103888@sdu.edu.kz";
    private static final String PASSWORD = "SecurePass123!";
    private static final String FACULTY_CODE = "SITAM";
    private static final String MAJOR_CODE = "IS";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private StudentRepository studentRepository;

    @Autowired
    private StudentAccountRepository studentAccountRepository;

    @Autowired
    private FacultyRepository facultyRepository;

    @Autowired
    private MajorRepository majorRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @BeforeEach
    void cleanUpTestAccount() {
        studentRepository.findByEmailIgnoreCase(EMAIL).ifPresent(studentRepository::delete);
        studentAccountRepository.findByEmailIgnoreCase(EMAIL).ifPresent(studentAccountRepository::delete);
        studentRepository.findByStudentId(STUDENT_ID).ifPresent(studentRepository::delete);
        studentAccountRepository.findByStudentId(STUDENT_ID).ifPresent(studentAccountRepository::delete);
        studentRepository.findByStudentId("240103999").ifPresent(studentRepository::delete);
        studentAccountRepository.findByStudentId("240103999").ifPresent(studentAccountRepository::delete);
    }

    @Test
    void getRegister_rendersSingleStudentIdWithAutoEmailSuffixAndNoCatalogYear() throws Exception {
        mockMvc.perform(get("/register"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("@sdu.edu.kz")))
                .andExpect(content().string(containsString("transcriptFile")))
                .andExpect(content().string(not(containsString("id=\"catalogYear\""))));
    }

    @Test
    void registerWithValid9DigitStudentId_shouldAutoGenerateEmailCatalogYearAndAutoLoginToDashboard() throws Exception {
        mockMvc.perform(post("/register")
                        .param("studentId", STUDENT_ID)
                        .param("password", PASSWORD)
                        .param("confirmPassword", PASSWORD)
                        .param("facultyCode", FACULTY_CODE)
                        .param("majorCode", MAJOR_CODE))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/dashboard"))
                .andExpect(request().sessionAttribute("authenticatedStudentId", STUDENT_ID));

        StudentAccount savedAccount = studentAccountRepository.findByStudentId(STUDENT_ID).orElseThrow();
        assertThat(savedAccount.getPasswordHash()).isNotEqualTo(PASSWORD);
        assertThat(passwordEncoder.matches(PASSWORD, savedAccount.getPasswordHash())).isTrue();
        assertThat(savedAccount.getMajor().getCode()).isEqualTo(MAJOR_CODE);
        assertThat(savedAccount.getCatalogYear()).isEqualTo(2024);
        assertThat(savedAccount.getEmail()).isEqualTo(EMAIL);

        Student savedStudent = studentRepository.findByStudentId(STUDENT_ID).orElseThrow();
        assertThat(savedStudent.getEmail()).isEqualTo(EMAIL);
        assertThat(savedStudent.getCatalogYear()).isEqualTo(2024);
        assertThat(savedStudent.getAccount().getId()).isEqualTo(savedAccount.getId());
    }

    @Test
    void registerWithOptionalTranscriptUpload_shouldAutoImportCoursesAndLoginToDashboard() throws Exception {
        String transcriptContent = """
                ACADEMIC TRANSCRIPT
                Admission Date : 23.08.2024
                2024 - 2025. 1
                1 CSS 105 Fundamentals of Programming 3 5 100 A 4.00 Excellent
                2 INF 106 Information and Communication Technologies 3 5 90 A- 3.67 Excellent
                """;
        MockMultipartFile transcriptFile = new MockMultipartFile(
                "transcriptFile", "transcript.txt", "text/plain",
                transcriptContent.getBytes(StandardCharsets.UTF_8));

        mockMvc.perform(multipart("/register")
                        .file(transcriptFile)
                        .param("fullName", "Damir Kassym")
                        .param("studentId", STUDENT_ID)
                        .param("password", PASSWORD)
                        .param("confirmPassword", PASSWORD)
                        .param("facultyCode", FACULTY_CODE)
                        .param("majorCode", MAJOR_CODE))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/dashboard"))
                .andExpect(request().sessionAttribute("authenticatedStudentId", STUDENT_ID));

        Student savedStudent = studentRepository.findByStudentId(STUDENT_ID).orElseThrow();
        assertThat(savedStudent.getGpa()).isGreaterThan(3.5);
    }

    @Test
    void registerWithValidDetails_shouldAllowSubsequentLoginByStudentIdOrGeneratedEmail() throws Exception {
        mockMvc.perform(post("/register")
                        .param("studentId", STUDENT_ID)
                        .param("password", PASSWORD)
                        .param("confirmPassword", PASSWORD)
                        .param("facultyCode", FACULTY_CODE)
                        .param("majorCode", MAJOR_CODE))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/dashboard"));

        mockMvc.perform(post("/login")
                        .param("studentId", STUDENT_ID)
                        .param("password", PASSWORD))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/dashboard"))
                .andExpect(request().sessionAttribute("authenticatedStudentId", STUDENT_ID));

        mockMvc.perform(post("/login")
                        .param("studentId", EMAIL)
                        .param("password", PASSWORD))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/dashboard"))
                .andExpect(request().sessionAttribute("authenticatedStudentId", STUDENT_ID));
    }

    @Test
    void registerWithInvalidNon9DigitStudentId_shouldShowValidationError() throws Exception {
        mockMvc.perform(post("/register")
                        .param("studentId", "240103")
                        .param("password", PASSWORD)
                        .param("confirmPassword", PASSWORD)
                        .param("facultyCode", FACULTY_CODE)
                        .param("majorCode", MAJOR_CODE))
                .andExpect(status().isOk())
                .andExpect(view().name("register"))
                .andExpect(model().attributeHasFieldErrors("registrationForm", "studentId"));

        assertThat(studentAccountRepository.findByStudentId("240103")).isEmpty();
    }

    @Test
    void registerWithMismatchedPasswords_shouldShowValidationError() throws Exception {
        mockMvc.perform(post("/register")
                        .param("studentId", STUDENT_ID)
                        .param("password", PASSWORD)
                        .param("confirmPassword", "DifferentPass123!")
                        .param("facultyCode", FACULTY_CODE)
                        .param("majorCode", MAJOR_CODE))
                .andExpect(status().isOk())
                .andExpect(view().name("register"))
                .andExpect(model().attributeHasFieldErrors("registrationForm", "confirmPassword"));
    }

    @Test
    void registerWithWeakPassword_shouldShowValidationError() throws Exception {
        mockMvc.perform(post("/register")
                        .param("studentId", STUDENT_ID)
                        .param("password", "weakpassword")
                        .param("confirmPassword", "weakpassword")
                        .param("facultyCode", FACULTY_CODE)
                        .param("majorCode", MAJOR_CODE))
                .andExpect(status().isOk())
                .andExpect(view().name("register"))
                .andExpect(model().attributeHasFieldErrors("registrationForm", "password"));
    }

    @Test
    void registerWithAlreadyRegisteredStudentId_shouldNotCreateAnotherAccount() throws Exception {
        StudentAccount existingAccount = new StudentAccount();
        existingAccount.setStudentId(STUDENT_ID);
        existingAccount.setEmail(EMAIL);
        existingAccount.setPasswordHash(passwordEncoder.encode(PASSWORD));
        studentAccountRepository.save(existingAccount);

        mockMvc.perform(post("/register")
                        .param("studentId", STUDENT_ID)
                        .param("password", PASSWORD)
                        .param("confirmPassword", PASSWORD)
                        .param("facultyCode", FACULTY_CODE)
                        .param("majorCode", MAJOR_CODE))
                .andExpect(status().isOk())
                .andExpect(view().name("register"))
                .andExpect(model().attributeHasFieldErrors("registrationForm", "studentId"));

        assertThat(studentAccountRepository.findAll().stream()
                .filter(account -> STUDENT_ID.equals(account.getStudentId())))
                .hasSize(1);
    }

    @Test
    void registerWithMajorFromAnotherFaculty_shouldShowSelectionError() throws Exception {
        Faculty otherFaculty = facultyRepository.save(new Faculty("OTHER", "Other Faculty"));
        Major otherMajor = majorRepository.save(new Major("OTHER-IS", "Other Information Systems", otherFaculty, 240));

        try {
            mockMvc.perform(post("/register")
                            .param("studentId", STUDENT_ID)
                            .param("password", PASSWORD)
                            .param("confirmPassword", PASSWORD)
                            .param("facultyCode", FACULTY_CODE)
                            .param("majorCode", "OTHER-IS"))
                    .andExpect(status().isOk())
                    .andExpect(view().name("register"))
                    .andExpect(model().attributeHasFieldErrors("registrationForm", "majorCode"));

            assertThat(studentAccountRepository.findByStudentId(STUDENT_ID)).isEmpty();
        } finally {
            majorRepository.delete(otherMajor);
            facultyRepository.delete(otherFaculty);
        }
    }

    @Test
    void registerWithExplicitEmailMismatchingStudentId_shouldShowValidationError() throws Exception {
        mockMvc.perform(post("/register")
                        .param("studentId", STUDENT_ID)
                        .param("email", "other@sdu.edu.kz")
                        .param("password", PASSWORD)
                        .param("confirmPassword", PASSWORD)
                        .param("facultyCode", FACULTY_CODE)
                        .param("majorCode", MAJOR_CODE))
                .andExpect(status().isOk())
                .andExpect(view().name("register"))
                .andExpect(model().attributeHasFieldErrors("registrationForm", "email"));

        assertThat(studentAccountRepository.findByStudentId(STUDENT_ID)).isEmpty();
    }

    @Test
    void registerWithExplicitFullNameStudentIdAndCareerGoal_shouldPersistAllFields() throws Exception {
        mockMvc.perform(post("/register")
                        .param("fullName", "Aruzhan Serikova")
                        .param("studentId", "240103999")
                        .param("password", PASSWORD)
                        .param("confirmPassword", PASSWORD)
                        .param("facultyCode", FACULTY_CODE)
                        .param("majorCode", MAJOR_CODE)
                        .param("careerGoal", "Backend Engineer"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/dashboard"));

        Student savedStudent = studentRepository.findByStudentId("240103999").orElseThrow();
        assertThat(savedStudent.getName()).isEqualTo("Aruzhan Serikova");
        assertThat(savedStudent.getEmail()).isEqualTo("240103999@sdu.edu.kz");
        assertThat(savedStudent.getMajor().getCode()).isEqualTo("IS");
        assertThat(savedStudent.getCareerGoal()).isEqualTo("Backend Engineer");
        studentRepository.delete(savedStudent);
        studentAccountRepository.findByStudentId("240103999").ifPresent(studentAccountRepository::delete);
    }
}
