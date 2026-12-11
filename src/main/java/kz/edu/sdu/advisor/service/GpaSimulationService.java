package kz.edu.sdu.advisor.service;

import kz.edu.sdu.advisor.model.Course;
import kz.edu.sdu.advisor.model.Student;
import kz.edu.sdu.advisor.model.dto.CartDto;
import kz.edu.sdu.advisor.model.dto.CartItemDto;
import kz.edu.sdu.advisor.model.dto.CompletedCourseDto;
import kz.edu.sdu.advisor.model.dto.CourseRiskInsightDto;
import kz.edu.sdu.advisor.model.dto.GpaSimulationItemDto;
import kz.edu.sdu.advisor.model.dto.GpaSimulationResultDto;
import kz.edu.sdu.advisor.model.dto.SemesterGpaPointDto;
import kz.edu.sdu.advisor.model.dto.TargetGpaCourseGradeDto;
import kz.edu.sdu.advisor.model.dto.TargetGpaPlanDto;
import kz.edu.sdu.advisor.repository.CourseCompletionRepository;
import kz.edu.sdu.advisor.repository.CourseRepository;
import kz.edu.sdu.advisor.repository.StudentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Simulates projected semester and cumulative GPA based on expected letter grades
 * for courses in the student's Semester Cart or currently enrolled courses (US-25).
 */
@Service
@RequiredArgsConstructor
public class GpaSimulationService {

    public static final String DEFAULT_EXPECTED_GRADE = "B+";
    public static final double SCHOLARSHIP_GPA_THRESHOLD = 3.00;
    public static final double PROBATION_GPA_THRESHOLD = 2.00;

    public static final List<String> GPA_LETTER_GRADES = List.of(
            "A", "A-", "B+", "B", "B-", "C+", "C", "C-", "D+", "D", "F", "FX", "AW"
    );

    // SDU Student Handbook 2026-2027 grade point scale (scaled by 100 for exact arithmetic)
    private static final Map<String, Integer> GRADE_POINTS_X100 = Map.ofEntries(
            Map.entry("A", 400), Map.entry("A-", 367),
            Map.entry("B+", 333), Map.entry("B", 300), Map.entry("B-", 267),
            Map.entry("C+", 233), Map.entry("C", 200), Map.entry("C-", 167),
            Map.entry("D+", 133), Map.entry("D", 100),
            Map.entry("F", 0), Map.entry("FX", 0), Map.entry("AW", 0)
    );

    private final StudentRepository studentRepository;
    private final CourseCompletionRepository courseCompletionRepository;
    private final CourseRepository courseRepository;
    private final CartService cartService;
    private final CumulativeGpaService cumulativeGpaService;

