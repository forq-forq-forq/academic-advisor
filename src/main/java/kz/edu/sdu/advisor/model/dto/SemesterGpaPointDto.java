package kz.edu.sdu.advisor.model.dto;

/**
 * Represents one semester data point in the student's GPA trend chart.
 */
public record SemesterGpaPointDto(
        String semester,
        double semesterGpa,
        double cumulativeGpa,
        int credits,
        boolean projected
) {
}
