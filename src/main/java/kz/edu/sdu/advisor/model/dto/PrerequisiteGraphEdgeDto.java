package kz.edu.sdu.advisor.model.dto;

/**
 * Directed edge in the interactive prerequisite DAG (from prerequisite to dependent course).
 */
public record PrerequisiteGraphEdgeDto(
        String fromCode,
        String toCode
) {
}
