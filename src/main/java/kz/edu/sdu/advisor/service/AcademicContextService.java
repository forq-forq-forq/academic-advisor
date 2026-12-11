package kz.edu.sdu.advisor.service;

import kz.edu.sdu.advisor.model.Course;
import kz.edu.sdu.advisor.model.CourseCompletion;
import kz.edu.sdu.advisor.model.CurriculumCourse;
import kz.edu.sdu.advisor.model.Prerequisite;
import kz.edu.sdu.advisor.model.RoadmapItem;
import kz.edu.sdu.advisor.model.Student;
import kz.edu.sdu.advisor.model.StudentSyllabusInsight;
import kz.edu.sdu.advisor.model.dto.AcademicStandingDto;
import kz.edu.sdu.advisor.model.dto.CartDto;
import kz.edu.sdu.advisor.model.dto.CartItemDto;
import kz.edu.sdu.advisor.model.dto.CompletedCourseDto;
import kz.edu.sdu.advisor.model.dto.CourseRecommendationDto;
import kz.edu.sdu.advisor.model.dto.EnrolledCourseDto;
import kz.edu.sdu.advisor.model.dto.RegistrationAlertDto;
import kz.edu.sdu.advisor.repository.CourseCompletionRepository;
import kz.edu.sdu.advisor.repository.CourseRepository;
import kz.edu.sdu.advisor.repository.CurriculumCourseRepository;
import kz.edu.sdu.advisor.repository.PrerequisiteRepository;
import kz.edu.sdu.advisor.repository.RoadmapItemRepository;
import kz.edu.sdu.advisor.repository.StudentSyllabusInsightRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Builds a rich, structured academic context prompt for the authenticated student (US-41)
 * so the AI Advisor Copilot can give personalized, degree-aware guidance without requiring
 * the student to manually repeat their major, GPA, completed courses, roadmap, syllabus notes, or cart contents.
 */
@Service
@RequiredArgsConstructor
public class AcademicContextService {

    private static final Pattern COURSE_CODE_PATTERN = Pattern.compile("\\b[A-Z]{2,4}\\d{3}\\b");

    private final CourseCompletionRepository courseCompletionRepository;
    private final CumulativeGpaService cumulativeGpaService;
    private final CartService cartService;
    private final CourseRepository courseRepository;
    private final CurriculumCourseRepository curriculumCourseRepository;
    private final PrerequisiteRepository prerequisiteRepository;
    private final RoadmapItemRepository roadmapItemRepository;
    private final StudentSyllabusInsightRepository studentSyllabusInsightRepository;
    private final RegistrationAlertService registrationAlertService;

    @Transactional(readOnly = true)
    public String buildContextualPrompt(Student student, String userMessage, String currentPage) {
        return buildContextualPrompt(student, userMessage, currentPage, null, List.of());
    }

    @Transactional(readOnly = true)
    public String buildContextualPrompt(
            Student student,
            String userMessage,
            String currentPage,
            String runtimeContext,
            List<CourseRecommendationDto> recommendations) {
        if (student == null) {
            return userMessage;
        }
        String systemContext = buildSystemContext(student, currentPage, runtimeContext, recommendations, userMessage);
        return systemContext + "\n=== STUDENT QUESTION ===\n" + userMessage;
    }

    @Transactional(readOnly = true)
    public String buildSystemContext(
            Student student,
            String currentPage,
            String runtimeContext,
            List<CourseRecommendationDto> recommendations) {
        return buildSystemContext(student, currentPage, runtimeContext, recommendations, null);
    }

