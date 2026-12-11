package kz.edu.sdu.advisor.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import kz.edu.sdu.advisor.model.CartItem;
import kz.edu.sdu.advisor.model.Course;
import kz.edu.sdu.advisor.model.CourseCompletion;
import kz.edu.sdu.advisor.model.CurriculumCourse;
import kz.edu.sdu.advisor.model.Prerequisite;
import kz.edu.sdu.advisor.model.RoadmapItem;
import kz.edu.sdu.advisor.model.Student;
import kz.edu.sdu.advisor.model.dto.CurriculumGraphDto;
import kz.edu.sdu.advisor.model.dto.CurriculumGraphNodeDto;
import kz.edu.sdu.advisor.model.dto.PrerequisiteGraphEdgeDto;
import kz.edu.sdu.advisor.model.dto.RoadmapBoardDto;
import kz.edu.sdu.advisor.model.dto.RoadmapCourseCardDto;
import kz.edu.sdu.advisor.model.dto.RoadmapSemesterDto;
import kz.edu.sdu.advisor.repository.CartItemRepository;
import kz.edu.sdu.advisor.repository.CourseCompletionRepository;
import kz.edu.sdu.advisor.repository.CourseRepository;
import kz.edu.sdu.advisor.repository.CurriculumCourseRepository;
import kz.edu.sdu.advisor.repository.PrerequisiteRepository;
import kz.edu.sdu.advisor.repository.RoadmapItemRepository;
import kz.edu.sdu.advisor.repository.StudentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Builds and persists the student's 8-semester degree roadmap (US-18).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RoadmapService {

    public static final int TOTAL_SEMESTERS = 8;
    public static final int MAX_RECOMMENDED_CREDITS = 30;
    public static final int FAST_TRACK_MAX_CREDITS = 40;
    public static final String DEFAULT_PACING_STRATEGY = "BALANCED";

    private final RoadmapItemRepository roadmapItemRepository;
    private final StudentRepository studentRepository;
    private final CourseRepository courseRepository;
    private final CourseCompletionRepository courseCompletionRepository;
    private final CurriculumCourseRepository curriculumCourseRepository;
    private final PrerequisiteRepository prerequisiteRepository;
    private final CartItemRepository cartItemRepository;
    private final AiService aiService;
    private final ObjectMapper objectMapper;

    @Transactional
    public RoadmapBoardDto getRoadmap(String studentId) {
        Student student = studentRepository.findByStudentId(studentId)
                .orElseThrow(() -> new IllegalArgumentException("Student not found: " + studentId));

        List<RoadmapItem> items = roadmapItemRepository.findByStudent_StudentIdOrderBySemesterAscCourse_CodeAsc(studentId);
        if (items.isEmpty()) {
            items = initializeDefaultRoadmap(student);
        }
        String activeStrategy = resolvePacingStrategy(student);
        String summary = "FAST_TRACK".equals(activeStrategy)
                ? "Fast-track applied: core and eligible courses front-loaded into earlier semesters to free up Year 4 (Semesters 7–8) for an internship."
                : "Balanced 4-year distribution aligned with your curriculum.";
        return buildBoard(student, items, activeStrategy, summary);
    }

    @Transactional
    public RoadmapBoardDto moveCourseToSemester(String studentId, Long courseId, int targetSemester) {
        if (targetSemester < 1 || targetSemester > TOTAL_SEMESTERS) {
            throw new IllegalArgumentException("Target semester must be between 1 and " + TOTAL_SEMESTERS + ".");
        }
        Student student = studentRepository.findByStudentId(studentId)
                .orElseThrow(() -> new IllegalArgumentException("Student not found: " + studentId));
        Course course = courseRepository.findById(courseId)
                .orElseThrow(() -> new IllegalArgumentException("Course not found: " + courseId));

        if (isCourseCompleted(student, courseId)) {
            throw new IllegalArgumentException("Completed courses are locked and cannot be moved or removed.");
        }

        if (roadmapItemRepository.findByStudent_StudentIdOrderBySemesterAscCourse_CodeAsc(studentId).isEmpty()) {
            initializeDefaultRoadmap(student);
        }

        RoadmapItem item = roadmapItemRepository.findByStudent_StudentIdAndCourse_Id(studentId, courseId)
                .orElseGet(() -> new RoadmapItem(student, course, targetSemester));
        item.setSemester(targetSemester);
        roadmapItemRepository.saveAndFlush(item);

        List<RoadmapItem> updatedItems = roadmapItemRepository.findByStudent_StudentIdOrderBySemesterAscCourse_CodeAsc(studentId);
        return buildBoard(student, updatedItems, resolvePacingStrategy(student),
                "Custom placement updated (Semester " + targetSemester + ").");
    }

    @Transactional
    public RoadmapBoardDto removeCourseFromRoadmap(String studentId, Long courseId) {
        Student student = studentRepository.findByStudentId(studentId)
                .orElseThrow(() -> new IllegalArgumentException("Student not found: " + studentId));

        if (isCourseCompleted(student, courseId)) {
            throw new IllegalArgumentException("Completed courses are locked and cannot be moved or removed.");
        }

        if (roadmapItemRepository.findByStudent_StudentIdOrderBySemesterAscCourse_CodeAsc(studentId).isEmpty()) {
            initializeDefaultRoadmap(student);
        }

        roadmapItemRepository.deleteByStudent_StudentIdAndCourse_Id(studentId, courseId);
        roadmapItemRepository.flush();

        List<RoadmapItem> updatedItems = roadmapItemRepository.findByStudent_StudentIdOrderBySemesterAscCourse_CodeAsc(studentId);
        return buildBoard(student, updatedItems, resolvePacingStrategy(student),
                "Course removed from roadmap.");
    }

    @Transactional
    public RoadmapBoardDto resetRoadmap(String studentId) {
        Student student = studentRepository.findByStudentId(studentId)
                .orElseThrow(() -> new IllegalArgumentException("Student not found: " + studentId));

        roadmapItemRepository.deleteByStudent_StudentId(studentId);
        roadmapItemRepository.flush();

        student.setPacingStrategy(DEFAULT_PACING_STRATEGY);
        studentRepository.save(student);

        List<RoadmapItem> defaults = initializeDefaultRoadmap(student);
        return buildBoard(student, defaults, DEFAULT_PACING_STRATEGY,
                "Roadmap restored to default 8-semester SDU curriculum.");
    }

    @Transactional
    public RoadmapBoardDto applyPacingStrategy(String studentId, String strategy) {
        if (!StringUtils.hasText(strategy)) {
            throw new IllegalArgumentException("Pacing strategy is required.");
        }
        String normalized = strategy.trim().toUpperCase(Locale.ROOT).replace('-', '_');
        if (!"BALANCED".equals(normalized) && !"FAST_TRACK".equals(normalized)) {
            throw new IllegalArgumentException("Unsupported pacing strategy: " + strategy);
        }

        Student student = studentRepository.findByStudentId(studentId)
                .orElseThrow(() -> new IllegalArgumentException("Student not found: " + studentId));

        List<RoadmapItem> currentItems = roadmapItemRepository.findByStudent_StudentIdOrderBySemesterAscCourse_CodeAsc(studentId);
        if (currentItems.isEmpty()) {
            currentItems = initializeDefaultRoadmap(student);
        }

        int currentSem = clampSemester(student.getCurrentSemester() != null ? student.getCurrentSemester() : 1);
        int futureStart = Math.min(TOTAL_SEMESTERS, currentSem + 1);

        Set<Long> completedIds = resolveCompletedCourseIds(student);
        Set<String> completedCodes = resolveCompletedCourseCodes(student);
        Set<Long> enrolledIds = student.getEnrolledCourses() == null
                ? Set.of()
                : student.getEnrolledCourses().stream()
                        .filter(Objects::nonNull)
                        .map(Course::getId)
                        .filter(Objects::nonNull)
                        .collect(Collectors.toSet());

        Map<Long, CurriculumCourse> curriculumByCourseId = loadCurriculumByCourseId(student);
        Map<Long, List<Course>> prereqMap = loadPrerequisiteMap();

        Map<Long, Integer> fixedSemesterByCourseId = new HashMap<>();
        Map<Integer, Integer> fixedSemCredits = new HashMap<>();
        for (int s = 1; s <= TOTAL_SEMESTERS; s++) {
            fixedSemCredits.put(s, 0);
        }

        List<RoadmapItem> movableItems = new ArrayList<>();
        for (RoadmapItem item : currentItems) {
            Course c = item.getCourse();
            if (c == null || c.getId() == null) continue;
            int sem = clampSemester(item.getSemester());
            boolean isLocked = completedIds.contains(c.getId())
                    || enrolledIds.contains(c.getId())
                    || (sem <= currentSem && isSeasonCompatible(c, sem));
            if (isLocked) {
                fixedSemesterByCourseId.put(c.getId(), sem);
                fixedSemCredits.merge(sem, c.getCredits() != null ? c.getCredits() : 0, Integer::sum);
            } else {
                movableItems.add(item);
            }
        }

        List<RoadmapItem> orderedMovables = topologicalSortItems(movableItems, prereqMap, curriculumByCourseId);
        Map<Long, Integer> latestValidSemesters = computeLatestValidSemesters(
                orderedMovables, prereqMap, completedIds, completedCodes);

        // Compute season-strict deterministic baseline placements
        Map<Long, Integer> chosenByCourseId = computeDeterministicPlacements(
                normalized,
                futureStart,
                fixedSemesterByCourseId,
                fixedSemCredits,
                orderedMovables,
                prereqMap,
                curriculumByCourseId,
                latestValidSemesters,
                completedIds,
                completedCodes,
                null
        );

        String aiRationale = null;
        if (!orderedMovables.isEmpty()) {
            GeminiPacingPlan aiPlan = requestGeminiPacingPlan(
                    student,
                    normalized,
                    currentSem,
                    futureStart,
                    fixedSemesterByCourseId,
                    orderedMovables,
                    prereqMap,
                    curriculumByCourseId
            );
            if (aiPlan != null && !aiPlan.placements().isEmpty()) {
                Map<Long, Integer> aiChosen = computeDeterministicPlacements(
                        normalized,
                        futureStart,
                        fixedSemesterByCourseId,
                        fixedSemCredits,
                        orderedMovables,
                        prereqMap,
                        curriculumByCourseId,
                        latestValidSemesters,
                        completedIds,
                        completedCodes,
                        aiPlan.placements()
                );
                if (!"FAST_TRACK".equals(normalized)
                        || computeYear4Credits(orderedMovables, aiChosen, fixedSemCredits)
                        <= computeYear4Credits(orderedMovables, chosenByCourseId, fixedSemCredits) + 5) {
                    chosenByCourseId = aiChosen;
                    aiRationale = aiPlan.rationale();
                }
            }
        }

        for (RoadmapItem item : orderedMovables) {
            Course c = item.getCourse();
            if (c != null && c.getId() != null) {
                Integer chosenSem = chosenByCourseId.get(c.getId());
                if (chosenSem != null) {
                    item.setSemester(chosenSem);
                }
            }
        }

        roadmapItemRepository.saveAllAndFlush(currentItems);
        student.setPacingStrategy(normalized);
        studentRepository.save(student);
        List<RoadmapItem> updatedItems = roadmapItemRepository.findByStudent_StudentIdOrderBySemesterAscCourse_CodeAsc(studentId);
        String summary;
        if (StringUtils.hasText(aiRationale)) {
            summary = aiRationale;
        } else if ("FAST_TRACK".equals(normalized)) {
            summary = "Fast-track applied: eligible Fall/Spring courses front-loaded into earlier compatible semesters to free up Year 4 (Semesters 7–8) for an internship with zero season or prerequisite conflicts.";
        } else {
            summary = "Balanced 4-year plan applied: credits evenly distributed across season-compatible semesters (≤ 30 ECTS target) with zero season or prerequisite conflicts.";
        }
        return buildBoard(student, updatedItems, normalized, summary);
    }

    private Map<Long, Integer> computeDeterministicPlacements(
            String strategy,
            int futureStart,
            Map<Long, Integer> fixedSemesterByCourseId,
            Map<Integer, Integer> fixedSemCredits,
            List<RoadmapItem> orderedMovables,
            Map<Long, List<Course>> prereqMap,
            Map<Long, CurriculumCourse> curriculumByCourseId,
            Map<Long, Integer> latestValidSemesters,
            Set<Long> completedIds,
            Set<String> completedCodes,
            Map<String, Integer> aiSuggestedByCode) {

        Map<Long, Integer> assignedSemesterByCourseId = new HashMap<>(fixedSemesterByCourseId);
        Map<Integer, Integer> semCredits = new HashMap<>(fixedSemCredits);
        Map<Long, Integer> result = new HashMap<>();

        for (RoadmapItem item : orderedMovables) {
            Course c = item.getCourse();
            if (c == null || c.getId() == null) continue;
            int credits = c.getCredits() != null ? c.getCredits() : 0;
            int minSem = futureStart;
            for (Course req : prereqMap.getOrDefault(c.getId(), List.of())) {
                if (req == null || req.getId() == null) continue;
                if (CartService.isPrerequisiteSatisfied(req, completedIds, completedCodes)) {
                    continue;
                }
                Integer reqSem = assignedSemesterByCourseId.get(req.getId());
                if (reqSem != null) {
                    minSem = Math.max(minSem, Math.min(TOTAL_SEMESTERS, reqSem + 1));
                }
            }
            int latestValid = latestValidSemesters.getOrDefault(c.getId(), TOTAL_SEMESTERS);
            int maxSem = Math.max(minSem, latestValid);

            CurriculumCourse cc = curriculumByCourseId.get(c.getId());
            int recommendedSem = cc != null && cc.getSemester() != null
                    ? clampSemester(cc.getSemester())
                    : minSem;

            Integer chosenSem = null;
            if (aiSuggestedByCode != null && c.getCode() != null) {
                Integer aiSem = aiSuggestedByCode.get(c.getCode().toUpperCase(Locale.ROOT));
                if (isValidAiPlacement(c, strategy, aiSem, minSem, maxSem, credits, semCredits)) {
                    chosenSem = aiSem;
                }
            }
            if (chosenSem == null) {
                if ("FAST_TRACK".equals(strategy)) {
                    chosenSem = chooseFastTrackSemester(c, minSem, maxSem, credits, semCredits);
                } else {
                    chosenSem = chooseBalancedSemester(c, minSem, maxSem, recommendedSem, credits, semCredits);
                }
            }

            result.put(c.getId(), chosenSem);
            assignedSemesterByCourseId.put(c.getId(), chosenSem);
            semCredits.merge(chosenSem, credits, Integer::sum);
        }
        return result;
    }

    private boolean isValidAiPlacement(
            Course course,
            String strategy,
            Integer aiSem,
            int minSem,
            int maxSem,
            int credits,
            Map<Integer, Integer> semCredits) {
        if (aiSem == null || aiSem < minSem || aiSem > maxSem) {
            return false;
        }
        List<Integer> candidates = compatibleSemesters(course, minSem, maxSem);
        if (!candidates.contains(aiSem)) {
            return false;
        }
        if ("FAST_TRACK".equals(strategy) && isFinalCapstone(course) && candidates.contains(TOTAL_SEMESTERS)) {
            return aiSem == TOTAL_SEMESTERS;
        }
        int loadAfter = semCredits.getOrDefault(aiSem, 0) + credits;
        if ("FAST_TRACK".equals(strategy)) {
            if (!isFinalCapstone(course) && aiSem >= 7) {
                boolean hasPreInternshipRoom = candidates.stream()
                        .anyMatch(s -> s <= 6 && semCredits.getOrDefault(s, 0) + credits <= 36);
                if (hasPreInternshipRoom) {
                    return false;
                }
            }
            int hardCap = FAST_TRACK_MAX_CREDITS;
            if (loadAfter > hardCap) {
                return candidates.stream().noneMatch(s -> semCredits.getOrDefault(s, 0) + credits <= hardCap);
            }
        } else {
            int balancedCap = 35;
            if (loadAfter > balancedCap) {
                return candidates.stream().noneMatch(s -> semCredits.getOrDefault(s, 0) + credits <= balancedCap);
            }
        }
        return true;
    }

    private int computeYear4Credits(
            List<RoadmapItem> movableItems,
            Map<Long, Integer> placements,
            Map<Integer, Integer> fixedSemCredits) {
        int y4 = fixedSemCredits.getOrDefault(7, 0) + fixedSemCredits.getOrDefault(8, 0);
        for (RoadmapItem item : movableItems) {
            Course c = item.getCourse();
            if (c == null || c.getId() == null) continue;
            Integer sem = placements.get(c.getId());
            if (sem != null && (sem == 7 || sem == 8)) {
                y4 += (c.getCredits() != null ? c.getCredits() : 0);
            }
        }
        return y4;
    }

    private GeminiPacingPlan requestGeminiPacingPlan(
            Student student,
            String strategy,
            int currentSem,
            int futureStart,
            Map<Long, Integer> fixedSemesterByCourseId,
            List<RoadmapItem> orderedMovables,
            Map<Long, List<Course>> prereqMap,
            Map<Long, CurriculumCourse> curriculumByCourseId) {
        try {
            StringBuilder sb = new StringBuilder();
            sb.append("You are an SDU University academic advisor optimizing a student's remaining 8-semester degree roadmap.\n");
            sb.append("Always respond strictly in valid JSON (no markdown code fences) with this exact schema:\n");
            sb.append("{\"placements\":{\"COURSE_CODE\":semesterInteger},\"rationale\":\"1-2 concise English sentences summarizing how the plan balances season availability, prerequisites, and workload.\"}\n\n");
            sb.append("HARD CONSTRAINTS (NEVER VIOLATE):\n");
            sb.append("1. Remaining semesters allowed for movable courses: ").append(futureStart).append(" to ").append(TOTAL_SEMESTERS).append(".\n");
            sb.append("   Season mapping: Odd semesters (1,3,5,7) = FALL; Even semesters (2,4,6,8) = SPRING.\n");
            sb.append("2. Season lock: A course with season=FALL MUST ONLY be placed in an ODD semester (1,3,5,7). A course with season=SPRING MUST ONLY be placed in an EVEN semester (2,4,6,8). season=BOTH can go in any remaining semester.\n");
            sb.append("3. Prerequisites: Every prerequisite course must be in a strictly earlier semester (prereqSem < courseSem).\n");
            sb.append("4. Strategy objective: ");
            if ("FAST_TRACK".equals(strategy)) {
                sb.append("FAST_TRACK — Front-load eligible Fall/Spring courses into Semesters ").append(futureStart).append("–6 (up to 35-40 ECTS/term max) so Year 4 (Semesters 7–8) is as light as possible for an internship, while keeping final capstones (CSS479, INF420) in Semester 8 (Spring).\n");
            } else {
                sb.append("BALANCED — Distribute remaining courses evenly (target ≤ 30 ECTS/term, balanced difficulty) across remaining semesters, keeping courses close to their recommended curriculum semester and aligned with the student's career goal.\n");
            }
            sb.append("\nSTUDENT PROFILE:\n");
            sb.append("- Major: ").append(student.getMajor() != null ? student.getMajor().getName() : "Information Systems").append("\n");
            sb.append("- Career Goal: ").append(StringUtils.hasText(student.getCareerGoal()) ? student.getCareerGoal() : "Software & Information Systems Engineering").append("\n");
            sb.append("- Current Semester: ").append(currentSem).append("\n");

            sb.append("\nLOCKED / COMPLETED / ENROLLED COURSES (DO NOT MOVE):\n");
            Map<Long, String> codeById = new HashMap<>();
            if (student.getCompletedCourses() != null) {
                for (Course c : student.getCompletedCourses()) {
                    if (c != null && c.getId() != null) codeById.put(c.getId(), c.getCode());
                }
            }
            if (student.getEnrolledCourses() != null) {
                for (Course c : student.getEnrolledCourses()) {
                    if (c != null && c.getId() != null) codeById.put(c.getId(), c.getCode());
                }
            }
            for (RoadmapItem item : orderedMovables) {
                if (item.getCourse() != null && item.getCourse().getId() != null) {
                    codeById.put(item.getCourse().getId(), item.getCourse().getCode());
                }
            }
            for (Map.Entry<Long, Integer> entry : fixedSemesterByCourseId.entrySet()) {
                String code = codeById.get(entry.getKey());
                if (code != null) {
                    sb.append("- ").append(code).append(" => Sem ").append(entry.getValue()).append("\n");
                }
            }

            sb.append("\nMOVABLE COURSES TO PLACE (code | name | credits | season | difficulty/5 | type | recSem | prereqs):\n");
            for (RoadmapItem item : orderedMovables) {
                Course c = item.getCourse();
                if (c == null || c.getId() == null) continue;
                CurriculumCourse cc = curriculumByCourseId.get(c.getId());
                String type = cc != null && cc.getCourseType() != null ? cc.getCourseType() : "ELECTIVE";
                int recSem = cc != null && cc.getSemester() != null ? clampSemester(cc.getSemester()) : futureStart;
                String season = StringUtils.hasText(c.getSeason()) ? c.getSeason().toUpperCase(Locale.ROOT) : "BOTH";
                String prereqs = prereqMap.getOrDefault(c.getId(), List.of()).stream()
                        .map(Course::getCode)
                        .filter(Objects::nonNull)
                        .collect(Collectors.joining(","));
                if (prereqs.isEmpty()) prereqs = "none";
                sb.append("- ").append(c.getCode())
                        .append(" | ").append(c.getName())
                        .append(" | ").append(c.getCredits() != null ? c.getCredits() : 5).append(" ECTS")
                        .append(" | ").append(season)
                        .append(" | ").append(c.getDifficulty() != null ? c.getDifficulty() : 3).append("/5")
                        .append(" | ").append(type)
                        .append(" | Sem ").append(recSem)
                        .append(" | prereqs: ").append(prereqs)
                        .append("\n");
            }

            String rawReply = aiService.sendPrompt(sb.toString());
            return parseGeminiPacingPlan(rawReply);
        } catch (RuntimeException ex) {
            log.debug("Gemini pacing recommendation unavailable for student {}, using deterministic scheduler: {}",
                    student.getStudentId(), ex.getMessage());
            return null;
        }
    }

    private GeminiPacingPlan parseGeminiPacingPlan(String rawReply) {
        if (!StringUtils.hasText(rawReply)) {
            return null;
        }
        String trimmed = rawReply.trim();
        int firstBrace = trimmed.indexOf('{');
        int lastBrace = trimmed.lastIndexOf('}');
        if (firstBrace < 0 || lastBrace <= firstBrace) {
            return null;
        }
        String json = trimmed.substring(firstBrace, lastBrace + 1);
        try {
            Map<String, Object> root = objectMapper.readValue(json, new TypeReference<>() {});
            Object placementsObj = root.get("placements");
            Map<String, Integer> placements = new HashMap<>();
            if (placementsObj instanceof Map<?, ?> rawMap) {
                for (Map.Entry<?, ?> entry : rawMap.entrySet()) {
                    if (entry.getKey() == null || entry.getValue() == null) continue;
                    String code = String.valueOf(entry.getKey()).trim().toUpperCase(Locale.ROOT);
                    Integer sem = null;
                    if (entry.getValue() instanceof Number n) {
                        sem = n.intValue();
                    } else {
                        try {
                            sem = Integer.parseInt(String.valueOf(entry.getValue()).trim());
                        } catch (NumberFormatException ignored) {}
                    }
                    if (sem != null && sem >= 1 && sem <= TOTAL_SEMESTERS) {
                        placements.put(code, sem);
                    }
                }
            }
            String rationale = root.get("rationale") != null ? String.valueOf(root.get("rationale")).trim() : null;
            return new GeminiPacingPlan(placements, StringUtils.hasText(rationale) ? rationale : null);
        } catch (Exception ex) {
            log.debug("Failed to parse Gemini pacing JSON response: {}", ex.getMessage());
            return null;
        }
    }

    private record GeminiPacingPlan(Map<String, Integer> placements, String rationale) {
    }

    private String resolvePacingStrategy(Student student) {
        if (student != null && StringUtils.hasText(student.getPacingStrategy())) {
            String upper = student.getPacingStrategy().trim().toUpperCase(Locale.ROOT);
            if ("FAST_TRACK".equals(upper) || "BALANCED".equals(upper)) {
                return upper;
            }
        }
        return DEFAULT_PACING_STRATEGY;
    }

    private boolean isCourseCompleted(Student student, Long courseId) {
        if (student == null || courseId == null) {
            return false;
        }
        if (student.getCompletedCourses() != null
                && student.getCompletedCourses().stream().anyMatch(c -> c != null && courseId.equals(c.getId()))) {
            return true;
        }
        if (student.getId() != null) {
            for (CourseCompletion cc : courseCompletionRepository.findForStudent(student.getId())) {
                if (cc.getCourse() != null && courseId.equals(cc.getCourse().getId())) {
                    return true;
                }
            }
        }
        return false;
    }

    private List<RoadmapItem> topologicalSortItems(
            List<RoadmapItem> items,
            Map<Long, List<Course>> prereqMap,
            Map<Long, CurriculumCourse> curriculumByCourseId) {
        Set<Long> movableCourseIds = items.stream()
                .map(i -> i.getCourse().getId())
                .collect(Collectors.toSet());
        List<RoadmapItem> remaining = new ArrayList<>(items);
        remaining.sort(Comparator
                .comparingInt((RoadmapItem i) -> {
                    CurriculumCourse cc = curriculumByCourseId.get(i.getCourse().getId());
                    return cc != null && cc.getSemester() != null ? cc.getSemester() : 8;
                })
                .thenComparing(i -> i.getCourse().getCode()));

        List<RoadmapItem> result = new ArrayList<>();
        Set<Long> placed = new HashSet<>();
        while (!remaining.isEmpty()) {
            boolean progressed = false;
            var it = remaining.iterator();
            while (it.hasNext()) {
                RoadmapItem item = it.next();
                Long cid = item.getCourse().getId();
                boolean depsSatisfied = prereqMap.getOrDefault(cid, List.of()).stream()
                        .map(Course::getId)
                        .filter(movableCourseIds::contains)
                        .allMatch(placed::contains);
                if (depsSatisfied) {
                    result.add(item);
                    placed.add(cid);
                    it.remove();
                    progressed = true;
                }
            }
            if (!progressed) {
                result.addAll(remaining);
                break;
            }
        }
        return result;
    }

    private Map<Long, Integer> computeDownstreamDepths(
            Set<Long> movableIds,
            Map<Long, List<Course>> prereqMap) {
        Map<Long, List<Long>> dependents = new HashMap<>();
        for (Long courseId : movableIds) {
            for (Course req : prereqMap.getOrDefault(courseId, List.of())) {
                if (req != null && req.getId() != null && movableIds.contains(req.getId())) {
                    dependents.computeIfAbsent(req.getId(), k -> new ArrayList<>()).add(courseId);
                }
            }
        }
        Map<Long, Integer> depths = new HashMap<>();
        for (Long courseId : movableIds) {
            computeDepthMemo(courseId, dependents, depths, new HashSet<>());
        }
        return depths;
    }

    private int computeDepthMemo(
            Long courseId,
            Map<Long, List<Long>> dependents,
            Map<Long, Integer> depths,
            Set<Long> visiting) {
        if (depths.containsKey(courseId)) {
            return depths.get(courseId);
        }
        if (!visiting.add(courseId)) {
            return 0;
        }
        int maxChild = 0;
        for (Long depId : dependents.getOrDefault(courseId, List.of())) {
            maxChild = Math.max(maxChild, 1 + computeDepthMemo(depId, dependents, depths, visiting));
        }
        visiting.remove(courseId);
        depths.put(courseId, maxChild);
        return maxChild;
    }

    private Map<Long, Integer> computeLatestValidSemesters(
            List<RoadmapItem> movableItems,
            Map<Long, List<Course>> prereqMap,
            Set<Long> completedIds,
            Set<String> completedCodes) {
        Map<Long, Course> courseById = new HashMap<>();
        for (RoadmapItem item : movableItems) {
            Course c = item.getCourse();
            if (c != null && c.getId() != null) {
                courseById.put(c.getId(), c);
            }
        }
        Map<Long, List<Long>> dependents = new HashMap<>();
        for (Long cid : courseById.keySet()) {
            for (Course req : prereqMap.getOrDefault(cid, List.of())) {
                if (req == null || req.getId() == null) continue;
                if (CartService.isPrerequisiteSatisfied(req, completedIds, completedCodes)) continue;
                if (courseById.containsKey(req.getId())) {
                    dependents.computeIfAbsent(req.getId(), k -> new ArrayList<>()).add(cid);
                }
            }
        }
        Map<Long, Integer> memo = new HashMap<>();
        for (Long cid : courseById.keySet()) {
            computeLatestValidMemo(cid, courseById, dependents, memo, new HashSet<>());
        }
        return memo;
    }

    private int computeLatestValidMemo(
            Long courseId,
            Map<Long, Course> courseById,
            Map<Long, List<Long>> dependents,
            Map<Long, Integer> memo,
            Set<Long> visiting) {
        if (memo.containsKey(courseId)) {
            return memo.get(courseId);
        }
        if (!visiting.add(courseId)) {
            return TOTAL_SEMESTERS;
        }
        int limit = TOTAL_SEMESTERS;
        for (Long depId : dependents.getOrDefault(courseId, List.of())) {
            int depLatest = computeLatestValidMemo(depId, courseById, dependents, memo, visiting);
            limit = Math.min(limit, depLatest - 1);
        }
        visiting.remove(courseId);
        limit = Math.max(1, limit);

        Course course = courseById.get(courseId);
        int valid = limit;
        for (int s = limit; s >= 1; s--) {
            if (isSeasonCompatible(course, s)) {
                valid = s;
                break;
            }
        }
        memo.put(courseId, valid);
        return valid;
    }

    private List<Integer> compatibleSemesters(Course course, int minSem, int maxSem) {
        List<Integer> compatible = new ArrayList<>();
        for (int s = minSem; s <= maxSem; s++) {
            if (isSeasonCompatible(course, s)) {
                compatible.add(s);
            }
        }
        if (!compatible.isEmpty()) {
            return compatible;
        }
        List<Integer> all = new ArrayList<>();
        for (int s = minSem; s <= maxSem; s++) {
            all.add(s);
        }
        return all;
    }

    private int chooseBalancedSemester(
            Course course,
            int minSem,
            int maxSem,
            int recommendedSem,
            int credits,
            Map<Integer, Integer> semCredits) {
        List<Integer> candidates = compatibleSemesters(course, minSem, maxSem);
        List<Integer> withinTarget = candidates.stream()
                .filter(s -> semCredits.getOrDefault(s, 0) + credits <= MAX_RECOMMENDED_CREDITS)
                .toList();
        List<Integer> pool = withinTarget.isEmpty() ? candidates : withinTarget;

        int clampedRec = Math.min(maxSem, Math.max(minSem, recommendedSem));
        int bestSem = pool.get(0);
        int bestLoad = Integer.MAX_VALUE;
        int bestDistance = Integer.MAX_VALUE;

        for (int s : pool) {
            int load = semCredits.getOrDefault(s, 0);
            int distance = Math.abs(s - clampedRec);
            if (load < bestLoad
                    || (load == bestLoad && distance < bestDistance)
                    || (load == bestLoad && distance == bestDistance && s < bestSem)) {
                bestLoad = load;
                bestDistance = distance;
                bestSem = s;
            }
        }
        return bestSem;
    }

    private boolean isSeasonCompatible(Course course, int semester) {
        if (course == null || course.getSeason() == null || "BOTH".equalsIgnoreCase(course.getSeason())) {
            return true;
        }
        String semesterSeason = (semester % 2 == 1) ? "FALL" : "SPRING";
        return semesterSeason.equalsIgnoreCase(course.getSeason());
    }

    private boolean isFinalCapstone(Course course) {
        String code = course != null && course.getCode() != null ? course.getCode().toUpperCase(Locale.ROOT) : "";
        return "CSS479".equals(code) || "INF420".equals(code);
    }

    private int chooseFastTrackSemester(
            Course course,
            int minSem,
            int maxSem,
            int credits,
            Map<Integer, Integer> semCredits) {
        List<Integer> candidates = compatibleSemesters(course, minSem, maxSem);
        if (isFinalCapstone(course) && candidates.contains(TOTAL_SEMESTERS)) {
            return TOTAL_SEMESTERS;
        }

        // Pass 1: front-load into pre-internship semesters (<= 6) up to 36 ECTS
        for (int s : candidates) {
            if (s <= 6 && semCredits.getOrDefault(s, 0) + credits <= 36) {
                return s;
            }
        }

        // Pass 2: use remaining pre-internship capacity up to 40 ECTS (lightest first)
        Integer bestPreInternship = null;
        int bestPreLoad = Integer.MAX_VALUE;
        for (int s : candidates) {
            int load = semCredits.getOrDefault(s, 0);
            if (s <= 6 && load + credits <= FAST_TRACK_MAX_CREDITS && load < bestPreLoad) {
                bestPreLoad = load;
                bestPreInternship = s;
            }
        }
        if (bestPreInternship != null) {
            return bestPreInternship;
        }

        // Pass 3: earliest compatible semester under 30 ECTS
        for (int s : candidates) {
            if (semCredits.getOrDefault(s, 0) + credits <= MAX_RECOMMENDED_CREDITS) {
                return s;
            }
        }

        // Pass 4: lightest compatible semester
        int bestSem = candidates.get(0);
        int bestLoad = Integer.MAX_VALUE;
        for (int s : candidates) {
            int load = semCredits.getOrDefault(s, 0);
            if (load < bestLoad) {
                bestLoad = load;
                bestSem = s;
            }
        }
        return bestSem;
    }

    protected List<RoadmapItem> initializeDefaultRoadmap(Student student) {
        String studentId = student.getStudentId();
        int currentSem = clampSemester(student.getCurrentSemester() != null ? student.getCurrentSemester() : 1);

        Map<Long, CurriculumCourse> curriculumByCourseId = loadCurriculumByCourseId(student);
        List<CurriculumCourse> curriculumList = loadCurriculumList(student);
        Map<Long, List<Course>> prereqMap = loadPrerequisiteMap();

        Map<Long, RoadmapItem> placedByCourseId = new LinkedHashMap<>();
        Map<Integer, Integer> semesterCredits = new HashMap<>();

        if (student.getCompletedCourses() != null) {
            for (Course c : student.getCompletedCourses()) {
                if (c == null || c.getId() == null) continue;
                CurriculumCourse cc = curriculumByCourseId.get(c.getId());
                int sem = cc != null ? clampSemester(cc.getSemester()) : Math.max(1, currentSem - 1);
                if (sem > currentSem && currentSem > 1) {
                    sem = currentSem - 1;
                }
                addPlacement(placedByCourseId, semesterCredits, student, c, sem);
            }
        }

        if (student.getEnrolledCourses() != null) {
            for (Course c : student.getEnrolledCourses()) {
                if (c == null || c.getId() == null || placedByCourseId.containsKey(c.getId())) continue;
                addPlacement(placedByCourseId, semesterCredits, student, c, currentSem);
            }
        }

        List<CartItem> cartItems = cartItemRepository.findByStudent_StudentIdOrderByCourse_CodeAsc(studentId);
        int nextSem = Math.min(TOTAL_SEMESTERS, currentSem + 1);
        for (CartItem cartItem : cartItems) {
            Course c = cartItem.getCourse();
            if (c == null || c.getId() == null || placedByCourseId.containsKey(c.getId())) continue;
            addPlacement(placedByCourseId, semesterCredits, student, c, nextSem);
        }

        // Place remaining CORE courses in their recommended curriculum semester
        for (CurriculumCourse cc : curriculumList) {
            Course c = cc.getCourse();
            if (c == null || c.getId() == null || placedByCourseId.containsKey(c.getId())) continue;
            if ("CORE".equalsIgnoreCase(cc.getCourseType())) {
                int targetSem = clampSemester(cc.getSemester());
                addPlacement(placedByCourseId, semesterCredits, student, c, targetSem);
            }
        }

        // Fill remaining capacity in each semester (up to 30 ECTS) with prerequisite-valid career-aligned electives
        String careerGoal = student.getCareerGoal();
        List<CurriculumCourse> remainingElectives = curriculumList.stream()
                .filter(cc -> cc.getCourse() != null && cc.getCourse().getId() != null)
                .filter(cc -> !placedByCourseId.containsKey(cc.getCourse().getId()))
                .sorted(Comparator
                        .comparingInt((CurriculumCourse cc) -> cc.getSemester() != null ? cc.getSemester() : 6)
                        .thenComparingInt(cc -> matchesCareerGoal(cc.getCourse(), careerGoal) ? 0 : 1)
                        .thenComparing(cc -> cc.getCourse().getCode()))
                .toList();

        for (CurriculumCourse cc : remainingElectives) {
            Course c = cc.getCourse();
            int credits = c.getCredits() != null ? c.getCredits() : 5;
            int targetSem = clampSemester(cc.getSemester());
            if (!arePrereqsPlacedBefore(c.getId(), targetSem, prereqMap, placedByCourseId)) {
                continue;
            }
            int currentLoad = semesterCredits.getOrDefault(targetSem, 0);
            if (currentLoad + credits <= MAX_RECOMMENDED_CREDITS) {
                addPlacement(placedByCourseId, semesterCredits, student, c, targetSem);
            }
        }

        // Ensure every semester 1..8 has at least one course if catalog courses exist
        for (int sem = 1; sem <= TOTAL_SEMESTERS; sem++) {
            final int s = sem;
            boolean emptySem = placedByCourseId.values().stream().noneMatch(item -> item.getSemester() == s);
            if (emptySem) {
                Course fallback = null;
                for (CurriculumCourse cc : remainingElectives) {
                    Course c = cc.getCourse();
                    if (!placedByCourseId.containsKey(c.getId())
                            && arePrereqsPlacedBefore(c.getId(), s, prereqMap, placedByCourseId)) {
                        if (isSeasonCompatible(c, s)) {
                            addPlacement(placedByCourseId, semesterCredits, student, c, s);
                            fallback = null;
                            break;
                        }
                        if (fallback == null) {
                            fallback = c;
                        }
                    }
                }
                if (fallback != null) {
                    addPlacement(placedByCourseId, semesterCredits, student, fallback, s);
                }
            }
        }

        if (placedByCourseId.isEmpty()) {
            return List.of();
        }
        return roadmapItemRepository.saveAll(placedByCourseId.values());
    }

    private boolean arePrereqsPlacedBefore(
            Long courseId,
            int targetSemester,
            Map<Long, List<Course>> prereqMap,
            Map<Long, RoadmapItem> placedByCourseId) {
        List<Course> reqs = prereqMap.getOrDefault(courseId, List.of());
        for (Course req : reqs) {
            if (req == null || req.getId() == null) continue;
            RoadmapItem reqItem = placedByCourseId.get(req.getId());
            if (reqItem == null || clampSemester(reqItem.getSemester()) >= targetSemester) {
                return false;
            }
        }
        return true;
    }

    protected RoadmapBoardDto buildBoard(
            Student student,
            List<RoadmapItem> items,
            String pacingStrategy,
            String pacingSummary) {

        Map<Long, CurriculumCourse> curriculumByCourseId = loadCurriculumByCourseId(student);
        Map<Long, List<Course>> prereqMap = loadPrerequisiteMap();

        Set<Long> completedIds = resolveCompletedCourseIds(student);
        Set<String> completedCodes = resolveCompletedCourseCodes(student);
        Set<Long> enrolledIds = student.getEnrolledCourses() == null
                ? Set.of()
                : student.getEnrolledCourses().stream()
                        .filter(Objects::nonNull)
                        .map(Course::getId)
                        .filter(Objects::nonNull)
                        .collect(Collectors.toSet());

        Map<Long, Integer> placedSemesterByCourseId = new HashMap<>();
        for (RoadmapItem item : items) {
            if (item.getCourse() != null && item.getCourse().getId() != null) {
                placedSemesterByCourseId.put(item.getCourse().getId(), clampSemester(item.getSemester()));
            }
        }

        Map<Integer, List<RoadmapItem>> itemsBySemester = new HashMap<>();
        for (int s = 1; s <= TOTAL_SEMESTERS; s++) {
            itemsBySemester.put(s, new ArrayList<>());
        }
        for (RoadmapItem item : items) {
            int sem = clampSemester(item.getSemester());
            itemsBySemester.get(sem).add(item);
        }

        List<RoadmapSemesterDto> semesterDtos = new ArrayList<>();
        int totalCreditsAll = 0;
        int totalCoursesAll = 0;
        int totalPrereqConflicts = 0;
        int totalSeasonConflicts = 0;
        int overloadedCount = 0;

        for (int sem = 1; sem <= TOTAL_SEMESTERS; sem++) {
            String semesterSeason = (sem % 2 == 1) ? "FALL" : "SPRING";
            String seasonDisplay = (sem % 2 == 1) ? "Fall" : "Spring";
            List<RoadmapItem> semItems = itemsBySemester.get(sem).stream()
                    .filter(i -> i.getCourse() != null)
                    .sorted(Comparator.comparing(i -> i.getCourse().getCode()))
                    .toList();

            List<RoadmapCourseCardDto> cards = new ArrayList<>();
            int semCredits = 0;
            int semPrereqConflicts = 0;
            int semSeasonConflicts = 0;

            for (RoadmapItem item : semItems) {
                Course course = item.getCourse();
                int credits = course.getCredits() != null ? course.getCredits() : 0;
                int difficulty = course.getDifficulty() != null ? course.getDifficulty() : 3;
                CurriculumCourse cc = curriculumByCourseId.get(course.getId());
                String courseType = cc != null && cc.getCourseType() != null ? cc.getCourseType() : "ELECTIVE";
                String category = resolveCourseCategory(course.getCode(), courseType);
                String courseSeason = course.getSeason() != null && !course.getSeason().isBlank()
                        ? course.getSeason().toUpperCase(Locale.ROOT)
                        : "BOTH";
                String status = completedIds.contains(course.getId()) ? "COMPLETED"
                        : (enrolledIds.contains(course.getId()) ? "ENROLLED" : "PLANNED");

                List<Course> reqs = prereqMap.getOrDefault(course.getId(), List.of());
                List<String> reqCodes = reqs.stream().map(Course::getCode).toList();
                List<String> violatedPrereqs = new ArrayList<>();
                if (!"COMPLETED".equals(status)) {
                    for (Course req : reqs) {
                        if (req == null || req.getId() == null) continue;
                        if (CartService.isPrerequisiteSatisfied(req, completedIds, completedCodes)) {
                            if (completedIds.contains(req.getId())) {
                                Integer reqSem = placedSemesterByCourseId.get(req.getId());
                                if (reqSem != null && reqSem >= sem) {
                                    violatedPrereqs.add(req.getCode());
                                }
                            }
                            continue;
                        }
                        Integer reqSem = placedSemesterByCourseId.get(req.getId());
                        if (reqSem == null || reqSem >= sem) {
                            violatedPrereqs.add(req.getCode());
                        }
                    }
                }
                boolean prereqViolation = !violatedPrereqs.isEmpty();
                if (prereqViolation) semPrereqConflicts++;

                boolean seasonMismatch = false;
                String seasonWarning = null;
                if (!"COMPLETED".equals(status)
                        && !"BOTH".equalsIgnoreCase(courseSeason)
                        && !courseSeason.equalsIgnoreCase(semesterSeason)) {
                    seasonMismatch = true;
                    String offeringLabel = "FALL".equalsIgnoreCase(courseSeason) ? "Fall" : "Spring";
                    seasonWarning = course.getCode() + " is offered only in " + offeringLabel
                            + " (Semester " + sem + " is " + seasonDisplay + ")";
                    semSeasonConflicts++;
                }

                semCredits += credits;
                cards.add(new RoadmapCourseCardDto(
                        course.getId(),
                        course.getCode(),
                        course.getName(),
                        credits,
                        difficulty,
                        courseType,
                        category,
                        courseSeason,
                        status,
                        sem,
                        reqCodes,
                        prereqViolation,
                        violatedPrereqs,
                        seasonMismatch,
                        seasonWarning
                ));
            }

            boolean overloaded = semCredits > MAX_RECOMMENDED_CREDITS;
            String workloadState = overloaded ? "Overload" : (semCredits < 15 ? "Light" : "Balanced");
            if (overloaded) overloadedCount++;

            totalCreditsAll += semCredits;
            totalCoursesAll += cards.size();
            totalPrereqConflicts += semPrereqConflicts;
            totalSeasonConflicts += semSeasonConflicts;

            semesterDtos.add(new RoadmapSemesterDto(
                    sem,
                    "Semester " + sem + " (" + seasonDisplay + ")",
                    semesterSeason,
                    semCredits,
                    workloadState,
                    overloaded,
                    semPrereqConflicts,
                    semSeasonConflicts,
                    cards
            ));
        }

        return new RoadmapBoardDto(
                semesterDtos,
                totalCreditsAll,
                totalCoursesAll,
                totalPrereqConflicts,
                totalSeasonConflicts,
                overloadedCount,
                pacingStrategy,
                pacingSummary
        );
    }

    private Set<Long> resolveCompletedCourseIds(Student student) {
        Set<Long> ids = new HashSet<>();
        if (student == null) {
            return ids;
        }
        if (student.getCompletedCourses() != null) {
            student.getCompletedCourses().stream()
                    .filter(Objects::nonNull)
                    .map(Course::getId)
                    .filter(Objects::nonNull)
                    .forEach(ids::add);
        }
        if (student.getId() != null) {
            for (CourseCompletion cc : courseCompletionRepository.findForStudent(student.getId())) {
                if (cc.getCourse() != null && cc.getCourse().getId() != null) {
                    ids.add(cc.getCourse().getId());
                }
            }
        }
        return ids;
    }

    private Set<String> resolveCompletedCourseCodes(Student student) {
        Set<String> codes = new HashSet<>();
        if (student == null) {
            return codes;
        }
        if (student.getCompletedCourses() != null) {
            student.getCompletedCourses().stream()
                    .filter(Objects::nonNull)
                    .map(Course::getCode)
                    .filter(Objects::nonNull)
                    .map(code -> code.toUpperCase(Locale.ROOT))
                    .forEach(codes::add);
        }
        if (student.getId() != null) {
            for (CourseCompletion cc : courseCompletionRepository.findForStudent(student.getId())) {
                if (cc.getCourse() != null && cc.getCourse().getCode() != null) {
                    codes.add(cc.getCourse().getCode().toUpperCase(Locale.ROOT));
                }
            }
        }
        return codes;
    }

    private void addPlacement(
            Map<Long, RoadmapItem> placedByCourseId,
            Map<Integer, Integer> semesterCredits,
            Student student,
            Course course,
            int semester) {
        int clamped = clampSemester(semester);
        placedByCourseId.put(course.getId(), new RoadmapItem(student, course, clamped));
        int credits = course.getCredits() != null ? course.getCredits() : 0;
        semesterCredits.merge(clamped, credits, Integer::sum);
    }

    protected int clampSemester(Integer semester) {
        if (semester == null || semester < 1) return 1;
        return Math.min(TOTAL_SEMESTERS, semester);
    }

    protected List<CurriculumCourse> loadCurriculumList(Student student) {
        if (student.getMajor() == null || student.getCatalogYear() == null) {
            return List.of();
        }
        return curriculumCourseRepository.findByMajor_CodeAndCatalogYearOrderBySemesterAsc(
                student.getMajor().getCode(), student.getCatalogYear());
    }

    protected Map<Long, CurriculumCourse> loadCurriculumByCourseId(Student student) {
        Map<Long, CurriculumCourse> map = new HashMap<>();
        for (CurriculumCourse cc : loadCurriculumList(student)) {
            if (cc.getCourse() != null && cc.getCourse().getId() != null) {
                map.put(cc.getCourse().getId(), cc);
            }
        }
        return map;
    }

    protected Map<Long, List<Course>> loadPrerequisiteMap() {
        return prerequisiteRepository.findAllWithCourses().stream()
                .filter(p -> p.getCourse() != null && p.getPrerequisiteCourse() != null)
                .collect(Collectors.groupingBy(
                        p -> p.getCourse().getId(),
                        Collectors.mapping(Prerequisite::getPrerequisiteCourse, Collectors.toList())
                ));
    }

    private String resolveCourseCategory(String code, String courseType) {
        if ("GENERAL".equalsIgnoreCase(courseType)) {
            return "GENERAL";
        }
        if (code != null && code.toUpperCase(Locale.ROOT).startsWith("MDE")) {
            return "GENERAL";
        }
        if ("CORE".equalsIgnoreCase(courseType)) {
            return "CORE";
        }
        return "ELECTIVE";
    }

    private boolean matchesCareerGoal(Course course, String careerGoal) {
        if (!StringUtils.hasText(careerGoal)) {
            return false;
        }
        String goalLower = careerGoal.toLowerCase(Locale.ROOT);
        String text = ((course.getName() != null ? course.getName() : "") + " "
                + (course.getDescription() != null ? course.getDescription() : "")).toLowerCase(Locale.ROOT);
        for (String token : goalLower.split("[\\s,/;&-]+")) {
            if (token.length() >= 3
                    && !Set.of("and", "the", "for", "with", "into", "from").contains(token)
                    && text.contains(token)) {
                return true;
            }
        }
        return false;
    }

    @Transactional(readOnly = true)
    public CurriculumGraphDto getFullCurriculumGraph(String studentId) {
        Student student = studentRepository.findByStudentId(studentId)
                .orElseThrow(() -> new IllegalArgumentException("Student not found: " + studentId));
        RoadmapBoardDto board = getRoadmap(studentId);
        Map<Long, RoadmapCourseCardDto> cardById = new LinkedHashMap<>();
        for (RoadmapSemesterDto sem : board.semesters()) {
            for (RoadmapCourseCardDto card : sem.courses()) {
                cardById.put(card.courseId(), card);
            }
        }

        Map<Long, List<Course>> prereqMap = loadPrerequisiteMap();
        Set<Long> graphIds = cardById.keySet();
        Map<Long, Integer> depths = computeDownstreamDepths(graphIds, prereqMap);

        // Compute transitive downstream unlock counts and edges
        Map<Long, List<Long>> directDependents = new HashMap<>();
        List<PrerequisiteGraphEdgeDto> edges = new ArrayList<>();
        for (Long cid : graphIds) {
            RoadmapCourseCardDto targetCard = cardById.get(cid);
            for (Course req : prereqMap.getOrDefault(cid, List.of())) {
                if (req != null && graphIds.contains(req.getId())) {
                    directDependents.computeIfAbsent(req.getId(), k -> new ArrayList<>()).add(cid);
                    edges.add(new PrerequisiteGraphEdgeDto(req.getCode(), targetCard.code()));
                }
            }
        }

        // Longest chain trace -> criticalPathIds
        int maxDepth = depths.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        Set<Long> criticalIds = new HashSet<>();
        List<String> criticalCodes = new ArrayList<>();
        Long currentCritical = cardById.values().stream()
                .filter(c -> depths.getOrDefault(c.courseId(), 0) == maxDepth)
                .min(Comparator.comparingInt(RoadmapCourseCardDto::semester).thenComparing(RoadmapCourseCardDto::code))
                .map(RoadmapCourseCardDto::courseId)
                .orElse(null);
        while (currentCritical != null && criticalIds.add(currentCritical)) {
            RoadmapCourseCardDto c = cardById.get(currentCritical);
            if (c != null) criticalCodes.add(c.code());
            int curDepth = depths.getOrDefault(currentCritical, 0);
            if (curDepth <= 0) break;
            currentCritical = directDependents.getOrDefault(currentCritical, List.of()).stream()
                    .filter(nextId -> depths.getOrDefault(nextId, 0) == curDepth - 1)
                    .min(Comparator.comparing(id -> cardById.get(id).code()))
                    .orElse(null);
        }

        List<CurriculumGraphNodeDto> nodes = cardById.values().stream()
                .map(card -> new CurriculumGraphNodeDto(
                        card.courseId(),
                        card.code(),
                        card.name(),
                        card.credits(),
                        card.semester(),
                        card.difficulty(),
                        card.courseType(),
                        card.status(),
                        countTransitiveDependents(card.courseId(), directDependents),
                        criticalIds.contains(card.courseId())
                ))
                .sorted(Comparator.comparingInt(CurriculumGraphNodeDto::semester).thenComparing(CurriculumGraphNodeDto::code))
                .toList();

        return new CurriculumGraphDto(nodes, edges, criticalCodes, nodes.size());
    }

    private int countTransitiveDependents(Long rootId, Map<Long, List<Long>> directDependents) {
        Set<Long> visited = new HashSet<>();
        List<Long> queue = new ArrayList<>(directDependents.getOrDefault(rootId, List.of()));
        int idx = 0;
        while (idx < queue.size()) {
            Long next = queue.get(idx++);
            if (visited.add(next)) {
                queue.addAll(directDependents.getOrDefault(next, List.of()));
            }
        }
        return visited.size();
    }
}