    @Transactional(readOnly = true)
    public GpaSimulationResultDto simulate(String studentId, Map<String, String> gradesByCourseKey) {
        Student student = studentRepository.findByStudentId(studentId)
                .orElseThrow(() -> new IllegalArgumentException("Student not found: " + studentId));

        List<CompletedCourseDto> completedCourses = courseCompletionRepository.findForStudent(student.getId())
                .stream()
                .map(CompletedCourseDto::of)
                .toList();

        BaselineTotals baseline = computeBaseline(student, completedCourses);
        List<SimulatedTarget> targets = resolveSimulationTargets(student);

        Map<String, String> safeGrades = gradesByCourseKey != null ? gradesByCourseKey : Map.of();
        List<GpaSimulationItemDto> items = new ArrayList<>();
        BigDecimal semesterQualityPoints = BigDecimal.ZERO;
        int simulatedCredits = 0;

        for (SimulatedTarget target : targets) {
            String rawGrade = lookupExpectedGrade(safeGrades, target.courseId(), target.code());
            String grade = normalizeAndValidateGpaGrade(rawGrade);
            int pointsX100 = GRADE_POINTS_X100.get(grade);
            double gradePoints = BigDecimal.valueOf(pointsX100, 2).doubleValue();

            if (target.credits() > 0) {
                semesterQualityPoints = semesterQualityPoints.add(
                        BigDecimal.valueOf(pointsX100, 2).multiply(BigDecimal.valueOf(target.credits())));
                simulatedCredits += target.credits();
            }

            items.add(new GpaSimulationItemDto(
                    target.courseId(),
                    target.code(),
                    target.name(),
                    target.credits(),
                    grade,
                    gradePoints,
                    target.source()
            ));
        }

        Double semesterGpa = simulatedCredits > 0
                ? semesterQualityPoints.divide(BigDecimal.valueOf(simulatedCredits), 2, RoundingMode.HALF_UP).doubleValue()
                : null;

        int totalCredits = baseline.gradedCredits() + simulatedCredits;
        Double projectedCumulativeGpa;
        if (totalCredits > 0) {
            BigDecimal totalQualityPoints = baseline.qualityPoints().add(semesterQualityPoints);
            projectedCumulativeGpa = totalQualityPoints
                    .divide(BigDecimal.valueOf(totalCredits), 2, RoundingMode.HALF_UP)
                    .doubleValue();
        } else {
            projectedCumulativeGpa = baseline.currentGpa();
        }

        double delta = (baseline.currentGpa() != null && projectedCumulativeGpa != null)
                ? BigDecimal.valueOf(projectedCumulativeGpa - baseline.currentGpa())
                        .setScale(2, RoundingMode.HALF_UP)
                        .doubleValue()
                : 0.0;

        String formattedCurrent = formatGpa(baseline.currentGpa());
        String formattedSemester = formatGpa(semesterGpa);
        String formattedProjected = formatGpa(projectedCumulativeGpa);
        String formattedDelta = (delta > 0 ? "+" : "") + String.format(Locale.US, "%.2f", delta);
        String standingLabel = resolveStandingLabel(projectedCumulativeGpa);

        boolean hasFailingGrade = items.stream()
                .anyMatch(item -> "F".equals(item.expectedGrade())
                        || "FX".equals(item.expectedGrade())
                        || "AW".equals(item.expectedGrade()));
        boolean gpaBelowScholarship = projectedCumulativeGpa != null
                && projectedCumulativeGpa < SCHOLARSHIP_GPA_THRESHOLD;
        boolean belowScholarshipThreshold = gpaBelowScholarship || hasFailingGrade;
        boolean academicProbationRisk = projectedCumulativeGpa != null
                && projectedCumulativeGpa < PROBATION_GPA_THRESHOLD;

        String riskLevel = academicProbationRisk
                ? "PROBATION_DANGER"
                : (belowScholarshipThreshold ? "SCHOLARSHIP_WARNING" : "SAFE");

        String scholarshipWarningMessage = null;
        if (gpaBelowScholarship && hasFailingGrade) {
            scholarshipWarningMessage = "Scholarship Risk: Projected cumulative GPA (" + formattedProjected
                    + ") drops below the 3.00 threshold and includes a failing grade (F/FX/AW).";
        } else if (gpaBelowScholarship) {
            scholarshipWarningMessage = "Scholarship Risk: Projected cumulative GPA (" + formattedProjected
                    + ") drops below the 3.00 state scholarship threshold.";
        } else if (hasFailingGrade) {
            scholarshipWarningMessage = "Scholarship Risk: A failing grade (F/FX/AW) disqualifies state scholarship retention even if GPA is 3.00 or higher.";
        }

        String probationWarningMessage = academicProbationRisk
                ? "Academic Probation Alert: Projected cumulative GPA (" + formattedProjected
                        + ") falls below 2.00, which triggers academic probation standing."
                : null;

        List<SemesterGpaPointDto> trend = new ArrayList<>(cumulativeGpaService.calculateSemesterTrend(completedCourses));
        if (simulatedCredits > 0 && semesterGpa != null && projectedCumulativeGpa != null) {
            trend.add(new SemesterGpaPointDto("Simulated", semesterGpa, projectedCumulativeGpa, simulatedCredits, true));
        }

        return new GpaSimulationResultDto(
                baseline.currentGpa(),
                formattedCurrent,
                baseline.gradedCredits(),
                semesterGpa,
                formattedSemester,
                simulatedCredits,
                projectedCumulativeGpa,
                formattedProjected,
                delta,
                formattedDelta,
                standingLabel,
                belowScholarshipThreshold,
                hasFailingGrade,
                academicProbationRisk,
                riskLevel,
                scholarshipWarningMessage,
                probationWarningMessage,
                items,
                trend
        );
    }

