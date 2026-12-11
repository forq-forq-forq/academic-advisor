package kz.edu.sdu.advisor.service;

import jakarta.persistence.EntityManager;
import kz.edu.sdu.advisor.exception.PrerequisiteNotMetException;
import kz.edu.sdu.advisor.model.Course;
import kz.edu.sdu.advisor.model.CourseCompletion;
import kz.edu.sdu.advisor.model.Student;
import kz.edu.sdu.advisor.model.dto.CartDto;
import kz.edu.sdu.advisor.model.dto.CompletedCourseDto;
import kz.edu.sdu.advisor.model.dto.EnrolledCourseDto;
import kz.edu.sdu.advisor.repository.CartItemRepository;
import kz.edu.sdu.advisor.repository.CourseCompletionRepository;
import kz.edu.sdu.advisor.repository.CourseRepository;
import kz.edu.sdu.advisor.repository.StudentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class CartServiceTest {

    private static final String STUDENT_ID = "240103000";

    @Autowired
    private CartService cartService;

    @Autowired
    private CartItemRepository cartItemRepository;

    @Autowired
    private CourseRepository courseRepository;

    @Autowired
    private CourseCompletionRepository courseCompletionRepository;

    @Autowired
    private StudentRepository studentRepository;

    @Autowired
    private TranscriptService transcriptService;

    @Autowired
    private EntityManager entityManager;

    private Course course2cr;
    private Course course5cr;
    private Course course0cr;

    @BeforeEach
    void setUp() {
        cartItemRepository.deleteAll();

        course2cr = courseRepository.findByCode("MDE291").orElseGet(() -> {
            Course c = new Course();
            c.setCode("MDE291");
            c.setName("Physical Education 1");
            c.setCredits(2);
            return courseRepository.save(c);
        });

        course5cr = courseRepository.findByCode("MAT137").orElseGet(() -> {
            Course c = new Course();
            c.setCode("MAT137");
            c.setName("Mathematics for Information Systems 1");
            c.setCredits(5);
            return courseRepository.save(c);
        });

        course0cr = courseRepository.findByCode("MDE160").orElseGet(() -> {
            Course c = new Course();
            c.setCode("MDE160");
            c.setName("Community Engagement and Value Based Society 1");
            c.setCredits(0);
            return courseRepository.save(c);
        });
    }

    @Test
    @DisplayName("QA-1: Empty cart display -> 0 / 40 credits, Light, green")
    void emptyCart_shouldHaveZeroCreditsAndLightWorkload() {
        CartDto cart = cartService.getCart(STUDENT_ID);

        assertThat(cart.items()).isEmpty();
        assertThat(cart.totalCredits()).isEqualTo(0);
        assertThat(cart.maxCredits()).isEqualTo(40);
        assertThat(cart.workloadState()).isEqualTo("Light");
        assertThat(cart.workloadColor()).isEqualTo("green");
        assertThat(cart.empty()).isTrue();
    }

    @Test
    @DisplayName("QA-2: Add course with credits -> Light workload (0-15 credits)")
    void addCourse_shouldIncreaseCreditsAndRetainLightWorkload() {
        CartDto cart = cartService.addCourse(STUDENT_ID, course5cr.getId());

        assertThat(cart.items()).hasSize(1);
        assertThat(cart.totalCredits()).isEqualTo(5);
        assertThat(cart.workloadState()).isEqualTo("Light");
        assertThat(cart.workloadColor()).isEqualTo("green");
        assertThat(cart.empty()).isFalse();
    }

    @Test
    @DisplayName("QA-3: Balanced load threshold (15-30 credits)")
    void balancedLoadThreshold_shouldEvaluateToBalancedAndYellow() {
        assertThat(cartService.getWorkloadState(15)).isEqualTo("Balanced");
        assertThat(cartService.getWorkloadColor(15)).isEqualTo("yellow");

        assertThat(cartService.getWorkloadState(20)).isEqualTo("Balanced");
        assertThat(cartService.getWorkloadColor(20)).isEqualTo("yellow");

        assertThat(cartService.getWorkloadState(30)).isEqualTo("Balanced");
        assertThat(cartService.getWorkloadColor(30)).isEqualTo("yellow");
    }

    @Test
    @DisplayName("QA-4: Overload state threshold (> 30 credits)")
    void overloadThreshold_shouldEvaluateToOverloadAndRed() {
        assertThat(cartService.getWorkloadState(31)).isEqualTo("Overload");
        assertThat(cartService.getWorkloadColor(31)).isEqualTo("red");

        assertThat(cartService.getWorkloadState(40)).isEqualTo("Overload");
        assertThat(cartService.getWorkloadColor(40)).isEqualTo("red");
    }

    @Test
    @DisplayName("QA-5: Remove course updates credits and workload immediately")
    void removeCourse_shouldDecreaseCreditsAndReevaluateWorkload() {
        cartService.addCourse(STUDENT_ID, course2cr.getId());
        cartService.addCourse(STUDENT_ID, course5cr.getId());

        CartDto cartBefore = cartService.getCart(STUDENT_ID);
        assertThat(cartBefore.totalCredits()).isEqualTo(7);

        CartDto cartAfter = cartService.removeCourse(STUDENT_ID, course2cr.getId());
        assertThat(cartAfter.items()).hasSize(1);
        assertThat(cartAfter.totalCredits()).isEqualTo(5);
        assertThat(cartAfter.workloadState()).isEqualTo("Light");
    }

    @Test
    @DisplayName("QA-9: Adding a zero ECTS course should not break or increment counter")
    void zeroEctsCourse_shouldNotChangeTotalCredits() {
        CartDto cart = cartService.addCourse(STUDENT_ID, course0cr.getId());

        assertThat(cart.items()).hasSize(1);
        assertThat(cart.totalCredits()).isEqualTo(0);
        assertThat(cart.workloadState()).isEqualTo("Light");
    }

    @Test
    @DisplayName("Duplicate course addition should be idempotent (prevent duplicates)")
    void addSameCourseTwice_shouldNotDuplicateInCart() {
        cartService.addCourse(STUDENT_ID, course2cr.getId());
        CartDto cart = cartService.addCourse(STUDENT_ID, course2cr.getId());

        assertThat(cart.items()).hasSize(1);
        assertThat(cart.totalCredits()).isEqualTo(2);
    }

    @Test
    @DisplayName("Adding with non-existent student or course should throw IllegalArgumentException")
    void invalidStudentOrCourse_shouldThrowException() {
        assertThatThrownBy(() -> cartService.addCourse("999999999", course2cr.getId()))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> cartService.addCourse(STUDENT_ID, 999999L))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("US-12 QA-1: Add course with satisfied prerequisites -> succeeds")
    void addCourse_withSatisfiedPrerequisites_shouldSucceed() {
        Course inf202 = courseRepository.findByCode("INF202").orElseThrow();
        CartDto cart = cartService.addCourse(STUDENT_ID, inf202.getId());

        assertThat(cart.items()).hasSize(1);
        assertThat(cart.items().get(0).code()).isEqualTo("INF202");
    }

    @Test
    @DisplayName("US-12 QA-2: Add course with uncompleted prerequisite -> throws PrerequisiteNotMetException")
    void addCourse_withMissingPrerequisites_shouldThrowException() {
        Course css217 = courseRepository.findByCode("CSS217").orElseThrow();

        assertThatThrownBy(() -> cartService.addCourse(STUDENT_ID, css217.getId()))
                .isInstanceOf(kz.edu.sdu.advisor.exception.PrerequisiteNotMetException.class)
                .hasMessageContaining("Cannot add CSS217: missing prerequisite CSS215")
                .satisfies(ex -> {
                    kz.edu.sdu.advisor.exception.PrerequisiteNotMetException pEx =
                            (kz.edu.sdu.advisor.exception.PrerequisiteNotMetException) ex;
                    assertThat(pEx.getCourse().getCode()).isEqualTo("CSS217");
                    assertThat(pEx.getMissingPrerequisites())
                            .extracting(Course::getCode)
                            .containsExactly("CSS215");
                });
    }

    @Test
    @DisplayName("US-12 QA-3: Currently enrolled courses do NOT satisfy prerequisite requirement")
    void currentlyEnrolledCourse_doesNotSatisfyPrerequisite() {
        // CSS215 is in student's enrolledCourses, but not completedCourses
        Course css217 = courseRepository.findByCode("CSS217").orElseThrow();

        assertThatThrownBy(() -> cartService.addCourse(STUDENT_ID, css217.getId()))
                .isInstanceOf(kz.edu.sdu.advisor.exception.PrerequisiteNotMetException.class);
    }

    @Test
    @DisplayName("US-12 QA-4: Add course with no prerequisites -> succeeds")
    void addCourse_withoutPrerequisites_shouldSucceed() {
        Course inf106 = courseRepository.findByCode("INF106").orElseThrow();
        CartDto cart = cartService.addCourse(STUDENT_ID, inf106.getId());

        assertThat(cart.items()).hasSize(1);
        assertThat(cart.items().get(0).code()).isEqualTo("INF106");
    }

    @Test
    @DisplayName("US-13 QA-1 & QA-5: CartDto formattedCodes provides comma-separated course codes in order")
    void cartDto_formattedCodes_shouldReturnCommaSeparatedCodes() {
        // Empty cart
        CartDto emptyCart = cartService.getCart(STUDENT_ID);
        assertThat(emptyCart.formattedCodes()).isEmpty();

        // Add 1 course
        cartService.addCourse(STUDENT_ID, course5cr.getId()); // MAT137
        CartDto singleCart = cartService.getCart(STUDENT_ID);
        assertThat(singleCart.formattedCodes()).isEqualTo("MAT137");

        // Add 2nd course
        cartService.addCourse(STUDENT_ID, course2cr.getId()); // MDE291
        CartDto twoCart = cartService.getCart(STUDENT_ID);
        assertThat(twoCart.formattedCodes()).isEqualTo("MAT137, MDE291");

        // Remove 1 course
        CartDto afterRemove = cartService.removeCourse(STUDENT_ID, course5cr.getId());
        assertThat(afterRemove.formattedCodes()).isEqualTo("MDE291");
    }

    @Test
    @DisplayName("Strict Prerequisites: Staging a prerequisite in cart does NOT allow adding dependent course")
    void stagingPrerequisiteInCart_doesNotSatisfyCompletedPrerequisiteRule() {
        Course css215 = courseRepository.findByCode("CSS215").orElseThrow();
        Course css217 = courseRepository.findByCode("CSS217").orElseThrow();

        CartDto withPrereq = cartService.addCourse(STUDENT_ID, css215.getId());
        assertThat(withPrereq.items())
                .extracting(kz.edu.sdu.advisor.model.dto.CartItemDto::code)
                .contains("CSS215");

        assertThatThrownBy(() -> cartService.addCourse(STUDENT_ID, css217.getId()))
                .isInstanceOf(PrerequisiteNotMetException.class)
                .hasMessageContaining("CSS215");
    }

    @Test
    @DisplayName("US-14 QA-1, QA-2 & QA-4: Cart evaluates maximum credit limit warning and excess credits")
    void creditLimitEvaluation_shouldProvideWarningWhenExceeded() {
        cartService.addCourse(STUDENT_ID, course2cr.getId()); // 2
        cartService.addCourse(STUDENT_ID, course5cr.getId()); // 5
        CartDto normalCart = cartService.getCart(STUDENT_ID);

        assertThat(normalCart.totalCredits()).isEqualTo(7);
        assertThat(normalCart.exceedsLimit()).isFalse();
        assertThat(normalCart.excessCredits()).isEqualTo(0);
        assertThat(normalCart.limitWarning()).isNull();

        CartDto overloadedDto = new CartDto(
                normalCart.items(),
                42,
                40,
                "Overload",
                "red",
                false,
                normalCart.formattedCodes()
        );

        assertThat(overloadedDto.exceedsLimit()).isTrue();
        assertThat(overloadedDto.excessCredits()).isEqualTo(2);
        assertThat(overloadedDto.limitWarning())
                .contains("Credit limit exceeded")
                .contains("42 ECTS")
                .contains("40 ECTS")
                .contains("2 ECTS");
    }

    @Test
    @DisplayName("Removing a staged prerequisite course from cart removes it cleanly")
    void removePrerequisiteFromCart_shouldRemoveCleanly() {
        Course css215 = courseRepository.findByCode("CSS215").orElseThrow();

        cartService.addCourse(STUDENT_ID, css215.getId());
        assertThat(cartService.getCart(STUDENT_ID).items()).hasSize(1);

        CartDto afterRemove = cartService.removeCourse(STUDENT_ID, css215.getId());
        assertThat(afterRemove.items()).isEmpty();
        assertThat(afterRemove.totalCredits()).isEqualTo(0);
    }

    @Test
    @DisplayName("Course Enrollment: enrollCartCourses moves cart items to enrolledCourses and cancelEnrolledCourse removes them")
    void enrollAndCancelCourses_shouldManageStudentEnrolledCourses() {
        Course inf202 = courseRepository.findByCode("INF202").orElseThrow();
        cartService.addCourse(STUDENT_ID, inf202.getId());

        List<EnrolledCourseDto> enrolledAfterConfirm = cartService.enrollCartCourses(STUDENT_ID);
        assertThat(enrolledAfterConfirm).extracting(EnrolledCourseDto::code).contains("INF202");
        assertThat(cartService.getCart(STUDENT_ID).items()).isEmpty();

        List<EnrolledCourseDto> enrolledAfterCancel = cartService.cancelEnrolledCourse(STUDENT_ID, inf202.getId());
        assertThat(enrolledAfterCancel).extracting(EnrolledCourseDto::code).doesNotContain("INF202");
    }

    @Test
    @DisplayName("Retake & Pass Flow: completed course can be retaken, passed with higher grade, and semester completed in batch")
    void retakeAndPassCourses_shouldUpdateTranscriptAndGpa() {
        Course inf106 = courseRepository.findByCode("INF106").orElseThrow();
        Course css215 = courseRepository.findByCode("CSS215").orElseThrow();

        // Retake completed course INF106 -> cart & enrolled mark retake=true
        CartDto retakeCart = cartService.addCourse(STUDENT_ID, inf106.getId());
        assertThat(retakeCart.items()).anyMatch(i -> "INF106".equals(i.code()) && i.retake());

        List<EnrolledCourseDto> enrolled = cartService.enrollCartCourses(STUDENT_ID);
        assertThat(enrolled).anyMatch(e -> "INF106".equals(e.code()) && e.retake());

        // Pass single enrolled course CSS215 with A
        CartService.PassCourseResult passRes = cartService.completeEnrolledCourse(
                STUDENT_ID, css215.getId(), "A", "Fall 2026");
        assertThat(passRes.enrolledCourses()).extracting(EnrolledCourseDto::code).doesNotContain("CSS215");
        assertThat(passRes.completedCourseCodes()).contains("CSS215");
        assertThat(passRes.gpa()).isNotNull();

        // Complete all remaining enrolled courses in batch -> INF106 retake updates transcript
        CartService.CompleteSemesterResult semRes = cartService.completeAllEnrolledCourses(
                STUDENT_ID, java.util.Map.of(inf106.getId(), "A"), "Spring 2027");
        assertThat(semRes.enrolledCourses()).isEmpty();
        assertThat(semRes.enrolledCredits()).isEqualTo(0);
        assertThat(semRes.currentSemester()).isEqualTo(4);

        entityManager.flush();
        entityManager.clear();

        Student reloadedAfterBatch = studentRepository.findByStudentId(STUDENT_ID).orElseThrow();
        List<CompletedCourseDto> transcriptAfterBatch = transcriptService.getCompletedCourses(reloadedAfterBatch.getId());
        assertThat(transcriptAfterBatch).anyMatch(c ->
                "INF106".equals(c.code())
                        && "A".equals(c.letterGrade())
                        && "Spring 2027".equals(c.semesterTaken()));
    }

    @Test
    @DisplayName("Retake Single Pass: passing a retaken course updates transcript grade, semester, and GPA even when grade changes")
    void retakeSinglePass_shouldUpdateTranscriptGradeSemesterAndGpa() {
        Student student = studentRepository.findByStudentId(STUDENT_ID).orElseThrow();
        Course css105 = courseRepository.findByCode("CSS105").orElseThrow();
        CourseCompletion initial = courseCompletionRepository
                .findById(new CourseCompletion.Id(student.getId(), css105.getId()))
                .orElseThrow();
        assertThat(initial.getLetterGrade()).isEqualTo("A");

        cartService.addCourse(STUDENT_ID, css105.getId());
        cartService.enrollCartCourses(STUDENT_ID);

        CartService.PassCourseResult result = cartService.completeEnrolledCourse(
                STUDENT_ID, css105.getId(), "B", "Spring 2027");
        assertThat(result.retake()).isTrue();
        assertThat(result.message()).contains("CSS105").contains("B").contains("Spring 2027");

        entityManager.flush();
        entityManager.clear();

        Student reloaded = studentRepository.findByStudentId(STUDENT_ID).orElseThrow();
        List<CompletedCourseDto> completed = transcriptService.getCompletedCourses(reloaded.getId());
        assertThat(completed).anyMatch(c ->
                "CSS105".equals(c.code())
                        && "B".equals(c.letterGrade())
                        && "Spring 2027".equals(c.semesterTaken()));
        assertThat(reloaded.getGpa()).isEqualTo(result.gpa());
    }
}
