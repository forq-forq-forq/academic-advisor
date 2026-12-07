package kz.edu.sdu.advisor.model.dto;

/**
 * Classifies an upcoming course by difficulty/failure-risk and estimates weekly effort (US-27).
 */
public record CourseRiskInsightDto(
        Long courseId,
        String code,
        String name,
        int credits,
        int difficulty,
        String riskTier,
        String riskLabel,
        double estimatedWeeklyHours,
        String advice
) {
}
