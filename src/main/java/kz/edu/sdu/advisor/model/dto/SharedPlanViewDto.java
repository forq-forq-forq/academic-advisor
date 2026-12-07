package kz.edu.sdu.advisor.model.dto;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Public read-only view of a shared academic plan draft (US-24).
 */
public record SharedPlanViewDto(
        String shareToken,
        String draftName,
        String studentName,
        String majorName,
        Integer catalogYear,
        String pacingStrategy,
        int totalCredits,
        int cartCredits,
        double avgDifficulty,
        double estimatedWeeklyHours,
        String approvalStatus,
        List<SharedPlanCourseDto> cartCourses,
        Map<Integer, List<SharedPlanCourseDto>> roadmapBySemester,
        LocalDateTime updatedAt
) {
}
