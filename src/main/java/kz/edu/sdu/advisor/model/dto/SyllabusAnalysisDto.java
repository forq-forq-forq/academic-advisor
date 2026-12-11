package kz.edu.sdu.advisor.model.dto;

import java.util.List;

/**
 * Structured AI + heuristic analysis of an uploaded course syllabus PDF (US-45).
 */
public record SyllabusAnalysisDto(
        String fileName,
        String courseTitle,
        int estimatedWeeklyHours,
        int estimatedDifficulty,
        int careerRelevanceScore,
        List<String> techStack,
        String workloadSummary,
        String careerFitSummary,
        String engineUsed,
        Long matchedCourseId,
        String matchedCourseCode
) {
    public SyllabusAnalysisDto(
            String fileName,
            String courseTitle,
            int estimatedWeeklyHours,
            int estimatedDifficulty,
            int careerRelevanceScore,
            List<String> techStack,
            String workloadSummary,
            String careerFitSummary,
            String engineUsed
    ) {
        this(fileName, courseTitle, estimatedWeeklyHours, estimatedDifficulty,
                careerRelevanceScore, techStack, workloadSummary, careerFitSummary,
                engineUsed, null, null);
    }
}
