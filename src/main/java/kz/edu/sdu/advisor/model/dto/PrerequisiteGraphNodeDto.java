package kz.edu.sdu.advisor.model.dto;

/**
 * Node in the interactive prerequisite DAG shown in the Course Detail modal.
 */
public record PrerequisiteGraphNodeDto(
        Long courseId,
        String code,
        String name,
        int credits,
        int difficulty,
        String status,
        int layer
) {
}
