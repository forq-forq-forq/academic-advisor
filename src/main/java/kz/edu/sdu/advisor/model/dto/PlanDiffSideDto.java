package kz.edu.sdu.advisor.model.dto;

import java.util.List;

/**
 * One side of a side-by-side plan draft comparison.
 */
public record PlanDiffSideDto(
        Long id,
        String name,
        String pacingStrategy,
        int totalCredits,
        int cartCredits,
        double avgDifficulty,
        double estimatedWeeklyHours,
        int year4Credits,
        List<String> cartCodes
) {
}
