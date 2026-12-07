package kz.edu.sdu.advisor.model.dto;

import java.util.List;

/**
 * Side-by-side comparison metrics and course diff between two saved plan drafts.
 */
public record PlanDiffDto(
        PlanDiffSideDto left,
        PlanDiffSideDto right,
        List<String> sharedCodes,
        List<String> onlyInLeft,
        List<String> onlyInRight,
        String recommendation
) {
}