    @Transactional(readOnly = true)
    public String buildSystemContext(
            Student student,
            String currentPage,
            String runtimeContext,
            List<CourseRecommendationDto> recommendations,
            String userMessage) {
        if (student == null) {
            return "";
        }

        List<CourseCompletion> completionEntities = courseCompletionRepository.findForStudent(student.getId());
        List<CompletedCourseDto> completedCourses = completionEntities.stream()
                .map(CompletedCourseDto::of)
                .toList();

        Double calculatedGpa = cumulativeGpaService.calculate(completedCourses);
        Double effectiveGpa = calculatedGpa != null ? calculatedGpa : student.getGpa();
        AcademicStandingDto standing = AcademicStandingDto.of(student, effectiveGpa);

        CartDto cart = cartService.getCart(student.getStudentId());

        Set<Long> completedIds = completionEntities.stream()
                .map(CourseCompletion::getCourse)
                .filter(Objects::nonNull)
                .map(Course::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<String> completedCodes = completedCourses.stream()
                .map(CompletedCourseDto::code)
                .filter(Objects::nonNull)
                .map(code -> code.toUpperCase(Locale.ROOT))
                .collect(Collectors.toSet());
        Set<String> inCartCodes = cart.items().stream()
                .map(CartItemDto::code)
                .filter(Objects::nonNull)
                .map(code -> code.toUpperCase(Locale.ROOT))
                .collect(Collectors.toSet());

        Set<String> enrolledCodes = standing.enrolledCourses().stream()
                .map(EnrolledCourseDto::code)
                .filter(Objects::nonNull)
                .map(code -> code.toUpperCase(Locale.ROOT))
                .collect(Collectors.toSet());

        Map<Long, CurriculumCourse> curriculumByCourseId = (student.getMajor() != null && student.getCatalogYear() != null)
                ? curriculumCourseRepository.findByMajorAndCatalogYearOrderBySemesterAsc(
                        student.getMajor(), student.getCatalogYear())
                .stream()
                .collect(Collectors.toMap(cc -> cc.getCourse().getId(), cc -> cc, (a, b) -> a))
                : Map.of();

        List<Course> allCourses = courseRepository.findAll(Sort.by(Sort.Direction.ASC, "code"));
        Map<String, Course> courseByCode = allCourses.stream()
                .collect(Collectors.toMap(c -> c.getCode().toUpperCase(Locale.ROOT), c -> c, (a, b) -> a));
        Map<Long, List<Course>> prereqsByCourseId = prerequisiteRepository.findAll().stream()
                .filter(p -> p.getCourse() != null && p.getPrerequisiteCourse() != null)
                .collect(Collectors.groupingBy(
                        p -> p.getCourse().getId(),
                        Collectors.mapping(Prerequisite::getPrerequisiteCourse, Collectors.toList())
                ));

        boolean hasValidatedRecommendations = recommendations != null && !recommendations.isEmpty();

        List<String> eligibleNextCourses = hasValidatedRecommendations
                ? List.of()
                : allCourses.stream()
                        .filter(c -> {
                            String codeUpper = c.getCode() != null ? c.getCode().toUpperCase(Locale.ROOT) : "";
                            return !completedCodes.contains(codeUpper)
                                    && !inCartCodes.contains(codeUpper)
                                    && !enrolledCodes.contains(codeUpper);
                        })
                        .filter(c -> curriculumByCourseId.isEmpty() || curriculumByCourseId.containsKey(c.getId()))
                        .filter(c -> {
                            List<Course> reqs = prereqsByCourseId.getOrDefault(c.getId(), List.of());
                            return reqs.stream().allMatch(req ->
                                    CartService.isPrerequisiteSatisfied(req, completedIds, completedCodes));
                        })
                        .map(c -> {
                            CurriculumCourse cc = curriculumByCourseId.get(c.getId());
                            String type = cc != null && StringUtils.hasText(cc.getCourseType())
                                    ? cc.getCourseType()
                                    : "ELECTIVE";
                            String season = StringUtils.hasText(c.getSeason())
                                    ? c.getSeason().toUpperCase(Locale.ROOT)
                                    : "BOTH";
                            String recSem = cc != null && cc.getSemester() != null
                                    ? "rec Sem " + cc.getSemester()
                                    : "flexible Sem";
                            int diff = c.getDifficulty() != null ? c.getDifficulty() : 3;
                            return String.format(Locale.US, "%s (%s, %d ECTS, %s, season %s, %s, difficulty %d/5)",
                                    c.getCode(), c.getName(), c.getCredits() != null ? c.getCredits() : 0,
                                    type, season, recSem, diff);
                        })
                        .toList();

        List<RoadmapItem> roadmapItems = StringUtils.hasText(student.getStudentId())
                ? roadmapItemRepository.findByStudent_StudentIdOrderBySemesterAscCourse_CodeAsc(student.getStudentId())
                : List.of();
        List<StudentSyllabusInsight> syllabusInsights = student.getId() != null
                ? studentSyllabusInsightRepository.findByStudent_IdOrderByAnalyzedAtDesc(student.getId())
                : List.of();
        Optional<RegistrationAlertDto> regAlert = registrationAlertService.getActiveAlert();

        List<CompletedCourseDto> retakeCandidates = completedCourses.stream()
                .filter(c -> isRetakeCandidateGrade(c.letterGrade()))
                .sorted(Comparator
                        .comparingInt((CompletedCourseDto c) -> {
                            Integer pts = cumulativeGpaService.gradePoints(c.letterGrade());
                            return pts != null ? pts : Integer.MAX_VALUE;
                        })
                        .thenComparingInt(c -> -(c.credits() != null ? c.credits() : 0)))
                .limit(5)
                .toList();

        StringBuilder sb = new StringBuilder();
        sb.append("You are an interactive, accurate AI Academic Advisor Copilot for SDU University (Engineering & SITAM programs).\n");
        sb.append("Core Guidelines:\n");
        sb.append("1. ALWAYS reply strictly in English. Never use Russian, Kazakh, or any other language, even if the student writes in another language or any course title contains non-English text.\n");
        sb.append("2. Format answers using clean, scannable Markdown: concise sections (###), bullet lists, Markdown tables (`| col | col |`) for grade/course comparisons, and blockquotes (`>`) for key verdicts or risk warnings.\n");
        sb.append("3. MATH & SYMBOLS RULE: Never wrap plain comparisons, numbers, or percentages in LaTeX `$...$`! Write Unicode directly in prose (e.g., `≥ 3.00`, `≤ 30 ECTS`, `≈ 25 ECTS`, `×`, `→`). Reserve display math `$$...$$` ONLY for genuine multi-term formulas (for example `$$\\text{GPA} = \\frac{\\sum (\\text{points} \\times \\text{ECTS})}{\\sum \\text{ECTS}}$$`).\n");
        sb.append("4. GROUNDING & HONESTY: Cite ONLY real course codes, credits, grades, seasons, and rules from the profile data below. Never invent courses, instructors, room schedules, or grades. If a request is outside your capabilities—such as registering directly in MySDU, changing official university transcript records, or checking live classroom timings/instructors without an uploaded syllabus—state clearly what you cannot do and offer the closest real action inside SDU Advisor.\n");
        sb.append("5. Do NOT dump a full semester course list unless the student asks to build a semester plan, recommend courses, or adjust their roadmap.\n");
        sb.append("6. In multi-turn conversations, never repeat greetings or re-introduce yourself—continue naturally from prior turns.\n\n");

        sb.append("=== IN-APP CAPABILITIES & INTERACTIVE PROTOCOL ===\n");
        sb.append("Actions the student can trigger from your response inside SDU Advisor:\n");
        sb.append("- Recommend courses & batch-add to Semester Cart\n");
        sb.append("- Run a server-verified GPA what-if simulation\n");
        sb.append("- Design & preview a custom season-strict 8-Semester Roadmap strategy (applied only after student preview & confirmation)\n");
        sb.append("- Save the current plan as a named Plan Draft\n");
        sb.append("Interactive Markers (place ONLY at the very end of your reply when helpful; never mention these marker tags in prose):\n");
        sb.append("- Optional 2-3 short follow-up chips or quick-reply options:\n");
        sb.append("  <!--FOLLOWUPS:[\"Short option 1\",\"Short option 2\"]-->\n");
        sb.append("- Optional single executable action proposal when appropriate:\n");
        sb.append("  * Custom roadmap preview (ONLY when the student's preferences/constraints are already clear): <!--ACTION:{\"type\":\"CUSTOM_ROADMAP\",\"title\":\"Short Strategy Title\",\"goal\":\"Exact semester/credit/focus constraints\"}-->\n");
        sb.append("  * GPA simulation (when student specifies target grades for specific courses): <!--ACTION:{\"type\":\"SIMULATE_GPA\",\"summary\":\"Short scenario label\",\"grades\":{\"CSS215\":\"A\",\"INF202\":\"B+\"}}-->\n");
        sb.append("  * Save draft (when student asks to save their plan): <!--ACTION:{\"type\":\"SAVE_DRAFT\",\"draftName\":\"Short Draft Name\"}-->\n\n");

        appendSpecializedModeGuidance(sb, userMessage, currentPage);

        sb.append("=== STUDENT ACADEMIC PROFILE ===\n");
        sb.append("- Name: ").append(student.getName()).append(" (ID: ").append(student.getStudentId()).append(")\n");
        sb.append("- Major: ").append(standing.majorName()).append(" (Faculty: ").append(standing.facultyName()).append(")\n");
        sb.append("- Catalog Year: ").append(standing.catalogYear() != null ? standing.catalogYear() : 2024)
          .append(" | Current Semester: ").append(standing.currentSemester() != null ? standing.currentSemester() : 1).append("\n");
        sb.append("- Career Goal / Track: ").append(StringUtils.hasText(student.getCareerGoal()) ? student.getCareerGoal() : "Not specified (General Software/CS track)").append("\n");
        sb.append("- Cumulative GPA: ").append(standing.formattedGpa())
          .append(" (Standing: ").append(standing.standingLabel()).append(")\n");
        sb.append("- Degree Progress: ").append(standing.completedCredits()).append(" / ").append(standing.totalDegreeCredits())
          .append(" ECTS completed (").append(standing.remainingCredits()).append(" ECTS remaining)\n");
        regAlert.ifPresent(alert -> sb.append("- Active Registration Window: ")
                .append(alert.termName()).append(" (")
                .append(alert.startDate()).append(" to ").append(alert.endDate())
                .append(", status: ").append(alert.urgencyLevel()).append(")\n"));
        if (StringUtils.hasText(currentPage)) {
            sb.append("- Student's Active Page in App: ").append(currentPage.trim()).append("\n");
        }
        if (StringUtils.hasText(runtimeContext)) {
            sb.append("\n=== ACTIVE VIEW CONTEXT ===\n");
            sb.append(runtimeContext.trim()).append("\n");
        }

        sb.append("\n=== COMPLETED COURSES (").append(completedCourses.size()).append(") ===\n");
        if (completedCourses.isEmpty()) {
            sb.append("None recorded yet.\n");
        } else {
            for (CompletedCourseDto c : completedCourses) {
                sb.append("- ").append(c.code()).append(" (").append(c.name()).append(", ")
                  .append(c.credits() != null ? c.credits() : 0).append(" ECTS): Grade=")
                  .append(c.letterGrade()).append(", Semester=").append(c.semesterTaken()).append("\n");
            }
        }

        if (!retakeCandidates.isEmpty()) {
            sb.append("\n=== TOP RETAKE CANDIDATES FOR GPA IMPROVEMENT ===\n");
            for (CompletedCourseDto c : retakeCandidates) {
                Integer pts = cumulativeGpaService.gradePoints(c.letterGrade());
                String ptsStr = pts != null ? String.format(Locale.US, "%.2f", pts / 100.0) : "N/A";
                sb.append("- ").append(c.code()).append(" (").append(c.name()).append(", ")
                  .append(c.credits() != null ? c.credits() : 0).append(" ECTS): Current=")
                  .append(c.letterGrade()).append(" (").append(ptsStr).append(")\n");
            }
        }

        sb.append("\n=== CURRENTLY ENROLLED COURSES (").append(standing.enrolledCredits()).append(" ECTS) ===\n");
        if (standing.enrolledCourses().isEmpty()) {
            sb.append("None enrolled this semester.\n");
        } else {
            for (EnrolledCourseDto e : standing.enrolledCourses()) {
                sb.append("- ").append(e.code()).append(" (").append(e.name()).append(", ").append(e.credits()).append(" ECTS)\n");
            }
        }

        sb.append("\n=== CURRENT SEMESTER PLANNER CART (").append(cart.totalCredits()).append(" / ").append(cart.maxCredits())
          .append(" ECTS, Workload: ").append(cart.workloadState()).append(") ===\n");
        if (cart.items().isEmpty()) {
            sb.append("Cart is currently empty.\n");
        } else {
            double totalDiff = 0;
            for (CartItemDto item : cart.items()) {
                Course courseEntity = item.code() != null
                        ? courseByCode.get(item.code().toUpperCase(Locale.ROOT))
                        : null;
                int diff = (courseEntity != null && courseEntity.getDifficulty() != null) ? courseEntity.getDifficulty() : 3;
                totalDiff += diff;
                sb.append("- ").append(item.code()).append(" (").append(item.name()).append(", ")
                  .append(item.credits()).append(" ECTS, difficulty ").append(diff).append("/5)\n");
            }
            sb.append(String.format(Locale.US, "- Average Cart Difficulty: %.1f / 5.0%n", totalDiff / cart.items().size()));
        }

        if (!roadmapItems.isEmpty()) {
            String activeStrategy = StringUtils.hasText(student.getPacingStrategy())
                    ? student.getPacingStrategy()
                    : "BALANCED";
            sb.append("\n=== CURRENT 8-SEMESTER ROADMAP (Active Strategy: ").append(activeStrategy).append(") ===\n");
            Map<Integer, List<RoadmapItem>> bySem = new TreeMap<>();
            for (RoadmapItem item : roadmapItems) {
                if (item.getCourse() == null) continue;
                bySem.computeIfAbsent(item.getSemester(), k -> new ArrayList<>()).add(item);
            }
            for (Map.Entry<Integer, List<RoadmapItem>> entry : bySem.entrySet()) {
                int sem = entry.getKey();
                String season = (sem % 2 == 1) ? "Fall" : "Spring";
                int semCredits = entry.getValue().stream()
                        .mapToInt(i -> i.getCourse().getCredits() != null ? i.getCourse().getCredits() : 0)
                        .sum();
                String codes = entry.getValue().stream()
                        .map(i -> i.getCourse().getCode())
                        .collect(Collectors.joining(", "));
                sb.append("- Sem ").append(sem).append(" (").append(season).append(", ").append(semCredits)
                  .append(" ECTS): ").append(codes).append("\n");
            }
        }

        if (!syllabusInsights.isEmpty()) {
            sb.append("\n=== SAVED SYLLABUS INSIGHTS ===\n");
            syllabusInsights.stream().limit(8).forEach(insight -> sb.append("- ")
                    .append(StringUtils.hasText(insight.getCourseCode()) ? insight.getCourseCode() : insight.getCourseTitle())
                    .append(" (").append(insight.getCourseTitle()).append("): ")
                    .append("~").append(insight.getEstimatedWeeklyHours()).append("h/wk, difficulty ")
                    .append(insight.getEstimatedDifficulty()).append("/5, career fit ")
                    .append(insight.getCareerRelevanceScore()).append("%, stack=[")
                    .append(StringUtils.hasText(insight.getTechStack()) ? insight.getTechStack() : "N/A").append("] — ")
                    .append(StringUtils.hasText(insight.getWorkloadSummary()) ? insight.getWorkloadSummary() : "")
                    .append("\n"));
        }

        if (!hasValidatedRecommendations) {
            sb.append("\n=== ELIGIBLE NEXT COURSES (Prerequisites Met) ===\n");
            if (eligibleNextCourses.isEmpty()) {
                sb.append("No additional eligible courses found.\n");
            } else {
                eligibleNextCourses.forEach(line -> sb.append("- ").append(line).append("\n"));
            }
        }

        if (hasValidatedRecommendations) {
            sb.append("\n=== VALIDATED RECOMMENDED COURSES (Render-synced Action Cards) ===\n");
            sb.append("The UI will render interactive 'Add to Cart' cards for ONLY the exact courses below. ");
            sb.append("Explain these exact courses in English and why they fit the student's degree & career goal, without inventing different courses:\n");
            for (CourseRecommendationDto rec : recommendations) {
                sb.append("- ").append(rec.code()).append(" (").append(rec.name()).append(", ")
                  .append(rec.credits()).append(" ECTS, ").append(rec.courseType())
                  .append(", difficulty ").append(rec.difficulty()).append("/5): ").append(rec.reason()).append("\n");
            }
        }

        sb.append("\n=== SDU KEY ACADEMIC REGULATIONS ===\n");
        sb.append("- Minimum passing grade: C (2.0) for core major courses, D (1.0) for general education.\n");
        sb.append("- Scholarship retention: cumulative GPA ≥ 3.00 with no failing grades (F, FX, AW, NP).\n");
        sb.append("- Academic probation: cumulative GPA < 2.00.\n");
        sb.append("- Retakes: Up to 2 retakes per course; latest/improved grade updates transcript GPA.\n");
        sb.append("- Workload: Light < 15 ECTS, Balanced 15–30 ECTS, Overload > 30 ECTS (max 40 ECTS).\n");

        return sb.toString();
    }

    private void appendSpecializedModeGuidance(StringBuilder sb, String userMessage, String currentPage) {
        String lower = userMessage != null ? userMessage.toLowerCase(Locale.ROOT) : "";
        boolean isRoadmapIntent = lower.contains("roadmap")
                || lower.contains("strategy")
                || lower.contains("rearrange")
                || lower.contains("pacing")
                || lower.contains("internship")
                || lower.contains("light semester")
                || lower.contains("part-time")
                || lower.contains("8-semester")
                || lower.contains("4-year");
        boolean isGpaIntent = lower.contains("gpa")
                || lower.contains("scholarship")
                || lower.contains("probation")
                || lower.contains("retake")
                || lower.contains("simulate")
                || lower.contains("target")
                || (currentPage != null && currentPage.startsWith("/gpa") && lower.isEmpty());
        boolean isCourseDeepDive = lower.contains("explain")
                || lower.contains("syllabus")
                || lower.contains("difficulty")
                || (userMessage != null && COURSE_CODE_PATTERN.matcher(userMessage.toUpperCase(Locale.ROOT)).find());

        if (isRoadmapIntent) {
            sb.append("=== ACTIVE MODE: INTERACTIVE ROADMAP ARCHITECT ===\n");
            sb.append("You can help the student design a custom 8-semester roadmap strategy (strictly respecting Fall/Spring availability and prerequisites).\n");
            sb.append("- If the student has NOT yet specified enough constraints (such as which semester(s) should be lighter, max ECTS cap, internship timing, or priority focus), ask 2-3 brief, sharp clarifying questions FIRST and provide quick-answer options in <!--FOLLOWUPS:[...]--> WITHOUT emitting CUSTOM_ROADMAP yet.\n");
            sb.append("- Once the student's preferences are clear (either in this message or from earlier turns in the conversation), briefly summarize how the custom plan will adjust their semesters and append <!--ACTION:{\"type\":\"CUSTOM_ROADMAP\",\"title\":\"...\",\"goal\":\"...\"}--> so the UI renders a live validated preview card they can apply with one click.\n\n");
        } else if (isGpaIntent) {
            sb.append("=== ACTIVE MODE: SCHOLARSHIP & GPA ADVISOR ===\n");
            sb.append("Structure your response clearly:\n");
            sb.append("1. Start with a `>` blockquote giving the exact verdict (e.g., safe/at-risk margin relative to 3.00 Scholarship or 2.00 Probation).\n");
            sb.append("2. Include a compact Markdown table comparing Current / Projected / Threshold values (or retake impact candidates if helpful).\n");
            sb.append("3. If showing the math helps clarity, include a clean `$$...$$` GPA formula.\n");
            sb.append("4. End with 1-2 actionable next steps and helpful <!--FOLLOWUPS:[...]-->.\n\n");
        } else if (isCourseDeepDive) {
            sb.append("=== ACTIVE MODE: COURSE & CURRICULUM ANALYST ===\n");
            sb.append("Cover prerequisite status, season availability (Fall/Spring/Both), curriculum role (Core vs. Elective), difficulty, and any matching Saved Syllabus Insights.\n\n");
        }
    }

    private boolean isRetakeCandidateGrade(String letterGrade) {
        if (!StringUtils.hasText(letterGrade)) {
            return false;
        }
        String norm = letterGrade.trim().toUpperCase(Locale.ROOT);
        return switch (norm) {
            case "F", "FX", "AW", "D", "D+", "C-", "C", "NP" -> true;
            default -> false;
        };
    }
}
