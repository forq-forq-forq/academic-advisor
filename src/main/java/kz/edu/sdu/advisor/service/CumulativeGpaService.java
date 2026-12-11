package kz.edu.sdu.advisor.service;

import kz.edu.sdu.advisor.model.dto.CompletedCourseDto;
import kz.edu.sdu.advisor.model.dto.SemesterGpaPointDto;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Calculates GPA from the same current completion records displayed by US-29. */
@Service
public class CumulativeGpaService {

    // SDU Student Handbook 2026-2027, p. 28. See docs/US-31.md for sources.
    // Hundredths preserve the published decimal points exactly; FX and AW are zero.
    private static final Map<String, Integer> POINTS = Map.ofEntries(
            Map.entry("A", 400), Map.entry("A-", 367),
            Map.entry("B+", 333), Map.entry("B", 300), Map.entry("B-", 267),
            Map.entry("C+", 233), Map.entry("C", 200), Map.entry("C-", 167),
            Map.entry("D+", 133), Map.entry("D", 100),
            Map.entry("F", 0), Map.entry("FX", 0), Map.entry("AW", 0));

    /** Returns hundredth-based SDU GPA points for a letter grade, or null for non-GPA grades (P, NP, IP, W, I). */
    public Integer gradePoints(String letterGrade) {
        if (letterGrade == null) {
            return null;
        }
        return POINTS.get(letterGrade.trim().toUpperCase(Locale.ROOT));
    }

    /** Returns null when no eligible graded credits exist, rather than a misleading 0.00. */
    public Double calculate(List<CompletedCourseDto> completedCourses) {
        if (completedCourses == null || completedCourses.isEmpty()) {
            return null;
        }
        BigDecimal qualityPoints = BigDecimal.ZERO;
        BigDecimal gradedCredits = BigDecimal.ZERO;

        for (CompletedCourseDto course : completedCourses) {
            if (course == null || course.credits() == null || course.credits() <= 0
                    || course.letterGrade() == null) {
                continue;
            }
            Integer points = POINTS.get(course.letterGrade().trim().toUpperCase(Locale.ROOT));
            // Includes the policy's non-GPA codes, missing metadata and unsupported input.
            if (points == null) {
                continue;
            }
            BigDecimal credits = BigDecimal.valueOf(course.credits());
            qualityPoints = qualityPoints.add(BigDecimal.valueOf(points, 2).multiply(credits));
            gradedCredits = gradedCredits.add(credits);
        }

        return gradedCredits.signum() == 0 ? null
                : qualityPoints.divide(gradedCredits, 2, RoundingMode.HALF_UP).doubleValue();
    }

    private static final Pattern YEAR_PATTERN = Pattern.compile("(\\d{4})");

    /**
     * Groups graded completions by semesterTaken in chronological order and computes
     * both term GPA and running cumulative GPA for trend visualization.
     */
    public List<SemesterGpaPointDto> calculateSemesterTrend(List<CompletedCourseDto> completedCourses) {
        if (completedCourses == null || completedCourses.isEmpty()) {
            return List.of();
        }

        Map<String, List<CompletedCourseDto>> bySemester = new LinkedHashMap<>();
        for (CompletedCourseDto course : completedCourses) {
            if (course == null || course.credits() == null || course.credits() <= 0 || course.letterGrade() == null) {
                continue;
            }
            Integer points = POINTS.get(course.letterGrade().trim().toUpperCase(Locale.ROOT));
            if (points == null) {
                continue;
            }
            String sem = course.semesterTaken() != null ? course.semesterTaken().trim() : "";
            if (sem.isEmpty() || "Not recorded".equalsIgnoreCase(sem)) {
                continue;
            }
            bySemester.computeIfAbsent(sem, k -> new ArrayList<>()).add(course);
        }

        if (bySemester.isEmpty()) {
            return List.of();
        }

        List<String> orderedSemesters = bySemester.keySet().stream()
                .sorted(Comparator.comparingInt(CumulativeGpaService::semesterSortKey)
                        .thenComparing(String::compareToIgnoreCase))
                .toList();

        List<SemesterGpaPointDto> points = new ArrayList<>();
        BigDecimal runningQualityPoints = BigDecimal.ZERO;
        BigDecimal runningCredits = BigDecimal.ZERO;

        for (String sem : orderedSemesters) {
            BigDecimal termQualityPoints = BigDecimal.ZERO;
            BigDecimal termCredits = BigDecimal.ZERO;
            for (CompletedCourseDto course : bySemester.get(sem)) {
                Integer pts = POINTS.get(course.letterGrade().trim().toUpperCase(Locale.ROOT));
                if (pts == null) {
                    continue;
                }
                BigDecimal cr = BigDecimal.valueOf(course.credits());
                BigDecimal qp = BigDecimal.valueOf(pts, 2).multiply(cr);
                termQualityPoints = termQualityPoints.add(qp);
                termCredits = termCredits.add(cr);
            }
            if (termCredits.signum() == 0) {
                continue;
            }
            runningQualityPoints = runningQualityPoints.add(termQualityPoints);
            runningCredits = runningCredits.add(termCredits);

            double termGpa = termQualityPoints.divide(termCredits, 2, RoundingMode.HALF_UP).doubleValue();
            double cumGpa = runningQualityPoints.divide(runningCredits, 2, RoundingMode.HALF_UP).doubleValue();
            points.add(new SemesterGpaPointDto(sem, termGpa, cumGpa, termCredits.intValue(), false));
        }

        return points;
    }

    private static int semesterSortKey(String semester) {
        String lower = semester.toLowerCase(Locale.ROOT);
        Matcher m = YEAR_PATTERN.matcher(lower);
        int year = m.find() ? Integer.parseInt(m.group(1)) : 9999;
        int termOrder = 9;
        if (lower.contains("spring")) {
            termOrder = 1;
        } else if (lower.contains("summer")) {
            termOrder = 2;
        } else if (lower.contains("fall") || lower.contains("autumn")) {
            termOrder = 3;
        }
        return year * 10 + termOrder;
    }
}

