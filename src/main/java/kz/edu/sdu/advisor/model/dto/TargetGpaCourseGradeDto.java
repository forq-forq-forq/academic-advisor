package kz.edu.sdu.advisor.model.dto;

/**
 * Per-course minimum letter grade suggestion for reaching a target GPA (US-28).
 */
public record TargetGpaCourseGradeDto(
        Long courseId,
        String code,
        String name,
        int credits,
        String recommendedGrade,
        double gradePoints
) {
}
