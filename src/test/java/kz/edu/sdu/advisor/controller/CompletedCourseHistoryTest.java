package kz.edu.sdu.advisor.controller;

import kz.edu.sdu.advisor.model.Student;
import kz.edu.sdu.advisor.model.dto.CompletedCourseDto;
import kz.edu.sdu.advisor.repository.CourseRepository;
import kz.edu.sdu.advisor.repository.StudentRepository;
import kz.edu.sdu.advisor.service.CartService;
import kz.edu.sdu.advisor.exception.PrerequisiteNotMetException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class CompletedCourseHistoryTest {
    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private StudentRepository students;
    @Autowired private CourseRepository courses;
    @Autowired private CartService cart;

    private MockHttpSession session(String studentId) {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("authenticatedStudentId", studentId);
        return session;
    }

    @Test
    void rendersRecordedHistoryAndEscapesSemester() throws Exception {
        Long id = students.findByStudentId("240103000").orElseThrow().getId();
        jdbc.update("update student_courses set letter_grade = ?, semester_taken = ? where student_id = ? and course_id = (select id from courses where code = ?)",
                "A-", "Fall 2024 <script>alert(1)</script>", id, "CSS105");

        String html = mvc.perform(get("/dashboard").session(session("240103000")))
                .andExpect(status().isOk())
                .andExpect(model().attribute("completedCourses", hasSize(8)))
                .andExpect(content().string(containsString("Fall 2024 &lt;script&gt;")))
                .andReturn().getResponse().getContentAsString();
        String table = completedTable(html);
        assertTrue(table.matches("(?s).*<td>CSS105</td>\\s*<td>Fundamentals of Programming</td>\\s*<td>\\s*<span[^>]*class=\"grade-pill tabular-nums grade-tier-a\"[^>]*title=\"[^\"]*3\\.67 GPA points\"[^>]*>\\s*<span>A-</span>\\s*<span class=\"grade-pts\">3\\.67</span>\\s*</span>\\s*</td>\\s*<td>5</td>.*"),
                () -> "Unexpected table HTML:\n" + table);
        assertFalse(table.contains("<script>"));
        assertFalse(table.contains("CSS215"));
        assertTrue(table.indexOf("CSS105") < table.indexOf("INF106"));
    }

    @Test
    void preservesLegacyCompletionsWithMissingMetadata() throws Exception {
        Student legacy = new Student();
        legacy.setStudentId("us29-legacy");
        legacy.setName("Legacy Student");
        students.saveAndFlush(legacy);
        Long courseId = courses.findByCode("CSS105").orElseThrow().getId();
        jdbc.update("insert into student_courses (student_id, course_id, letter_grade, semester_taken) values (?, ?, ?, ?)",
                legacy.getId(), courseId, null, null);

        String html = mvc.perform(get("/dashboard").session(session("us29-legacy")))
                .andExpect(status().isOk())
                .andExpect(model().attribute("completedCourses", hasSize(1)))
                .andReturn().getResponse().getContentAsString();
        String table = completedTable(html);
        assertEquals(2, table.split(">Not recorded<", -1).length - 1);
        assertTrue(table.contains("grade-tier-neutral"));
        assertFalse(table.contains("grade-pts"));
    }

    @Test
    void emptyStudentCannotSeeOtherStudentsHistory() throws Exception {
        Student empty = new Student();
        empty.setStudentId("us29-empty");
        empty.setName("Empty History");
        students.saveAndFlush(empty);

        mvc.perform(get("/dashboard").session(session("us29-empty")))
                .andExpect(status().isOk())
                .andExpect(model().attribute("completedCourses", empty()))
                .andExpect(content().string(containsString("No completed courses yet.")))
                .andExpect(content().string(not(containsString("aria-label=\"Completed course history\""))))
                .andExpect(content().string(not(containsString("id=\"completed-courses-table\""))));
    }

    @Test
    void sameCourseHasStudentSpecificGradesAndTermsAndIgnoresRequestStudentIds() throws Exception {
        Long demoId = students.findByStudentId("240103000").orElseThrow().getId();
        Long courseId = courses.findByCode("CSS105").orElseThrow().getId();
        Student other = new Student();
        other.setStudentId("us29-other");
        other.setName("Other Student");
        students.saveAndFlush(other);
        jdbc.update("insert into student_courses (student_id, course_id, letter_grade, semester_taken) values (?, ?, ?, ?)",
                other.getId(), courseId, "B+", "Spring 2025");
        jdbc.update("update student_courses set letter_grade = ?, semester_taken = ? where student_id = ? and course_id = ?",
                "A-", "Fall 2024", demoId, courseId);

        mvc.perform(get("/dashboard").session(session("us29-other"))
                        .param("studentId", "240103000").param("student_id", demoId.toString()))
                .andExpect(status().isOk())
                .andExpect(model().attribute("completedCourses", List.of(new CompletedCourseDto(
                        "CSS105", "Fundamentals of Programming", 5, "B+", "Spring 2025"))));
        mvc.perform(get("/dashboard").session(session("240103000")))
                .andExpect(model().attribute("completedCourses", hasItem(new CompletedCourseDto(
                        "CSS105", "Fundamentals of Programming", 5, "A-", "Fall 2024"))));
    }

    @Test
    void unauthenticatedStudentSelectorCannotAccessHistory() throws Exception {
        mvc.perform(get("/dashboard").param("studentId", "240103000"))
                .andExpect(redirectedUrl("/login"))
                .andExpect(content().string(not(containsString("CSS105"))));
    }

    @Test
    void recordedMetadataDoesNotChangeStandingCreditsOrPrerequisites() throws Exception {
        Long id = students.findByStudentId("240103000").orElseThrow().getId();
        jdbc.update("update student_courses set letter_grade = ?, semester_taken = ? where student_id = ?",
                "A", "Fall 2024", id);

        mvc.perform(get("/dashboard").session(session("240103000")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("41 / 240 ECTS completed")))
                .andExpect(content().string(containsString("20 ECTS")))
                .andExpect(content().string(containsString("4.00")))
                .andExpect(content().string(containsString("Honor Standing")));
        Student student = students.findByStudentId("240103000").orElseThrow();
        assertEquals(41, student.getCompletedCredits());
        assertDoesNotThrow(() -> cart.validatePrerequisites(student, courses.findByCode("INF202").orElseThrow()));
        assertThrows(PrerequisiteNotMetException.class,
                () -> cart.validatePrerequisites(student, courses.findByCode("CSS217").orElseThrow()));
    }

    @Test
    void blankGradesAndTermsUseMissingDataFallback() throws Exception {
        Long id = students.findByStudentId("240103000").orElseThrow().getId();
        jdbc.update("update student_courses set letter_grade = ?, semester_taken = ? where student_id = ?",
                "   ", "", id);
        String html = mvc.perform(get("/dashboard").session(session("240103000")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String table = completedTable(html);
        assertEquals(16, table.split(">Not recorded<", -1).length - 1);
        assertEquals(8, table.split("grade-tier-neutral", -1).length - 1);
        assertEquals(8, table.split("<td>Not recorded</td>", -1).length - 1);
    }

    @Test
    void gradeBadgeTiersAndLabelsMatchSduScale() {
        CompletedCourseDto a = new CompletedCourseDto("CSS105", "Programming", 5, "A", "Fall 2024");
        assertEquals("grade-tier-a", a.gradeTierClass());
        assertEquals("4.00", a.gradePointsLabel());
        assertEquals("Excellent — 4.00 GPA points", a.gradeTooltip());

        CompletedCourseDto aMinus = new CompletedCourseDto("CSS105", "Programming", 5, " a- ", "Fall 2024");
        assertEquals("grade-tier-a", aMinus.gradeTierClass());
        assertEquals("3.67", aMinus.gradePointsLabel());
        assertEquals("Excellent — 3.67 GPA points", aMinus.gradeTooltip());

        CompletedCourseDto bPlus = new CompletedCourseDto("MAT137", "Math", 5, "B+", "Fall 2024");
        assertEquals("grade-tier-b", bPlus.gradeTierClass());
        assertEquals("3.33", bPlus.gradePointsLabel());

        CompletedCourseDto b = new CompletedCourseDto("INF106", "ICT", 5, "B", "Fall 2024");
        assertEquals("grade-tier-b", b.gradeTierClass());
        assertEquals("3.00", b.gradePointsLabel());

        CompletedCourseDto bMinus = new CompletedCourseDto("INF106", "ICT", 5, "B-", "Fall 2024");
        assertEquals("grade-tier-b", bMinus.gradeTierClass());
        assertEquals("2.67", bMinus.gradePointsLabel());

        CompletedCourseDto cPlus = new CompletedCourseDto("MAT151", "Algebra", 5, "C+", "Spring 2025");
        assertEquals("grade-tier-c", cPlus.gradeTierClass());
        assertEquals("2.33", cPlus.gradePointsLabel());

        CompletedCourseDto d = new CompletedCourseDto("MAT151", "Algebra", 5, "D", "Spring 2025");
        assertEquals("grade-tier-c", d.gradeTierClass());
        assertEquals("1.00", d.gradePointsLabel());

        CompletedCourseDto f = new CompletedCourseDto("CSS215", "Algorithms", 5, "F", "Fall 2025");
        assertEquals("grade-tier-f", f.gradeTierClass());
        assertEquals("0.00", f.gradePointsLabel());
        assertEquals("Fail — 0.00 GPA points (retake eligible)", f.gradeTooltip());

        CompletedCourseDto fx = new CompletedCourseDto("CSS215", "Algorithms", 5, "FX", "Fall 2025");
        assertEquals("grade-tier-f", fx.gradeTierClass());
        assertEquals("0.00", fx.gradePointsLabel());

        CompletedCourseDto aw = new CompletedCourseDto("CSS215", "Algorithms", 5, "AW", "Fall 2025");
        assertEquals("grade-tier-f", aw.gradeTierClass());
        assertEquals("0.00", aw.gradePointsLabel());

        CompletedCourseDto np = new CompletedCourseDto("MDE160", "Community", 0, "NP", "Fall 2024");
        assertEquals("grade-tier-f", np.gradeTierClass());
        assertEquals("No Pass", np.gradePointsLabel());

        CompletedCourseDto pass = new CompletedCourseDto("MDE003", "Turkish", 6, "P", "Fall 2024");
        assertEquals("grade-tier-neutral", pass.gradeTierClass());
        assertEquals("Pass", pass.gradePointsLabel());

        CompletedCourseDto ip = new CompletedCourseDto("INF202", "DBMS", 5, "IP", "Spring 2026");
        assertEquals("grade-tier-neutral", ip.gradeTierClass());
        assertEquals("In Prog", ip.gradePointsLabel());

        CompletedCourseDto w = new CompletedCourseDto("INF202", "DBMS", 5, "W", "Spring 2026");
        assertEquals("grade-tier-neutral", w.gradeTierClass());
        assertEquals("Withdrawn", w.gradePointsLabel());

        CompletedCourseDto notRecorded = new CompletedCourseDto("CSS105", "Programming", 5, "Not recorded", "Fall 2024");
        assertEquals("grade-tier-neutral", notRecorded.gradeTierClass());
        assertNull(notRecorded.gradePointsLabel());
        assertEquals("Grade not recorded", notRecorded.gradeTooltip());

        CompletedCourseDto nullGrade = new CompletedCourseDto("CSS105", "Programming", 5, null, "Fall 2024");
        assertEquals("grade-tier-neutral", nullGrade.gradeTierClass());
        assertNull(nullGrade.gradePointsLabel());
        assertEquals("Grade not recorded", nullGrade.gradeTooltip());
    }

    @Test
    void staleSessionRedirectsToLogin() throws Exception {
        mvc.perform(get("/dashboard").session(session("does-not-exist")))
                .andExpect(redirectedUrl("/login"));
    }

    private String completedTable(String html) {
        int start = html.indexOf("<table class=\"completed-table\"");
        assertTrue(start >= 0, "Completed course table is present");
        return html.substring(start, html.indexOf("</table>", start));
    }
}
