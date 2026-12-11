package kz.edu.sdu.advisor.model.dto;

import kz.edu.sdu.advisor.model.CourseCompletion;

import java.util.Locale;

public record CompletedCourseDto(String code, String name, Integer credits,
                                 String letterGrade, String semesterTaken) {
    public static CompletedCourseDto of(CourseCompletion completion) {
        return new CompletedCourseDto(completion.getCourse().getCode(), completion.getCourse().getName(),
                completion.getCourse().getCredits(), recorded(completion.getLetterGrade()),
                recorded(completion.getSemesterTaken()));
    }

    public String gradeTierClass() {
        return switch (normalizedGrade()) {
            case "A", "A-" -> "grade-tier-a";
            case "B+", "B", "B-" -> "grade-tier-b";
            case "C+", "C", "C-", "D+", "D" -> "grade-tier-c";
            case "F", "FX", "AW", "NP" -> "grade-tier-f";
            default -> "grade-tier-neutral";
        };
    }

    public String gradePointsLabel() {
        return switch (normalizedGrade()) {
            case "A" -> "4.00";
            case "A-" -> "3.67";
            case "B+" -> "3.33";
            case "B" -> "3.00";
            case "B-" -> "2.67";
            case "C+" -> "2.33";
            case "C" -> "2.00";
            case "C-" -> "1.67";
            case "D+" -> "1.33";
            case "D" -> "1.00";
            case "F", "FX", "AW" -> "0.00";
            case "P" -> "Pass";
            case "NP" -> "No Pass";
            case "IP" -> "In Prog";
            case "W" -> "Withdrawn";
            case "I" -> "Incomplete";
            default -> null;
        };
    }

    public String gradeTooltip() {
        return switch (normalizedGrade()) {
            case "A" -> "Excellent — 4.00 GPA points";
            case "A-" -> "Excellent — 3.67 GPA points";
            case "B+" -> "Good — 3.33 GPA points";
            case "B" -> "Good — 3.00 GPA points";
            case "B-" -> "Good — 2.67 GPA points";
            case "C+" -> "Satisfactory — 2.33 GPA points";
            case "C" -> "Satisfactory — 2.00 GPA points";
            case "C-" -> "Satisfactory — 1.67 GPA points";
            case "D+" -> "Passing (Low) — 1.33 GPA points";
            case "D" -> "Passing (Minimum) — 1.00 GPA points";
            case "F" -> "Fail — 0.00 GPA points (retake eligible)";
            case "FX" -> "Fail (Exam) — 0.00 GPA points (retake eligible)";
            case "AW" -> "Administrative Withdrawal — 0.00 GPA points";
            case "P" -> "Pass — excluded from GPA";
            case "NP" -> "No Pass — excluded from GPA";
            case "IP" -> "In Progress — excluded from GPA";
            case "W" -> "Withdrawn — excluded from GPA";
            case "I" -> "Incomplete — excluded from GPA";
            default -> "Grade not recorded";
        };
    }

    private String normalizedGrade() {
        return letterGrade == null ? "" : letterGrade.trim().toUpperCase(Locale.ROOT);
    }

    private static String recorded(String value) {
        return value == null || value.isBlank() ? "Not recorded" : value;
    }
}
