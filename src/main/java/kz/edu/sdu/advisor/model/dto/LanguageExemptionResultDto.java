package kz.edu.sdu.advisor.model.dto;

import java.util.List;

/**
 * Result of validating an IELTS/Duolingo/TOEFL score and exempting language courses (US-33).
 */
public record LanguageExemptionResultDto(
        String certificateLabel,
        List<String> exemptedCourses,
        int freedCredits,
        String summary
) {
}
