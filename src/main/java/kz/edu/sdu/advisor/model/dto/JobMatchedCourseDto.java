package kz.edu.sdu.advisor.model.dto;

import java.util.List;

/**
 * Ranked elective/catalog course matched against a pasted job listing (US-46).
 */
public record JobMatchedCourseDto(
        Long courseId,
        String code,
        String name,
        int credits,
        int difficulty,
        int relevanceScore,
        List<String> matchedSkills,
        boolean completed,
        boolean prerequisitesMet,
        boolean inCart,
        String reason
) {
}
