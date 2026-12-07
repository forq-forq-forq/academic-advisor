package kz.edu.sdu.advisor.model.dto;

import java.util.List;

/**
 * Result of parsing and importing a PDF transcript into the student's academic record (US-32).
 */
public record TranscriptImportResultDto(
        int importedCount,
        int enrolledCount,
        int withdrawnCount,
        int createdCoursesCount,
        int totalEarnedCredits,
        int enrolledCredits,
        Integer detectedSemester,
        int skippedCount,
        List<String> importedCourses,
        List<String> enrolledCourses,
        Double newCumulativeGpa,
        String engineUsed,
        String summary
) {
}
