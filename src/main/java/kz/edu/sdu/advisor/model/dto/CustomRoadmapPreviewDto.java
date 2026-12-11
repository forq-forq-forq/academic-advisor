package kz.edu.sdu.advisor.model.dto;

import java.util.List;
import java.util.Map;

public record CustomRoadmapPreviewDto(
        String title,
        String goal,
        String rationale,
        int movedCourseCount,
        int totalCredits,
        int seasonConflictCount,
        int prerequisiteConflictCount,
        List<SemesterPreview> semesters,
        Map<Long, Integer> placementsByCourseId
) {
    public record SemesterPreview(
            int semester,
            String season,
            int credits,
            List<String> courseCodes,
            List<String> movedInCodes
    ) {
    }
}
