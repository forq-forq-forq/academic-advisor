package kz.edu.sdu.advisor.model.dto;

import java.util.List;

/**
 * Aggregate result mapping skills extracted from a job description to SDU courses (US-46).
 */
public record JobMatchResultDto(
        List<String> extractedSkills,
        List<JobMatchedCourseDto> matchedCourses,
        String summary,
        String engineUsed
) {
}
