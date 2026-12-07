package kz.edu.sdu.advisor.model.dto;

import java.util.List;

/**
 * Reverse GPA calculation result showing minimum grades needed to achieve a target cumulative GPA (US-28).
 */
public record TargetGpaPlanDto(
        double targetGpa,
        Double currentGpa,
        int completedCredits,
        int simulatedCredits,
        double requiredSemesterGpa,
        boolean achievableThisSemester,
        String minimumUniformGrade,
        String summaryMessage,
        List<TargetGpaCourseGradeDto> coursePlan
) {
}