    private BaselineTotals computeBaseline(Student student, List<CompletedCourseDto> completedCourses) {
        BigDecimal qualityPoints = BigDecimal.ZERO;
        int gradedCredits = 0;

        for (CompletedCourseDto c : completedCourses) {
            if (c == null || c.credits() == null || c.credits() <= 0 || c.letterGrade() == null) {
                continue;
            }
            Integer pts = GRADE_POINTS_X100.get(c.letterGrade().trim().toUpperCase(Locale.ROOT));
            if (pts == null) {
                continue;
            }
            qualityPoints = qualityPoints.add(BigDecimal.valueOf(pts, 2).multiply(BigDecimal.valueOf(c.credits())));
            gradedCredits += c.credits();
        }

        if (gradedCredits > 0) {
            double gpa = qualityPoints.divide(BigDecimal.valueOf(gradedCredits), 2, RoundingMode.HALF_UP).doubleValue();
            return new BaselineTotals(gpa, gradedCredits, qualityPoints);
        }

        if (student.getGpa() != null && student.getCompletedCredits() > 0) {
            int credits = student.getCompletedCredits();
            BigDecimal qp = BigDecimal.valueOf(student.getGpa()).multiply(BigDecimal.valueOf(credits));
            return new BaselineTotals(student.getGpa(), credits, qp);
        }

        return new BaselineTotals(null, 0, BigDecimal.ZERO);
    }

    private List<SimulatedTarget> resolveSimulationTargets(Student student) {
        CartDto cart = cartService.getCart(student.getStudentId());
        if (cart.items() != null && !cart.items().isEmpty()) {
            return cart.items().stream()
                    .map(item -> new SimulatedTarget(
                            item.courseId(),
                            item.code(),
                            item.name(),
                            item.credits(),
                            "CART"))
                    .toList();
        }
        if (student.getEnrolledCourses() != null && !student.getEnrolledCourses().isEmpty()) {
            return student.getEnrolledCourses().stream()
                    .filter(Objects::nonNull)
                    .sorted(Comparator.comparing(Course::getCode))
                    .map(c -> new SimulatedTarget(
                            c.getId(),
                            c.getCode(),
                            c.getName(),
                            c.getCredits() != null ? c.getCredits() : 0,
                            "ENROLLED"))
                    .toList();
        }
        return List.of();
    }

    private String lookupExpectedGrade(Map<String, String> map, Long courseId, String code) {
        Map<String, String> candidateLookup = new LinkedHashMap<>(map);
        String[] keys = new String[]{
                "grade_" + courseId,
                String.valueOf(courseId),
                "grade_" + code,
                code
        };
        for (String key : keys) {
            String value = candidateLookup.get(key);
            if (StringUtils.hasText(value)) {
                return value;
            }
        }
        return DEFAULT_EXPECTED_GRADE;
    }

    private String normalizeAndValidateGpaGrade(String rawGrade) {
        if (!StringUtils.hasText(rawGrade)) {
            return DEFAULT_EXPECTED_GRADE;
        }
        String normalized = rawGrade.trim().toUpperCase(Locale.ROOT);
        if (!GRADE_POINTS_X100.containsKey(normalized)) {
            throw new IllegalArgumentException("Unsupported GPA letter grade: " + rawGrade);
        }
        return normalized;
    }

    private String formatGpa(Double gpa) {
        return gpa != null ? String.format(Locale.US, "%.2f", gpa) : "N/A";
    }

    private String resolveStandingLabel(Double gpa) {
        if (gpa == null) {
            return "Not Available";
        }
        if (gpa >= 3.50) {
            return "Honor Standing";
        }
        if (gpa >= 2.67) {
            return "Good Standing";
        }
        if (gpa >= 2.00) {
            return "Satisfactory";
        }
        return "Academic Probation Risk";
    }

