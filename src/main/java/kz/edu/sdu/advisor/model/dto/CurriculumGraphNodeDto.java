package kz.edu.sdu.advisor.model.dto;

/**
 * Node in the full 8-semester curriculum dependency graph.
 */
public record CurriculumGraphNodeDto(
        Long courseId,
        String code,
        String name,
        int credits,
        int semester,
        int difficulty,
        String courseType,
        String status,
        int unlockCount,
        boolean criticalPath
) {
}
