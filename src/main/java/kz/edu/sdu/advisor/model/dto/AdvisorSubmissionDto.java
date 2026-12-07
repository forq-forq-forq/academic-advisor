package kz.edu.sdu.advisor.model.dto;

import java.time.LocalDateTime;

/**
 * Student draft submitted for faculty advisor review (US-47, US-48).
 */
public record AdvisorSubmissionDto(
        Long draftId,
        String draftName,
        String studentId,
        String studentName,
        String majorName,
        String formattedGpa,
        String pacingStrategy,
        int totalCredits,
        int cartCredits,
        String cartCodesSummary,
        String approvalStatus,
        String advisorComment,
        String reviewedBy,
        LocalDateTime submittedAt,
        LocalDateTime reviewedAt
) {
}
