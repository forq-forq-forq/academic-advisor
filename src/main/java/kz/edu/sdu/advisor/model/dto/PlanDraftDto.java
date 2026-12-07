package kz.edu.sdu.advisor.model.dto;

import java.time.LocalDateTime;

/**
 * Summary representation of a saved named academic plan draft with sharing & advisor workflow metadata (US-22, US-24, US-47, US-48).
 */
public record PlanDraftDto(
        Long id,
        String name,
        String pacingStrategy,
        int totalCredits,
        int cartCredits,
        int cartCourseCount,
        int roadmapCourseCount,
        String cartCodesSummary,
        LocalDateTime updatedAt,
        String shareToken,
        String approvalStatus,
        String advisorComment,
        String reviewedBy,
        LocalDateTime submittedAt,
        LocalDateTime reviewedAt
) {
}
