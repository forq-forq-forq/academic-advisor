package kz.edu.sdu.advisor.model.dto;

import java.util.List;

/**
 * Full degree curriculum prerequisite DAG payload.
 */
public record CurriculumGraphDto(
        List<CurriculumGraphNodeDto> nodes,
        List<PrerequisiteGraphEdgeDto> edges,
        List<String> criticalPathCodes,
        int totalCourses
) {
}
