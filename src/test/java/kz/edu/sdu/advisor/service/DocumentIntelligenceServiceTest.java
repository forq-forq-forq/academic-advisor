package kz.edu.sdu.advisor.service;

import kz.edu.sdu.advisor.exception.GeminiAuthenticationException;
import kz.edu.sdu.advisor.model.Student;
import kz.edu.sdu.advisor.model.dto.JobMatchResultDto;
import kz.edu.sdu.advisor.model.dto.LanguageExemptionResultDto;
import kz.edu.sdu.advisor.model.dto.SyllabusAnalysisDto;
import kz.edu.sdu.advisor.model.dto.TranscriptImportResultDto;
import kz.edu.sdu.advisor.repository.CourseRepository;
import kz.edu.sdu.advisor.repository.StudentRepository;
import kz.edu.sdu.advisor.repository.StudentSyllabusInsightRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class DocumentIntelligenceServiceTest {

    @Autowired
    private DocumentIntelligenceService documentIntelligenceService;

    @Autowired
    private StudentRepository studentRepository;

    @Autowired
    private CourseRepository courseRepository;

    @Autowired
    private StudentSyllabusInsightRepository studentSyllabusInsightRepository;

    @Autowired
    private TranscriptService transcriptService;

    @MockitoBean
    private AiService aiService;

    @Test
    @DisplayName("US-32: importTranscriptPdf parses course codes and grades deterministically")
    void importTranscriptPdf_parsesDeterministicallyAndUpdatesGpa() {
        when(aiService.sendMultimodalPrompt(anyString(), anyString(), any()))
                .thenThrow(new GeminiAuthenticationException("No API key in test"));

        String content = "Fall 2025\nINF202 Database Management Systems 1  A\nCSS217 Software Architecture  B+\n";
        MockMultipartFile file = new MockMultipartFile(
                "file", "transcript.txt", "text/plain", content.getBytes(StandardCharsets.UTF_8));

        TranscriptImportResultDto result = documentIntelligenceService.importTranscriptPdf("240103000", file, false);

        assertThat(result.importedCount()).isEqualTo(2);
        assertThat(result.importedCourses()).containsExactlyInAnyOrder("INF202 (A)", "CSS217 (B+)");
        assertThat(result.engineUsed()).isEqualTo("SDU PDF Transcript Parser");
        assertThat(result.newCumulativeGpa()).isNotNull();
    }

    @Test
    @DisplayName("US-32 Full Official SDU Transcript: replaces history, creates missing courses, syncs IP enrolled courses & exact 3.42 GPA")
    void importFullOfficialRussianSduTranscript_syncsCoursesEnrolledGpaAndSemester() {
        MockMultipartFile file = new MockMultipartFile(
                "file",
                "sdu-transcript-ru.txt",
                "text/plain",
                SduTranscriptParserTest.SAMPLE_RUSSIAN_SDU_TRANSCRIPT.getBytes(StandardCharsets.UTF_8)
        );

        TranscriptImportResultDto result = documentIntelligenceService.importTranscriptPdf("240103000", file, true);

        assertThat(result.importedCount()).isEqualTo(35);
        assertThat(result.enrolledCount()).isEqualTo(8);
        assertThat(result.withdrawnCount()).isEqualTo(1);
        assertThat(result.totalEarnedCredits()).isEqualTo(134);
        assertThat(result.enrolledCredits()).isEqualTo(40);
        assertThat(result.newCumulativeGpa()).isEqualTo(3.42);
        assertThat(result.detectedSemester()).isEqualTo(5);
        assertThat(result.createdCoursesCount()).isGreaterThan(0);
        assertThat(result.engineUsed()).isEqualTo("SDU PDF Transcript Parser");
        assertThat(result.enrolledCourses()).containsExactlyInAnyOrder(
                "CSS314", "CSS331", "INF345", "INF406", "INF422", "INF451", "INF474", "MAT138");

        Student reloaded = studentRepository.findByStudentId("240103000").orElseThrow();
        assertThat(reloaded.getGpa()).isEqualTo(3.42);
        assertThat(reloaded.getCurrentSemester()).isEqualTo(5);
        assertThat(reloaded.getCatalogYear()).isEqualTo(2024);
        assertThat(reloaded.getEnrolledCourses()).hasSize(8);
        assertThat(transcriptService.getCompletedCourses(reloaded.getId())).hasSize(35);

        // Verify imported extra courses have clean English names and valid ECTS <= 15
        assertThat(courseRepository.findByCode("MDE003")).isPresent()
                .get().satisfies(c -> {
                    assertThat(c.getName()).isEqualTo("General English (Level B1)");
                    assertThat(c.getCredits()).isEqualTo(6);
                });
        assertThat(courseRepository.findByCode("CSS108")).isPresent()
                .get().satisfies(c -> {
                    assertThat(c.getName()).isEqualTo("Programming Technologies and Educational Practice");
                    assertThat(c.getCredits()).isEqualTo(5);
                });
        assertThat(courseRepository.findByCode("MDE125")).isPresent()
                .get().satisfies(c -> assertThat(c.getName()).isEqualTo("Russian Language 1 (Level B2)"));
    }

    @Test
    @DisplayName("US-33: applyLanguageCertificate exempts MDE190 and MDE191 for qualifying IELTS score and rejects low scores")
    void applyLanguageCertificate_validatesThresholdAndExemptsLanguageCourses() {
        LanguageExemptionResultDto result = documentIntelligenceService.applyLanguageCertificate(
                "240103000", "IELTS", "7.0", null);

        assertThat(result.certificateLabel()).isEqualTo("IELTS 7.0");
        assertThat(result.exemptedCourses()).containsExactlyInAnyOrder("MDE190", "MDE191");
        assertThat(result.freedCredits()).isEqualTo(10);

        Student updated = studentRepository.findByStudentId("240103000").orElseThrow();
        assertThat(updated.getLanguageCertificate()).isEqualTo("IELTS 7.0");
        assertThat(transcriptService.getCompletedCourses(updated.getId()))
                .anyMatch(c -> "MDE190".equals(c.code()) && "P".equals(c.letterGrade()));

        assertThatThrownBy(() -> documentIntelligenceService.applyLanguageCertificate(
                "240103000", "IELTS", "4.5", null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("minimum SDU exemption threshold");
    }

    @Test
    @DisplayName("US-45 & US-46: syllabus analysis and job description skill matching rank relevant SDU courses")
    void syllabusAndJobMatching_extractTechStackAndRankCourses() {
        when(aiService.sendMultimodalPrompt(anyString(), anyString(), any()))
                .thenThrow(new GeminiAuthenticationException("offline"));
        when(aiService.sendPrompt(anyString()))
                .thenThrow(new GeminiAuthenticationException("offline"));

        Student student = studentRepository.findByStudentId("240103000").orElseThrow();
        String syllabusText = "INF345 Fundamentals of DevOps. Covers Docker, Kubernetes, CI/CD, Linux and AWS cloud pipelines with a final project.";
        MockMultipartFile syllabus = new MockMultipartFile(
                "file", "inf345-syllabus.txt", "text/plain", syllabusText.getBytes(StandardCharsets.UTF_8));

        SyllabusAnalysisDto analysis = documentIntelligenceService.analyzeSyllabus(student, syllabus, "INF345");
        assertThat(analysis.estimatedWeeklyHours()).isBetween(4, 24);
        assertThat(analysis.techStack()).contains("Docker", "Kubernetes", "CI/CD", "Linux", "AWS");
        assertThat(analysis.matchedCourseCode()).isEqualTo("INF345");

        var inf345 = courseRepository.findByCode("INF345").orElseThrow();
        assertThat(studentSyllabusInsightRepository
                .findTopByStudent_IdAndCourse_IdOrderByAnalyzedAtDesc(student.getId(), inf345.getId()))
                .isPresent();

        JobMatchResultDto match = documentIntelligenceService.matchJobDescription(
                student,
                "Looking for a Backend & DevOps Engineer experienced with Docker, Kubernetes, PostgreSQL, SQL, and CI/CD pipelines.");
        assertThat(match.extractedSkills()).contains("Docker", "Kubernetes", "PostgreSQL", "SQL", "CI/CD");
        assertThat(match.matchedCourses()).isNotEmpty();
        assertThat(match.matchedCourses()).anyMatch(c -> "INF345".equals(c.code()) || "INF202".equals(c.code()));
    }
}
