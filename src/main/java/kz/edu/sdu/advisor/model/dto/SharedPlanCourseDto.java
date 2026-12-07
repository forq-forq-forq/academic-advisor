package kz.edu.sdu.advisor.model.dto;

/**
 * Course entry rendered inside a read-only shared plan (US-24).
 */
public record SharedPlanCourseDto(
        String code,
        String name,
        int credits,
        int difficulty,
        String season
) {
}
