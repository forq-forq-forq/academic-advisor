package kz.edu.sdu.advisor.service;

import kz.edu.sdu.advisor.model.Course;
import kz.edu.sdu.advisor.model.Student;
import kz.edu.sdu.advisor.model.StudentSyllabusInsight;
import kz.edu.sdu.advisor.repository.CourseRepository;
import kz.edu.sdu.advisor.repository.StudentRepository;
import kz.edu.sdu.advisor.repository.StudentSyllabusInsightRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class AcademicContextServiceTest {

    @Autowired
    private AcademicContextService academicContextService;

    @Autowired
    private StudentRepository studentRepository;

    @Autowired
    private CourseRepository courseRepository;

    @Autowired
    private CartService cartService;

    @Autowired
    private TranscriptService transcriptService;

    @Autowired
    private RoadmapService roadmapService;

    @Autowired
    private StudentSyllabusInsightRepository studentSyllabusInsightRepository;

    @Test
    @DisplayName("US-41: buildContextualPrompt includes student profile, completed courses, enrolled courses, cart items, and eligible courses")
    void buildContextualPrompt_includesFullStudentContext() {
        Course css105 = courseRepository.findByCode("CSS105").orElseThrow();
        Course inf202 = courseRepository.findByCode("INF202").orElseThrow();

        transcriptService.saveCompletion("240103000", css105.getId(), "A", "Fall 2024");
        transcriptService.updateAcademicProfile("240103000", 3, "Backend Software Engineer");
        cartService.addCourse("240103000", inf202.getId());

        Student student = studentRepository.findByStudentId("240103000").orElseThrow();
        String prompt = academicContextService.buildContextualPrompt(
                student, "What courses should I take next?", "/planner", "{\"cartCount\":1}", java.util.List.of());

        assertTrue(prompt.contains("John Doe (ID: 240103000)"));
        assertTrue(prompt.contains("Major: Information Systems (Faculty: SITAM)"));
        assertTrue(prompt.contains("Career Goal / Track: Backend Software Engineer"));
        assertTrue(prompt.contains("Cumulative GPA: 3.80 (Standing: Honor Standing)"));
        assertTrue(prompt.contains("Student's Active Page in App: /planner"));
        assertTrue(prompt.contains("=== ACTIVE VIEW CONTEXT ==="));
        assertTrue(prompt.contains("{\"cartCount\":1}"));
        assertTrue(prompt.contains("CSS105 (Fundamentals of Programming, 5 ECTS): Grade=A, Semester=Fall 2024"));
        assertTrue(prompt.contains("CSS215 (Introduction to Algorithms, 5 ECTS)"));
        assertTrue(prompt.contains("INF202 (Database Management Systems 1, 5 ECTS, difficulty 3/5)"));
        assertTrue(prompt.contains("Average Cart Difficulty: 3.0 / 5.0"));
        assertTrue(prompt.contains("ALWAYS reply strictly in English"));
        assertTrue(prompt.contains("What courses should I take next?"));

        String planContext = academicContextService.buildSystemContext(
                student, "/planner", null, java.util.List.of(
                        new kz.edu.sdu.advisor.model.dto.CourseRecommendationDto(
                                inf202.getId(), "INF202", "Database Management Systems 1", 5, 3, "CORE", "Core course", true)));
        assertFalse(planContext.contains("=== ELIGIBLE NEXT COURSES ==="));
        assertTrue(planContext.contains("=== VALIDATED RECOMMENDED COURSES"));
    }

    @Test
    @DisplayName("Context 2.0 includes 8-semester roadmap, saved syllabus insights, retake candidates, season tags, and specialized intent prompts")
    void buildContextualPrompt_includesContext20AndSpecializedModes() {
        Course inf106 = courseRepository.findByCode("INF106").orElseThrow();
        Course css105 = courseRepository.findByCode("CSS105").orElseThrow();
        transcriptService.saveCompletion("240103000", inf106.getId(), "D", "Fall 2024");
        roadmapService.getRoadmap("240103000");

        Student student = studentRepository.findByStudentId("240103000").orElseThrow();
        StudentSyllabusInsight insight = new StudentSyllabusInsight();
        insight.setStudent(student);
        insight.setCourse(css105);
        insight.setCourseCode("CSS105");
        insight.setFileName("css105-syllabus.pdf");
        insight.setCourseTitle("Fundamentals of Programming");
        insight.setEstimatedWeeklyHours(9);
        insight.setEstimatedDifficulty(3);
        insight.setCareerRelevanceScore(92);
        insight.setTechStack("Java, OOP");
        insight.setWorkloadSummary("Weekly coding labs and midterm project.");
        insight.setCareerFitSummary("Core software engineering base.");
        studentSyllabusInsightRepository.saveAndFlush(insight);

        String roadmapPrompt = academicContextService.buildContextualPrompt(
                student, "Design a custom roadmap for an internship in Sem 6", "/planner", null, java.util.List.of());
        assertTrue(roadmapPrompt.contains("=== CURRENT 8-SEMESTER ROADMAP"));
        assertTrue(roadmapPrompt.contains("=== SAVED SYLLABUS INSIGHTS ==="));
        assertTrue(roadmapPrompt.contains("Java, OOP"));
        assertTrue(roadmapPrompt.contains("=== TOP RETAKE CANDIDATES FOR GPA IMPROVEMENT ==="));
        assertTrue(roadmapPrompt.contains("INF106"));
        assertTrue(roadmapPrompt.contains("season "));
        assertTrue(roadmapPrompt.contains("ACTIVE MODE: INTERACTIVE ROADMAP ARCHITECT"));
        assertTrue(roadmapPrompt.contains("MATH & SYMBOLS RULE"));

        String gpaPrompt = academicContextService.buildContextualPrompt(
                student, "Will I keep my scholarship at 3.40 GPA?", "/gpa", null, java.util.List.of());
        assertTrue(gpaPrompt.contains("ACTIVE MODE: SCHOLARSHIP & GPA ADVISOR"));
    }
}
