package kz.edu.sdu.advisor.model.dto;

public record CurriculumGapCourseDto(
        Long courseId,
        String code,
        String name,
        int credits,
        int recommendedSemester,
        String season,
        int suggestedFutureSemester
) {
}
