package kz.edu.sdu.advisor.service;

import kz.edu.sdu.advisor.model.Course;
import kz.edu.sdu.advisor.model.CourseCompletion;
import kz.edu.sdu.advisor.model.Student;
import kz.edu.sdu.advisor.model.dto.CompletedCourseDto;
import kz.edu.sdu.advisor.repository.CartItemRepository;
import kz.edu.sdu.advisor.repository.CourseCompletionRepository;
import kz.edu.sdu.advisor.repository.CourseRepository;
import kz.edu.sdu.advisor.repository.StudentAccountRepository;
import kz.edu.sdu.advisor.repository.StudentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Manages student transcript records (completed courses, letter grades, and semesters taken)
 * for manual transcript entry and updates (US-30).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TranscriptService {

    public static final List<String> SUPPORTED_GRADES = List.of(
            "A", "A-", "B+", "B", "B-", "C+", "C", "C-", "D+", "D", "F", "FX", "AW", "P", "NP", "W", "I", "IP"
    );

    private static final Set<String> VALID_GRADE_SET = Set.copyOf(SUPPORTED_GRADES);

    private final CourseCompletionRepository courseCompletionRepository;
    private final StudentRepository studentRepository;
    private final StudentAccountRepository studentAccountRepository;
    private final CourseRepository courseRepository;
    private final CartItemRepository cartItemRepository;
    private final CumulativeGpaService cumulativeGpaService;

    @Transactional(readOnly = true)
    public List<CompletedCourseDto> getCompletedCourses(Long studentDbId) {
        return courseCompletionRepository.findForStudent(studentDbId)
                .stream()
                .map(CompletedCourseDto::of)
                .toList();
    }

    @Transactional
    public CompletedCourseDto saveCompletion(String studentId, Long courseId, String letterGrade, String semesterTaken) {
        Student student = studentRepository.findByStudentId(studentId)
                .orElseThrow(() -> new IllegalArgumentException("Student not found: " + studentId));

        Course course = courseRepository.findById(courseId)
                .orElseThrow(() -> new IllegalArgumentException("Course not found: " + courseId));

        String normalizedGrade = normalizeAndValidateGrade(letterGrade);
        String normalizedSemester = normalizeSemester(semesterTaken);

        CourseCompletion.Id completionId = new CourseCompletion.Id(student.getId(), course.getId());
        CourseCompletion completion = courseCompletionRepository.findById(completionId)
                .orElseGet(() -> new CourseCompletion(student.getId(), course, normalizedGrade, normalizedSemester));

        completion.setLetterGrade(normalizedGrade);
        completion.setSemesterTaken(normalizedSemester);
        courseCompletionRepository.saveAndFlush(completion);

        // If the course was in the student's cart, remove it since it is now completed
        if (cartItemRepository.existsByStudent_StudentIdAndCourse_Id(studentId, courseId)) {
            cartItemRepository.deleteByStudent_StudentIdAndCourse_Id(studentId, courseId);
        }

        recalculateStudentGpa(student);

        log.info("Saved transcript record for student {}: course={}, grade={}, semester={}",
                studentId, course.getCode(), normalizedGrade, normalizedSemester);

        return CompletedCourseDto.of(completion);
    }

    @Transactional
    public void removeCompletion(String studentId, Long courseId) {
        Student student = studentRepository.findByStudentId(studentId)
                .orElseThrow(() -> new IllegalArgumentException("Student not found: " + studentId));

        CourseCompletion.Id completionId = new CourseCompletion.Id(student.getId(), courseId);
        if (courseCompletionRepository.existsById(completionId)) {
            courseCompletionRepository.deleteById(completionId);
            courseCompletionRepository.flush();
            recalculateStudentGpa(student);
            log.info("Removed course ID {} from transcript for student {}", courseId, studentId);
        }
    }

    private void recalculateStudentGpa(Student student) {
        List<CompletedCourseDto> completed = getCompletedCourses(student.getId());
        Double newGpa = cumulativeGpaService.calculate(completed);
        student.setGpa(newGpa != null ? newGpa : 0.0);
        studentRepository.save(student);
    }

    @Transactional
    public Student updateAcademicProfile(String studentId, Integer currentSemester, String careerGoal) {
        return updateAcademicProfile(studentId, currentSemester, careerGoal, null);
    }

    @Transactional
    public Student updateAcademicProfile(String studentId, Integer currentSemester, String careerGoal, String pacingStrategy) {
        Student student = studentRepository.findByStudentId(studentId)
                .orElseThrow(() -> new IllegalArgumentException("Student not found: " + studentId));

        if (currentSemester != null && currentSemester >= 1 && currentSemester <= 8) {
            student.setCurrentSemester(currentSemester);
        }
        if (careerGoal != null) {
            String trimmed = careerGoal.trim();
            String normalizedGoal = trimmed.isEmpty() ? null : (trimmed.length() > 255 ? trimmed.substring(0, 255) : trimmed);
            student.setCareerGoal(normalizedGoal);
            if (student.getAccount() != null) {
                student.getAccount().setCareerGoal(normalizedGoal);
                studentAccountRepository.save(student.getAccount());
            } else {
                studentAccountRepository.findByStudentId(studentId).ifPresent(account -> {
                    account.setCareerGoal(normalizedGoal);
                    studentAccountRepository.save(account);
                });
            }
        }
        if (StringUtils.hasText(pacingStrategy)) {
            String upper = pacingStrategy.trim().toUpperCase(Locale.ROOT).replace('-', '_');
            if ("BALANCED".equals(upper) || "FAST_TRACK".equals(upper)) {
                student.setPacingStrategy(upper);
            }
        }
        return studentRepository.save(student);
    }

    @Transactional
    public Student updateTelegramPreferences(String studentId, String telegramHandle, boolean enabled) {
        Student student = studentRepository.findByStudentId(studentId)
                .orElseThrow(() -> new IllegalArgumentException("Student not found: " + studentId));

        String normalized = null;
        if (StringUtils.hasText(telegramHandle)) {
            normalized = telegramHandle.trim();
            if (!normalized.startsWith("@")) {
                normalized = "@" + normalized;
            }
            if (!normalized.matches("^@[A-Za-z0-9_]{3,60}$")) {
                throw new IllegalArgumentException("Telegram handle must be 3-60 letters, digits, or underscores.");
            }
        }
        if (enabled && normalized == null) {
            throw new IllegalArgumentException("Enter a Telegram @username before enabling Telegram alerts.");
        }
        student.setTelegramHandle(normalized);
        student.setTelegramNotificationsEnabled(enabled);
        return studentRepository.save(student);
    }

    public static String normalizeAndValidateGrade(String letterGrade) {
        if (!StringUtils.hasText(letterGrade)) {
            throw new IllegalArgumentException("Letter grade is required.");
        }
        String normalized = letterGrade.trim().toUpperCase(Locale.ROOT);
        if (!VALID_GRADE_SET.contains(normalized)) {
            throw new IllegalArgumentException("Unsupported letter grade: " + letterGrade);
        }
        return normalized;
    }

    public static String normalizeSemester(String semesterTaken) {
        if (!StringUtils.hasText(semesterTaken)) {
            return null;
        }
        String trimmed = semesterTaken.trim();
        return trimmed.length() > 50 ? trimmed.substring(0, 50) : trimmed;
    }
}

