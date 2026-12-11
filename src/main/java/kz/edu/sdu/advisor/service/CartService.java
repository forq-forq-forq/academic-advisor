package kz.edu.sdu.advisor.service;

import kz.edu.sdu.advisor.exception.PrerequisiteNotMetException;
import kz.edu.sdu.advisor.model.CartItem;
import kz.edu.sdu.advisor.model.Course;
import kz.edu.sdu.advisor.model.CourseCompletion;
import kz.edu.sdu.advisor.model.Prerequisite;
import kz.edu.sdu.advisor.model.Student;
import kz.edu.sdu.advisor.model.dto.CartDto;
import kz.edu.sdu.advisor.model.dto.CartItemDto;
import kz.edu.sdu.advisor.model.dto.CompletedCourseDto;
import kz.edu.sdu.advisor.model.dto.EnrolledCourseDto;
import kz.edu.sdu.advisor.repository.CartItemRepository;
import kz.edu.sdu.advisor.repository.CourseCompletionRepository;
import kz.edu.sdu.advisor.repository.CourseRepository;
import kz.edu.sdu.advisor.repository.PrerequisiteRepository;
import kz.edu.sdu.advisor.repository.StudentRepository;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class CartService {

    public static final int LIGHT_THRESHOLD = 15;
    public static final int OVERLOAD_THRESHOLD = 30;

    /** Legacy transcript course codes accepted as equivalent prerequisites for 2026 IS Handbook courses. */
    public static final Map<String, Set<String>> PREREQ_EQUIVALENTS = Map.of(
            "INF108", Set.of("CSS108"),
            "INF114", Set.of("INF329"),
            "MDE111", Set.of("MDE125"),
            "MDE112", Set.of("MDE126")
    );

    private final CartItemRepository cartItemRepository;
    private final StudentRepository studentRepository;
    private final CourseRepository courseRepository;
    private final CourseCompletionRepository courseCompletionRepository;
    private final PrerequisiteRepository prerequisiteRepository;
    private final CumulativeGpaService cumulativeGpaService;

    @Getter
    @Value("${advisor.cart.max-credits:40}")
    private int maxCredits = 40;

    @Transactional(readOnly = true)
    public CartDto getCart(String studentId) {
        Student student = studentRepository.findByStudentId(studentId).orElse(null);
        Set<Long> completedIds = student != null ? resolveCompletedCourseIds(student) : Set.of();

        List<CartItem> items = cartItemRepository.findByStudent_StudentIdOrderByCourse_CodeAsc(studentId);
        List<CartItemDto> itemDtos = items.stream()
                .map(item -> new CartItemDto(
                        item.getId(),
                        item.getCourse().getId(),
                        item.getCourse().getCode(),
                        item.getCourse().getName(),
                        item.getCourse().getCredits() != null ? item.getCourse().getCredits() : 0,
                        completedIds.contains(item.getCourse().getId())
                ))
                .toList();

        int totalCredits = itemDtos.stream().mapToInt(CartItemDto::credits).sum();
        String workloadState = getWorkloadState(totalCredits);
        String workloadColor = getWorkloadColor(totalCredits);

        return new CartDto(itemDtos, totalCredits, maxCredits, workloadState, workloadColor, itemDtos.isEmpty());
    }

    @Transactional(readOnly = true)
    public int getTotalCredits(String studentId) {
        return getCart(studentId).totalCredits();
    }

    @Transactional
    public CartDto addCourse(String studentId, Long courseId) {
        Student student = studentRepository.findByStudentId(studentId)
                .orElseThrow(() -> new IllegalArgumentException("Student not found: " + studentId));

        Course course = courseRepository.findById(courseId)
                .orElseThrow(() -> new IllegalArgumentException("Course not found: " + courseId));

        // US-12: Verify that all required prerequisites have been completed (skip for retakes of already-completed courses)
        boolean isRetake = resolveCompletedCourseIds(student).contains(courseId);
        if (!isRetake) {
            validatePrerequisites(student, course);
        }

        if (!cartItemRepository.existsByStudent_StudentIdAndCourse_Id(studentId, courseId)) {
            CartItem item = new CartItem(student, course);
            cartItemRepository.save(item);
            log.info("Course {} added to cart for student {}", course.getCode(), studentId);
        } else {
            log.debug("Course {} already in cart for student {}", course.getCode(), studentId);
        }

        return getCart(studentId);
    }

    public void validatePrerequisites(Student student, Course course) {
        List<Prerequisite> prerequisites = prerequisiteRepository.findByCourse_Id(course.getId());
        if (prerequisites.isEmpty()) {
            return;
        }

        Set<Long> completedCourseIds = resolveCompletedCourseIds(student);
        Set<String> completedCodes = resolveCompletedCourseCodes(student);

        List<Course> missingPrerequisites = prerequisites.stream()
                .map(Prerequisite::getPrerequisiteCourse)
                .filter(req -> req != null && !isPrerequisiteSatisfied(req, completedCourseIds, completedCodes))
                .toList();

        if (!missingPrerequisites.isEmpty()) {
            log.warn("Student {} blocked from adding {}: missing prerequisites {}",
                    student.getStudentId(), course.getCode(),
                    missingPrerequisites.stream().map(Course::getCode).toList());
            throw new PrerequisiteNotMetException(course, missingPrerequisites);
        }
    }

    public static boolean isPrerequisiteSatisfied(Course req, Set<Long> completedIds, Set<String> completedCodes) {
        if (req == null) {
            return true;
        }
        if (req.getId() != null && completedIds.contains(req.getId())) {
            return true;
        }
        if (req.getCode() == null || completedCodes == null) {
            return false;
        }
        String code = req.getCode().toUpperCase(java.util.Locale.ROOT);
        if (completedCodes.contains(code)) {
            return true;
        }
        Set<String> equivalents = PREREQ_EQUIVALENTS.get(code);
        return equivalents != null && equivalents.stream().anyMatch(completedCodes::contains);
    }

    private Set<Long> resolveCompletedCourseIds(Student student) {
        Set<Long> ids = new HashSet<>();
        if (student == null) {
            return ids;
        }
        if (student.getCompletedCourses() != null) {
            student.getCompletedCourses().stream()
                    .filter(Objects::nonNull)
                    .map(Course::getId)
                    .filter(Objects::nonNull)
                    .forEach(ids::add);
        }
        if (student.getId() != null) {
            for (CourseCompletion completion : courseCompletionRepository.findForStudent(student.getId())) {
                if (completion.getCourse() != null && completion.getCourse().getId() != null) {
                    ids.add(completion.getCourse().getId());
                }
            }
        }
        return ids;
    }

    private Set<String> resolveCompletedCourseCodes(Student student) {
        Set<String> codes = new HashSet<>();
        if (student == null) {
            return codes;
        }
        if (student.getCompletedCourses() != null) {
            student.getCompletedCourses().stream()
                    .filter(Objects::nonNull)
                    .map(Course::getCode)
                    .filter(Objects::nonNull)
                    .map(c -> c.toUpperCase(java.util.Locale.ROOT))
                    .forEach(codes::add);
        }
        if (student.getId() != null) {
            for (CourseCompletion completion : courseCompletionRepository.findForStudent(student.getId())) {
                if (completion.getCourse() != null && completion.getCourse().getCode() != null) {
                    codes.add(completion.getCourse().getCode().toUpperCase(java.util.Locale.ROOT));
                }
            }
        }
        return codes;
    }

    @Transactional
    public CartDto removeCourse(String studentId, Long courseId) {
        cartItemRepository.deleteByStudent_StudentIdAndCourse_Id(studentId, courseId);
        log.info("Course ID {} removed from cart for student {}", courseId, studentId);
        return getCart(studentId);
    }

    public String getWorkloadState(int credits) {
        if (credits < LIGHT_THRESHOLD) {
            return "Light";
        } else if (credits <= OVERLOAD_THRESHOLD) {
            return "Balanced";
        } else {
            return "Overload";
        }
    }

    public String getWorkloadColor(int credits) {
        if (credits < LIGHT_THRESHOLD) {
            return "green";
        } else if (credits <= OVERLOAD_THRESHOLD) {
            return "yellow";
        } else {
            return "red";
        }
    }

    @Transactional(readOnly = true)
    public List<EnrolledCourseDto> getEnrolledCourses(String studentId) {
        Student student = studentRepository.findByStudentId(studentId).orElse(null);
        if (student == null || student.getEnrolledCourses() == null) {
            return List.of();
        }
        Set<Long> completedIds = resolveCompletedCourseIds(student);
        return student.getEnrolledCourses().stream()
                .filter(Objects::nonNull)
                .map(c -> EnrolledCourseDto.from(c, completedIds.contains(c.getId())))
                .sorted(Comparator.comparing(EnrolledCourseDto::code))
                .toList();
    }

    @Transactional(readOnly = true)
    public int getEnrolledCredits(String studentId) {
        return getEnrolledCourses(studentId).stream().mapToInt(EnrolledCourseDto::credits).sum();
    }

    /**
     * Confirms/enrolls all courses currently in the student's Semester Cart so they become
     * Currently Enrolled Courses on the Dashboard, then clears the cart.
     */
    @Transactional
    public List<EnrolledCourseDto> enrollCartCourses(String studentId) {
        Student student = studentRepository.findByStudentId(studentId)
                .orElseThrow(() -> new IllegalArgumentException("Student not found: " + studentId));

        List<CartItem> items = cartItemRepository.findByStudent_StudentIdOrderByCourse_CodeAsc(studentId);
        if (items.isEmpty()) {
            throw new IllegalArgumentException("Your cart is empty. Add courses before confirming enrollment.");
        }

        if (student.getEnrolledCourses() == null) {
            student.setEnrolledCourses(new HashSet<>());
        }
        for (CartItem item : items) {
            if (item.getCourse() != null) {
                student.getEnrolledCourses().add(item.getCourse());
            }
        }
        studentRepository.save(student);
        cartItemRepository.deleteAll(items);
        log.info("Enrolled {} course(s) from cart for student {}", items.size(), studentId);
        return getEnrolledCourses(studentId);
    }

    /**
     * Cancels/unenrolls a single currently enrolled course for the student.
     */
    @Transactional
    public List<EnrolledCourseDto> cancelEnrolledCourse(String studentId, Long courseId) {
        Student student = studentRepository.findByStudentId(studentId)
                .orElseThrow(() -> new IllegalArgumentException("Student not found: " + studentId));

        if (student.getEnrolledCourses() != null) {
            student.getEnrolledCourses().removeIf(c -> c != null && Objects.equals(c.getId(), courseId));
            studentRepository.save(student);
            log.info("Cancelled enrolled course ID {} for student {}", courseId, studentId);
        }
        return getEnrolledCourses(studentId);
    }

    /**
     * Moves all currently enrolled courses back into the student's Semester Cart so the student
     * can modify their selection at any time.
     */
    @Transactional
    public CartDto returnEnrolledToCart(String studentId) {
        Student student = studentRepository.findByStudentId(studentId)
                .orElseThrow(() -> new IllegalArgumentException("Student not found: " + studentId));

        if (student.getEnrolledCourses() != null && !student.getEnrolledCourses().isEmpty()) {
            for (Course course : new HashSet<>(student.getEnrolledCourses())) {
                if (course != null && !cartItemRepository.existsByStudent_StudentIdAndCourse_Id(studentId, course.getId())) {
                    cartItemRepository.save(new CartItem(student, course));
                }
            }
            student.getEnrolledCourses().clear();
            studentRepository.save(student);
            log.info("Returned enrolled courses to cart for student {}", studentId);
        }
        return getCart(studentId);
    }

    /**
     * Marks a single currently enrolled course as completed/passed, records or improves its
     * transcript grade (SDU retake policy: higher grade wins), removes it from enrolled/cart,
     * and recalculates cumulative GPA.
     */
    @Transactional
    public PassCourseResult completeEnrolledCourse(
            String studentId,
            Long courseId,
            String letterGrade,
            String semesterTaken) {

        Student student = studentRepository.findByStudentId(studentId)
                .orElseThrow(() -> new IllegalArgumentException("Student not found: " + studentId));
        Course course = courseRepository.findById(courseId)
                .orElseThrow(() -> new IllegalArgumentException("Course not found: " + courseId));

        String normalizedGrade = TranscriptService.normalizeAndValidateGrade(letterGrade);
        String normalizedSemester = TranscriptService.normalizeSemester(semesterTaken);
        if (normalizedSemester == null) {
            normalizedSemester = "Fall 2026";
        }

        RetakeOutcome outcome = upsertCompletion(student, course, normalizedGrade, normalizedSemester);

        if (student.getEnrolledCourses() != null) {
            student.getEnrolledCourses().removeIf(c -> c != null && Objects.equals(c.getId(), courseId));
        }
        if (cartItemRepository.existsByStudent_StudentIdAndCourse_Id(studentId, courseId)) {
            cartItemRepository.deleteByStudent_StudentIdAndCourse_Id(studentId, courseId);
        }

        Double updatedGpa = recalculateStudentGpa(student);
        List<EnrolledCourseDto> enrolledCourses = getEnrolledCourses(studentId);
        int enrolledCredits = enrolledCourses.stream().mapToInt(EnrolledCourseDto::credits).sum();
        List<String> completedCodes = resolveCompletedCourseCodes(student).stream().sorted().toList();

        String actionMsg;
        if (outcome.retake()) {
            String transition = outcome.previousGrade() != null
                    ? outcome.previousGrade() + " → " + normalizedGrade
                    : normalizedGrade;
            actionMsg = "Retake recorded for " + course.getCode() + " (" + transition + ", " + normalizedSemester + "). Transcript updated.";
        } else {
            actionMsg = "Marked " + course.getCode() + " as completed (" + normalizedGrade + ", " + normalizedSemester + "). Transcript updated.";
        }

        return new PassCourseResult(
                enrolledCourses,
                enrolledCredits,
                completedCodes,
                updatedGpa,
                outcome.retake(),
                actionMsg
        );
    }

    /**
     * Marks all currently enrolled courses as completed/passed in one batch and advances
     * the student's currentSemester by 1 (up to 8).
     */
    @Transactional
    public CompleteSemesterResult completeAllEnrolledCourses(
            String studentId,
            Map<Long, String> gradesByCourseId,
            String semesterTaken) {

        Student student = studentRepository.findByStudentId(studentId)
                .orElseThrow(() -> new IllegalArgumentException("Student not found: " + studentId));

        if (student.getEnrolledCourses() == null || student.getEnrolledCourses().isEmpty()) {
            throw new IllegalArgumentException("You have no currently enrolled courses to complete.");
        }

        String normalizedSemester = TranscriptService.normalizeSemester(semesterTaken);
        if (normalizedSemester == null) {
            normalizedSemester = "Fall 2026";
        }

        List<Course> toComplete = new java.util.ArrayList<>(student.getEnrolledCourses());
        int count = 0;
        for (Course course : toComplete) {
            if (course == null || course.getId() == null) {
                continue;
            }
            String rawGrade = gradesByCourseId != null ? gradesByCourseId.get(course.getId()) : null;
            String normalizedGrade = (rawGrade != null && !rawGrade.isBlank())
                    ? TranscriptService.normalizeAndValidateGrade(rawGrade)
                    : "A";
            upsertCompletion(student, course, normalizedGrade, normalizedSemester);
            if (cartItemRepository.existsByStudent_StudentIdAndCourse_Id(studentId, course.getId())) {
                cartItemRepository.deleteByStudent_StudentIdAndCourse_Id(studentId, course.getId());
            }
            count++;
        }

        student.getEnrolledCourses().clear();
        Integer curSem = student.getCurrentSemester();
        if (curSem != null && curSem < 8) {
            student.setCurrentSemester(curSem + 1);
        }

        Double updatedGpa = recalculateStudentGpa(student);
        List<String> completedCodes = resolveCompletedCourseCodes(student).stream().sorted().toList();

        return new CompleteSemesterResult(
                List.of(),
                0,
                completedCodes,
                updatedGpa,
                student.getCurrentSemester(),
                "Completed " + count + " course(s) for " + normalizedSemester + "!"
        );
    }

    private RetakeOutcome upsertCompletion(
            Student student,
            Course course,
            String newGrade,
            String newSemester) {

        CourseCompletion.Id completionId = new CourseCompletion.Id(student.getId(), course.getId());
        CourseCompletion existing = courseCompletionRepository.findById(completionId).orElse(null);

        if (existing == null) {
            CourseCompletion created = new CourseCompletion(student.getId(), course, newGrade, newSemester);
            courseCompletionRepository.saveAndFlush(created);
            return new RetakeOutcome(false, null);
        }

        String previousGrade = existing.getLetterGrade();
        existing.setLetterGrade(newGrade);
        existing.setSemesterTaken(newSemester);
        courseCompletionRepository.saveAndFlush(existing);
        return new RetakeOutcome(true, previousGrade);
    }

    private record RetakeOutcome(boolean retake, String previousGrade) {
    }

    private Double recalculateStudentGpa(Student student) {
        List<CompletedCourseDto> completed = courseCompletionRepository.findForStudent(student.getId())
                .stream()
                .map(CompletedCourseDto::of)
                .toList();
        Double newGpa = cumulativeGpaService.calculate(completed);
        student.setGpa(newGpa != null ? newGpa : 0.0);
        studentRepository.saveAndFlush(student);
        return newGpa;
    }

    public record PassCourseResult(
            List<EnrolledCourseDto> enrolledCourses,
            int enrolledCredits,
            List<String> completedCourseCodes,
            Double gpa,
            boolean retake,
            String message
    ) {}

    public record CompleteSemesterResult(
            List<EnrolledCourseDto> enrolledCourses,
            int enrolledCredits,
            List<String> completedCourseCodes,
            Double gpa,
            Integer currentSemester,
            String message
    ) {}
}