    @Transactional(readOnly = true)
    public TargetGpaPlanDto calculateTargetGpaPlan(String studentId, double targetGpa) {
        if (Double.isNaN(targetGpa) || targetGpa < 0.0 || targetGpa > 4.0) {
            throw new IllegalArgumentException("Target GPA must be between 0.00 and 4.00.");
        }
        Student student = studentRepository.findByStudentId(studentId)
                .orElseThrow(() -> new IllegalArgumentException("Student not found: " + studentId));

        List<CompletedCourseDto> completedCourses = courseCompletionRepository.findForStudent(student.getId())
                .stream()
                .map(CompletedCourseDto::of)
                .toList();
        BaselineTotals baseline = computeBaseline(student, completedCourses);
        List<SimulatedTarget> targets = resolveSimulationTargets(student);

        int simulatedCredits = targets.stream().mapToInt(SimulatedTarget::credits).sum();
        if (simulatedCredits == 0 || targets.isEmpty()) {
            return new TargetGpaPlanDto(
                    round2(targetGpa),
                    baseline.currentGpa(),
                    baseline.gradedCredits(),
                    0,
                    0.0,
                    false,
                    "N/A",
                    "Add courses to your Semester Cart or enroll in courses to calculate a grade path.",
                    List.of()
            );
        }

        BigDecimal totalTargetPoints = BigDecimal.valueOf(targetGpa)
                .multiply(BigDecimal.valueOf(baseline.gradedCredits() + simulatedCredits));
        BigDecimal neededSemesterPoints = totalTargetPoints.subtract(baseline.qualityPoints());
        BigDecimal requiredSemGpaBd = neededSemesterPoints
                .divide(BigDecimal.valueOf(simulatedCredits), 2, RoundingMode.CEILING);
        double requiredSemesterGpa = Math.max(0.0, requiredSemGpaBd.doubleValue());
        boolean achievable = requiredSemesterGpa <= 4.00;

        List<String> ascendingGrades = List.of(
                "D", "D+", "C-", "C", "C+", "B-", "B", "B+", "A-", "A"
        );
        String minUniform = "A";
        if (requiredSemesterGpa <= 0.0) {
            minUniform = "D";
        } else {
            for (String g : ascendingGrades) {
                double gp = BigDecimal.valueOf(GRADE_POINTS_X100.get(g), 2).doubleValue();
                if (gp >= requiredSemesterGpa) {
                    minUniform = g;
                    break;
                }
            }
        }

        // Build per-course plan: start with D if already met, or greedy upgrade from minUniform-level downward/upward
        Map<Long, String> assigned = new LinkedHashMap<>();
        String initial = requiredSemesterGpa <= 1.0 ? "D" : "C";
        for (SimulatedTarget t : targets) {
            assigned.put(t.courseId(), initial);
        }

        if (achievable) {
            // Greedy step-up prioritizing easier/higher-credit courses first so GPA reaches target efficiently
            List<SimulatedTarget> ordered = new ArrayList<>(targets);
            Map<Long, Integer> diffs = loadDifficulties(ordered);
            ordered.sort(Comparator
                    .comparingInt((SimulatedTarget t) -> diffs.getOrDefault(t.courseId(), 3))
                    .thenComparing(Comparator.comparingInt(SimulatedTarget::credits).reversed()));

            int guard = 0;
            while (computeAssignedQualityPoints(ordered, assigned).compareTo(neededSemesterPoints) < 0 && guard++ < 200) {
                boolean stepped = false;
                for (SimulatedTarget t : ordered) {
                    String current = assigned.get(t.courseId());
                    int idx = ascendingGrades.indexOf(current);
                    if (idx >= 0 && idx < ascendingGrades.size() - 1) {
                        assigned.put(t.courseId(), ascendingGrades.get(idx + 1));
                        stepped = true;
                        if (computeAssignedQualityPoints(ordered, assigned).compareTo(neededSemesterPoints) >= 0) {
                            break;
                        }
                    }
                }
                if (!stepped) break;
            }
        } else {
            for (SimulatedTarget t : targets) {
                assigned.put(t.courseId(), "A");
            }
        }

        List<TargetGpaCourseGradeDto> coursePlan = targets.stream()
                .map(t -> {
                    String g = assigned.getOrDefault(t.courseId(), "A");
                    double gp = BigDecimal.valueOf(GRADE_POINTS_X100.get(g), 2).doubleValue();
                    return new TargetGpaCourseGradeDto(t.courseId(), t.code(), t.name(), t.credits(), g, gp);
                })
                .toList();

        String summary;
        double displayRequiredSemesterGpa = Math.min(4.00, requiredSemesterGpa);
        String badgeLabel = achievable ? minUniform : "Multi-term";
        if (requiredSemesterGpa <= 0.0) {
            summary = String.format(Locale.US,
                    "Your current standing already meets %.2f. Passing grades keep you on target.", targetGpa);
        } else if (achievable) {
            summary = String.format(Locale.US,
                    "To reach %.2f cumulative GPA, aim for at least %.2f semester GPA (roughly %s average across %d ECTS).",
                    targetGpa, requiredSemesterGpa, minUniform, simulatedCredits);
        } else {
            int degreeTotal = student.getMajor() != null && student.getMajor().getTotalCredits() != null
                    ? student.getMajor().getTotalCredits() : 240;
            int remainingAll = Math.max(simulatedCredits, degreeTotal - baseline.gradedCredits());
            double maxThisTerm = baseline.qualityPoints().add(BigDecimal.valueOf(4L * simulatedCredits))
                    .divide(BigDecimal.valueOf(baseline.gradedCredits() + simulatedCredits), 2, RoundingMode.HALF_UP)
                    .doubleValue();
            BigDecimal multiNeeded = BigDecimal.valueOf(targetGpa)
                    .multiply(BigDecimal.valueOf(baseline.gradedCredits() + remainingAll))
                    .subtract(baseline.qualityPoints());
            double multiSemGpa = Math.max(0.0, multiNeeded
                    .divide(BigDecimal.valueOf(remainingAll), 2, RoundingMode.CEILING).doubleValue());
            badgeLabel = String.format(Locale.US, "Max 4.00 → %.2f", maxThisTerm);
            if (multiSemGpa <= 4.00) {
                summary = String.format(Locale.US,
                        "Cannot reach %.2f in one semester — even all A's (4.00) brings your cumulative GPA to %.2f. Sustain at least %.2f across your remaining %d ECTS to hit %.2f.",
                        targetGpa, maxThisTerm, multiSemGpa, remainingAll, targetGpa);
            } else {
                double maxDegreeGpa = baseline.qualityPoints().add(BigDecimal.valueOf(4L * remainingAll))
                        .divide(BigDecimal.valueOf(baseline.gradedCredits() + remainingAll), 2, RoundingMode.HALF_UP)
                        .doubleValue();
                summary = String.format(Locale.US,
                        "Cannot reach %.2f even with all A's across your remaining %d ECTS (max achievable this term: %.2f, by graduation: %.2f).",
                        targetGpa, remainingAll, maxThisTerm, maxDegreeGpa);
            }
        }

        return new TargetGpaPlanDto(
                round2(targetGpa),
                baseline.currentGpa(),
                baseline.gradedCredits(),
                simulatedCredits,
                displayRequiredSemesterGpa,
                achievable,
                badgeLabel,
                summary,
                coursePlan
        );
    }

    @Transactional(readOnly = true)
    public List<CourseRiskInsightDto> getCourseRiskInsights(String studentId) {
        Student student = studentRepository.findByStudentId(studentId)
                .orElseThrow(() -> new IllegalArgumentException("Student not found: " + studentId));
        List<SimulatedTarget> targets = resolveSimulationTargets(student);
        Map<Long, Integer> diffs = loadDifficulties(targets);

        return targets.stream()
                .map(t -> {
                    int difficulty = diffs.getOrDefault(t.courseId(), 3);
                    double hours = Math.round(t.credits() * (1.2 + difficulty * 0.35) * 10.0) / 10.0;
                    String tier;
                    String label;
                    String advice;
                    if (difficulty <= 2) {
                        tier = "SAFE";
                        label = "Safe GPA Anchor";
                        advice = "High-confidence course; target A / A- to build a GPA buffer.";
                    } else if (difficulty == 3) {
                        tier = "MODERATE";
                        label = "Balanced Effort";
                        advice = "Consistent weekly labs and quizzes protect a B+ / A- outcome.";
                    } else {
                        tier = "RISKY";
                        label = "High Workload / Risky";
                        advice = "Reserve " + String.format(Locale.US, "%.0f", hours)
                                + " hrs/wk; start assignments early to safeguard GPA.";
                    }
                    return new CourseRiskInsightDto(
                            t.courseId(), t.code(), t.name(), t.credits(), difficulty, tier, label, hours, advice);
                })
                .toList();
    }

    private Map<Long, Integer> loadDifficulties(List<SimulatedTarget> targets) {
        List<Long> ids = targets.stream().map(SimulatedTarget::courseId).toList();
        if (ids.isEmpty()) return Map.of();
        Map<Long, Integer> map = new LinkedHashMap<>();
        courseRepository.findAllById(ids).forEach(c ->
                map.put(c.getId(), c.getDifficulty() != null ? c.getDifficulty() : 3));
        return map;
    }

    private BigDecimal computeAssignedQualityPoints(List<SimulatedTarget> targets, Map<Long, String> grades) {
        BigDecimal total = BigDecimal.ZERO;
        for (SimulatedTarget t : targets) {
            if (t.credits() <= 0) continue;
            String g = grades.getOrDefault(t.courseId(), "C");
            int ptsX100 = GRADE_POINTS_X100.getOrDefault(g, 200);
            total = total.add(BigDecimal.valueOf(ptsX100, 2).multiply(BigDecimal.valueOf(t.credits())));
        }
        return total;
    }

    private double round2(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    private record BaselineTotals(Double currentGpa, int gradedCredits, BigDecimal qualityPoints) {}

    private record SimulatedTarget(Long courseId, String code, String name, int credits, String source) {}
}
