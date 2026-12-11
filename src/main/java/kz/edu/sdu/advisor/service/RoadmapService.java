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
import kz.edu.sdu.advisor.model.dto.CurriculumGapCourseDto;
import kz.edu.sdu.advisor.model.dto.CurriculumGraphDto;
import kz.edu.sdu.advisor.model.dto.CurriculumGraphNodeDto;
import kz.edu.sdu.advisor.model.dto.CustomRoadmapPreviewDto;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Builds and persists the student's 8-semester degree roadmap (US-18).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RoadmapService {

    public static final int TOTAL_SEMESTERS = 8;
    public static final int TARGET_DEGREE_CREDITS = 240;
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
        String summary;
        if ("FAST_TRACK".equals(activeStrategy)) {
            summary = "Fast-track applied: core and eligible courses front-loaded into earlier semesters to free up Year 4 (Semesters 7–8) for an internship.";
        } else if ("CUSTOM_AI".equals(activeStrategy)) {
            summary = "Custom AI strategy active: personalized semester distribution validated for zero season or prerequisite conflicts.";
        } else {
            summary = "Balanced 4-year distribution aligned with your curriculum.";
        }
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

    @Transactional(readOnly = true)
    public CustomRoadmapPreviewDto previewCustomAiStrategy(String studentId, String title, String goal) {
        if (!StringUtils.hasText(goal)) {
            throw new IllegalArgumentException("Please describe your roadmap goal or constraints.");
        }
        String safeTitle = StringUtils.hasText(title) ? title.trim() : "Custom AI Roadmap";
        String safeGoal = goal.trim();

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
        Set<Long> enrolledIds = resolveEnrolledCourseIds(student);

        Map<Long, CurriculumCourse> curriculumByCourseId = loadCurriculumByCourseId(student);
        Map<Long, List<Course>> prereqMap = loadPrerequisiteMap();

        Map<Long, Integer> originalSemByCourseId = new HashMap<>();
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
            originalSemByCourseId.put(c.getId(), sem);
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

        GeminiPacingPlan aiPlan = orderedMovables.isEmpty()
                ? null
                : requestCustomGeminiPacingPlan(student, safeGoal, currentSem, futureStart,
                        fixedSemesterByCourseId, orderedMovables, prereqMap, curriculumByCourseId);

        Map<String, Integer> goalFallbackSuggestions = buildCustomGoalFallbackPlacements(
                safeGoal, futureStart, orderedMovables, curriculumByCourseId, prereqMap,
                latestValidSemesters, completedIds, completedCodes, fixedSemesterByCourseId, fixedSemCredits);

        Map<String, Integer> aiSuggestions = (aiPlan != null && !aiPlan.placements().isEmpty())
                ? aiPlan.placements()
                : goalFallbackSuggestions;

        Map<Long, Integer> chosenByCourseId = computeDeterministicPlacements(
                "CUSTOM_AI",
                futureStart,
                fixedSemesterByCourseId,
                fixedSemCredits,
                orderedMovables,
                prereqMap,
                curriculumByCourseId,
                latestValidSemesters,
                completedIds,
                completedCodes,
                aiSuggestions
        );

        Map<Integer, List<RoadmapItem>> previewBySem = new HashMap<>();
        for (int s = 1; s <= TOTAL_SEMESTERS; s++) {
            previewBySem.put(s, new ArrayList<>());
        }
        Map<Long, Integer> allPlacements = new LinkedHashMap<>();
        int movedCount = 0;

        for (RoadmapItem item : currentItems) {
            Course c = item.getCourse();
            if (c == null || c.getId() == null) continue;
            int newSem = chosenByCourseId.containsKey(c.getId())
                    ? chosenByCourseId.get(c.getId())
                    : clampSemester(item.getSemester());
            allPlacements.put(c.getId(), newSem);
            previewBySem.get(newSem).add(new RoadmapItem(student, c, newSem));
            Integer prevSem = originalSemByCourseId.get(c.getId());
            if (prevSem != null && prevSem != newSem) {
                movedCount++;
            }
        }

        List<RoadmapItem> previewItems = new ArrayList<>();
        previewBySem.values().forEach(previewItems::addAll);
        RoadmapBoardDto board = buildBoard(student, previewItems, "CUSTOM_AI", safeGoal);

        List<CustomRoadmapPreviewDto.SemesterPreview> semesterPreviews = new ArrayList<>();
        for (RoadmapSemesterDto semDto : board.semesters()) {
            List<String> codes = new ArrayList<>();
            List<String> movedIn = new ArrayList<>();
            for (RoadmapCourseCardDto card : semDto.courses()) {
                codes.add(card.code());
                Integer prevSem = originalSemByCourseId.get(card.courseId());
                if (prevSem != null && prevSem != semDto.semester()) {
                    movedIn.add(card.code());
                }
            }
            semesterPreviews.add(new CustomRoadmapPreviewDto.SemesterPreview(
                    semDto.semester(),
                    semDto.season(),
                    semDto.totalCredits(),
                    codes,
                    movedIn
            ));
        }

        String rationale = (aiPlan != null && StringUtils.hasText(aiPlan.rationale()))
                ? aiPlan.rationale()
                : "Generated a season-valid, prerequisite-safe custom plan tailored to: " + safeGoal;

        return new CustomRoadmapPreviewDto(
                safeTitle,
                safeGoal,
                rationale,
                movedCount,
                board.totalCredits(),
                board.seasonConflictCount(),
                board.prerequisiteConflictCount(),
                semesterPreviews,
                allPlacements
        );
    }

    @Transactional
    public RoadmapBoardDto applyCustomAiStrategy(
            String studentId,
            String title,
            String goal,
            Map<Long, Integer> requestedPlacements) {
        String safeTitle = StringUtils.hasText(title) ? title.trim() : "Custom AI Strategy";
        String safeGoal = StringUtils.hasText(goal) ? goal.trim() : "Personalized AI roadmap plan";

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
        Set<Long> enrolledIds = resolveEnrolledCourseIds(student);
        Map<Long, CurriculumCourse> curriculumByCourseId = loadCurriculumByCourseId(student);
        Map<Long, List<Course>> prereqMap = loadPrerequisiteMap();

        Map<Long, Integer> fixedSemesterByCourseId = new HashMap<>();
        Map<Integer, Integer> fixedSemCredits = new HashMap<>();
        for (int s = 1; s <= TOTAL_SEMESTERS; s++) {
            fixedSemCredits.put(s, 0);
        }

        Map<String, Integer> requestedByCode = new HashMap<>();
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
                if (requestedPlacements != null && requestedPlacements.containsKey(c.getId()) && c.getCode() != null) {
                    requestedByCode.put(c.getCode().toUpperCase(Locale.ROOT), requestedPlacements.get(c.getId()));
                }
            }
        }

        List<RoadmapItem> orderedMovables = topologicalSortItems(movableItems, prereqMap, curriculumByCourseId);
        Map<Long, Integer> latestValidSemesters = computeLatestValidSemesters(
                orderedMovables, prereqMap, completedIds, completedCodes);

        Map<Long, Integer> chosenByCourseId = computeDeterministicPlacements(
                "CUSTOM_AI",
                futureStart,
                fixedSemesterByCourseId,
                fixedSemCredits,
                orderedMovables,
                prereqMap,
                curriculumByCourseId,
                latestValidSemesters,
                completedIds,
                completedCodes,
                requestedByCode
        );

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
        student.setPacingStrategy("CUSTOM_AI");
        studentRepository.save(student);

        List<RoadmapItem> updatedItems = roadmapItemRepository.findByStudent_StudentIdOrderBySemesterAscCourse_CodeAsc(studentId);
        return buildBoard(student, updatedItems, "CUSTOM_AI",
                "Custom AI Strategy (" + safeTitle + "): " + safeGoal);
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
        } else if ("CUSTOM_AI".equals(strategy)) {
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

    private GeminiPacingPlan requestCustomGeminiPacingPlan(
            Student student,
            String customGoal,
            int currentSem,
            int futureStart,
            Map<Long, Integer> fixedSemesterByCourseId,
            List<RoadmapItem> orderedMovables,
            Map<Long, List<Course>> prereqMap,
            Map<Long, CurriculumCourse> curriculumByCourseId) {
        try {
            StringBuilder sb = new StringBuilder();
            sb.append("You are an SDU University academic advisor creating a personalized 8-semester degree roadmap strategy.\n");
            sb.append("Always respond strictly in valid JSON (no markdown code fences) with this exact schema:\n");
            sb.append("{\"placements\":{\"COURSE_CODE\":semesterInteger},\"rationale\":\"1-2 concise English sentences summarizing how the custom roadmap meets the student's goal with zero conflicts.\"}\n\n");
            sb.append("STUDENT'S CUSTOM GOAL & CONSTRAINTS:\n").append(customGoal).append("\n\n");
            sb.append("HARD CONSTRAINTS (NEVER VIOLATE):\n");
            sb.append("1. Remaining semesters allowed for movable courses: ").append(futureStart).append(" to ").append(TOTAL_SEMESTERS).append(".\n");
            sb.append("   Season mapping: Odd semesters (1,3,5,7) = FALL; Even semesters (2,4,6,8) = SPRING.\n");
            sb.append("2. Season lock: course season=FALL MUST ONLY be in ODD semesters (1,3,5,7); season=SPRING MUST ONLY be in EVEN semesters (2,4,6,8); season=BOTH fits any semester.\n");
            sb.append("3. Prerequisites: Every prerequisite course must be in a strictly earlier semester (prereqSem < courseSem).\n");
            sb.append("4. Keep semester totals realistic (ideally ≤ 30 ECTS, hard cap 40 ECTS) and final capstones (CSS479, INF420) in Semester 8.\n");
            sb.append("\nSTUDENT PROFILE:\n");
            sb.append("- Major: ").append(student.getMajor() != null ? student.getMajor().getName() : "Information Systems").append("\n");
            sb.append("- Career Goal: ").append(StringUtils.hasText(student.getCareerGoal()) ? student.getCareerGoal() : "Software Engineering").append("\n");
            sb.append("- Current Semester: ").append(currentSem).append("\n\n");

            sb.append("MOVABLE COURSES TO PLACE (code | name | credits | season | difficulty/5 | type | currentSem | prereqs):\n");
            for (RoadmapItem item : orderedMovables) {
                Course c = item.getCourse();
                if (c == null || c.getId() == null) continue;
                CurriculumCourse cc = curriculumByCourseId.get(c.getId());
                String type = cc != null && cc.getCourseType() != null ? cc.getCourseType() : "ELECTIVE";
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
                        .append(" | Sem ").append(clampSemester(item.getSemester()))
                        .append(" | prereqs: ").append(prereqs)
                        .append("\n");
            }

            String rawReply = aiService.sendPrompt(sb.toString());
            return parseGeminiPacingPlan(rawReply);
        } catch (RuntimeException ex) {
            log.debug("Custom Gemini roadmap recommendation unavailable for student {}, using goal-aware fallback: {}",
                    student.getStudentId(), ex.getMessage());
            return null;
        }
    }

    private Map<String, Integer> buildCustomGoalFallbackPlacements(
            String goal,
            int futureStart,
            List<RoadmapItem> orderedMovables,
            Map<Long, CurriculumCourse> curriculumByCourseId,
            Map<Long, List<Course>> prereqMap,
            Map<Long, Integer> latestValidSemesters,
            Set<Long> completedIds,
            Set<String> completedCodes,
            Map<Long, Integer> fixedSemesterByCourseId,
            Map<Integer, Integer> fixedSemCredits) {
        String lower = goal.toLowerCase(Locale.ROOT);
        Set<Integer> lightSemesters = new HashSet<>();
        Matcher semMatcher = Pattern.compile("(?:sem(?:ester)?\\s*(\\d))").matcher(lower);
        while (semMatcher.find()) {
            int s = Integer.parseInt(semMatcher.group(1));
            if (s >= futureStart && s <= TOTAL_SEMESTERS) {
                lightSemesters.add(s);
            }
        }
        if (lower.contains("year 4") || lower.contains("internship")) {
            if (7 >= futureStart) lightSemesters.add(7);
            if (8 >= futureStart) lightSemesters.add(8);
        }
        int lightCap = 20;
        Matcher ectsMatcher = Pattern.compile("(\\d{2})\\s*ects").matcher(lower);
        if (ectsMatcher.find()) {
            int parsed = Integer.parseInt(ectsMatcher.group(1));
            if (parsed >= 10 && parsed <= 30) {
                lightCap = parsed;
            }
        }

        Map<Long, Integer> assigned = new HashMap<>(fixedSemesterByCourseId);
        Map<Integer, Integer> semCredits = new HashMap<>(fixedSemCredits);
        Map<String, Integer> result = new HashMap<>();

        for (RoadmapItem item : orderedMovables) {
            Course c = item.getCourse();
            if (c == null || c.getId() == null) continue;
            int credits = c.getCredits() != null ? c.getCredits() : 5;
            int minSem = futureStart;
            for (Course req : prereqMap.getOrDefault(c.getId(), List.of())) {
                if (req == null || req.getId() == null) continue;
                if (CartService.isPrerequisiteSatisfied(req, completedIds, completedCodes)) continue;
                Integer reqSem = assigned.get(req.getId());
                if (reqSem != null) {
                    minSem = Math.max(minSem, Math.min(TOTAL_SEMESTERS, reqSem + 1));
                }
            }
            int maxSem = Math.max(minSem, latestValidSemesters.getOrDefault(c.getId(), TOTAL_SEMESTERS));
            List<Integer> candidates = compatibleSemesters(c, minSem, maxSem);
            int chosen = candidates.get(0);

            if (isFinalCapstone(c) && candidates.contains(TOTAL_SEMESTERS)) {
                chosen = TOTAL_SEMESTERS;
            } else if (!lightSemesters.isEmpty()) {
                int bestScore = Integer.MAX_VALUE;
                for (int s : candidates) {
                    int load = semCredits.getOrDefault(s, 0);
                    int cap = lightSemesters.contains(s) ? lightCap : 35;
                    int overCapPenalty = (load + credits > cap) ? 500 : 0;
                    int lightPenalty = lightSemesters.contains(s) ? 100 : 0;
                    int score = overCapPenalty + lightPenalty + load;
                    if (score < bestScore) {
                        bestScore = score;
                        chosen = s;
                    }
                }
            } else {
                CurriculumCourse cc = curriculumByCourseId.get(c.getId());
                int recSem = cc != null && cc.getSemester() != null ? clampSemester(cc.getSemester()) : minSem;
                chosen = chooseBalancedSemester(c, minSem, maxSem, recSem, credits, semCredits);
            }

            assigned.put(c.getId(), chosen);
            semCredits.merge(chosen, credits, Integer::sum);
            if (c.getCode() != null) {
                result.put(c.getCode().toUpperCase(Locale.ROOT), chosen);
            }
        }
        return result;
    }

    private Set<Long> resolveEnrolledCourseIds(Student student) {
        if (student == null || student.getEnrolledCourses() == null) {
            return Set.of();
        }
        return student.getEnrolledCourses().stream()
                .filter(Objects::nonNull)
                .map(Course::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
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
            if ("FAST_TRACK".equals(upper) || "BALANCED".equals(upper) || "CUSTOM_AI".equals(upper)) {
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
        boolean hasCurriculum = !curriculumByCourseId.isEmpty();

        List<CourseCompletion> completions = student.getId() != null
                ? courseCompletionRepository.findForStudent(student.getId())
                : List.of();
        Map<String, Integer> termToSemIndex = buildTermIndexMap(completions, currentSem);

        Map<Long, Course> completedCourseMap = new LinkedHashMap<>();
        Map<Long, Integer> completedSemByCourseId = new HashMap<>();
        if (student.getCompletedCourses() != null) {
            for (Course c : student.getCompletedCourses()) {
                if (c != null && c.getId() != null) {
                    completedCourseMap.put(c.getId(), c);
                }
            }
        }
        for (CourseCompletion cc : completions) {
            Course c = cc.getCourse();
            if (c != null && c.getId() != null) {
                completedCourseMap.putIfAbsent(c.getId(), c);
                if (StringUtils.hasText(cc.getSemesterTaken())) {
                    Integer mappedSem = termToSemIndex.get(cc.getSemesterTaken().trim());
                    if (mappedSem != null) {
                        completedSemByCourseId.put(c.getId(), mappedSem);
                    }
                }
            }
        }

        Set<Long> completedIds = completedCourseMap.keySet();
        Set<String> completedCodes = completedCourseMap.values().stream()
                .map(Course::getCode)
                .filter(Objects::nonNull)
                .map(code -> code.toUpperCase(Locale.ROOT))
                .collect(Collectors.toSet());

        Map<Long, RoadmapItem> placedByCourseId = new LinkedHashMap<>();
        Map<Integer, Integer> semesterCredits = new HashMap<>();

        // Place ALL completed courses (including imported legacy/non-handbook transcript courses) into their factual past semesters
        int maxCompletedSem = 0;
        for (Course c : completedCourseMap.values()) {
            Integer recordedSem = completedSemByCourseId.get(c.getId());
            int sem;
            if (recordedSem != null) {
                sem = clampSemester(recordedSem);
            } else {
                CurriculumCourse cc = curriculumByCourseId.get(c.getId());
                sem = cc != null ? clampSemester(cc.getSemester()) : Math.max(1, currentSem - 1);
                if (sem > currentSem && currentSem > 1) {
                    sem = currentSem - 1;
                }
            }
            maxCompletedSem = Math.max(maxCompletedSem, sem);
            addPlacement(placedByCourseId, semesterCredits, student, c, sem);
        }

        boolean hasLegacyTranscriptCourses = hasCurriculum
                && completedCourseMap.values().stream().anyMatch(c -> !curriculumByCourseId.containsKey(c.getId()));
        boolean hasEnrolled = student.getEnrolledCourses() != null && !student.getEnrolledCourses().isEmpty();

        if (hasEnrolled) {
            for (Course c : student.getEnrolledCourses()) {
                if (c == null || c.getId() == null || placedByCourseId.containsKey(c.getId())) continue;
                addPlacement(placedByCourseId, semesterCredits, student, c, currentSem);
            }
        }

        int effectiveCurrentSem = hasEnrolled ? currentSem : Math.max(currentSem, maxCompletedSem);
        int futureStart = effectiveCurrentSem >= TOTAL_SEMESTERS
                ? TOTAL_SEMESTERS
                : Math.min(TOTAL_SEMESTERS, effectiveCurrentSem + 1);

        List<CartItem> cartItems = cartItemRepository.findByStudent_StudentIdOrderByCourse_CodeAsc(studentId);
        for (CartItem cartItem : cartItems) {
            Course c = cartItem.getCourse();
            if (c == null || c.getId() == null || placedByCourseId.containsKey(c.getId())) continue;
            addPlacement(placedByCourseId, semesterCredits, student, c, futureStart);
        }

        // Identify earlier-semester CORE courses that are strictly needed as prerequisites for future CORE courses
        Set<Long> requiredPrereqIdsForFutureCore = collectRequiredPrereqsForFutureCore(
                curriculumList, prereqMap, futureStart, completedIds, completedCodes);

        // Place remaining uncompleted CORE courses without overloading or blindly importing obsolete lower-year CORE for legacy transcripts
        int priorCutoffSem = Math.max(maxCompletedSem, effectiveCurrentSem);
        for (CurriculumCourse cc : curriculumList) {
            Course c = cc.getCourse();
            if (c == null || c.getId() == null || placedByCourseId.containsKey(c.getId())) continue;
            if (!"CORE".equalsIgnoreCase(cc.getCourseType())) continue;
            if (CartService.isPrerequisiteSatisfied(c, completedIds, completedCodes)) continue;

            if (hasLegacyTranscriptCourses
                    && cc.getSemester() != null
                    && cc.getSemester() <= priorCutoffSem
                    && !requiredPrereqIdsForFutureCore.contains(c.getId())) {
                // Surfaced in Curriculum Differences panel for optional 1-click planning
                continue;
            }

            int credits = c.getCredits() != null ? c.getCredits() : 5;
            int targetSem = clampSemester(cc.getSemester());
            if (!isFinalCapstone(c)
                    && (targetSem <= effectiveCurrentSem
                    || semesterCredits.getOrDefault(targetSem, 0) + credits > MAX_RECOMMENDED_CREDITS)) {
                targetSem = pickFutureSeasonSemester(c, Math.max(futureStart, targetSem), credits, semesterCredits);
            }
            addPlacement(placedByCourseId, semesterCredits, student, c, targetSem);
        }

        // Fill remaining capacity in future semesters (respecting 240 ECTS degree budget and 30 ECTS/term cap)
        String careerGoal = student.getCareerGoal();
        List<CurriculumCourse> remainingElectives = curriculumList.stream()
                .filter(cc -> cc.getCourse() != null && cc.getCourse().getId() != null)
                .filter(cc -> !placedByCourseId.containsKey(cc.getCourse().getId()))
                .filter(cc -> !CartService.isPrerequisiteSatisfied(cc.getCourse(), completedIds, completedCodes))
                .sorted(Comparator
                        .comparingInt((CurriculumCourse cc) -> cc.getSemester() != null ? cc.getSemester() : 6)
                        .thenComparingInt(cc -> matchesCareerGoal(cc.getCourse(), careerGoal) ? 0 : 1)
                        .thenComparing(cc -> cc.getCourse().getCode()))
                .toList();

        int totalPlacedCredits = semesterCredits.values().stream().mapToInt(Integer::intValue).sum();
        for (CurriculumCourse cc : remainingElectives) {
            if (totalPlacedCredits >= TARGET_DEGREE_CREDITS) {
                break;
            }
            Course c = cc.getCourse();
            int credits = c.getCredits() != null ? c.getCredits() : 5;
            int targetSem = clampSemester(cc.getSemester());
            if (targetSem < futureStart) continue;
            if (!arePrereqsPlacedBefore(c.getId(), targetSem, prereqMap, placedByCourseId)) {
                continue;
            }
            int currentLoad = semesterCredits.getOrDefault(targetSem, 0);
            if (currentLoad + credits <= MAX_RECOMMENDED_CREDITS) {
                addPlacement(placedByCourseId, semesterCredits, student, c, targetSem);
                totalPlacedCredits += credits;
            }
        }

        // Ensure future semesters have courses when still under the 240 ECTS graduation budget
        for (int sem = 1; sem <= TOTAL_SEMESTERS; sem++) {
            final int s = sem;
            if (hasLegacyTranscriptCourses && s < futureStart) {
                continue;
            }
            if (totalPlacedCredits >= TARGET_DEGREE_CREDITS && s >= futureStart) {
                continue;
            }
            boolean emptySem = placedByCourseId.values().stream().noneMatch(item -> item.getSemester() == s);
            if (emptySem) {
                Course fallback = null;
                for (CurriculumCourse cc : remainingElectives) {
                    Course c = cc.getCourse();
                    if (!placedByCourseId.containsKey(c.getId())
                            && arePrereqsPlacedBefore(c.getId(), s, prereqMap, placedByCourseId)) {
                        if (isSeasonCompatible(c, s)) {
                            addPlacement(placedByCourseId, semesterCredits, student, c, s);
                            totalPlacedCredits += (c.getCredits() != null ? c.getCredits() : 5);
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
                    totalPlacedCredits += (fallback.getCredits() != null ? fallback.getCredits() : 5);
                }
            }
        }

        if (placedByCourseId.isEmpty()) {
            return List.of();
        }
        return roadmapItemRepository.saveAll(placedByCourseId.values());
    }

    private Set<Long> collectRequiredPrereqsForFutureCore(
            List<CurriculumCourse> curriculumList,
            Map<Long, List<Course>> prereqMap,
            int futureStart,
            Set<Long> completedIds,
            Set<String> completedCodes) {
        Set<Long> required = new HashSet<>();
        List<Long> queue = new ArrayList<>();
        for (CurriculumCourse cc : curriculumList) {
            Course c = cc.getCourse();
            if (c == null || c.getId() == null) continue;
            if (!"CORE".equalsIgnoreCase(cc.getCourseType())) continue;
            if (CartService.isPrerequisiteSatisfied(c, completedIds, completedCodes)) continue;
            int sem = cc.getSemester() != null ? clampSemester(cc.getSemester()) : futureStart;
            if (sem >= futureStart) {
                queue.add(c.getId());
            }
        }
        Set<Long> visited = new HashSet<>();
        int idx = 0;
        while (idx < queue.size()) {
            Long cid = queue.get(idx++);
            if (!visited.add(cid)) continue;
            for (Course req : prereqMap.getOrDefault(cid, List.of())) {
                if (req == null || req.getId() == null) continue;
                if (CartService.isPrerequisiteSatisfied(req, completedIds, completedCodes)) continue;
                if (required.add(req.getId())) {
                    queue.add(req.getId());
                }
            }
        }
        return required;
    }

    private int pickFutureSeasonSemester(
            Course course,
            int minSem,
            int credits,
            Map<Integer, Integer> semesterCredits) {
        if (isFinalCapstone(course)) {
            return TOTAL_SEMESTERS;
        }
        int clampedMin = Math.max(1, Math.min(TOTAL_SEMESTERS, minSem));
        List<Integer> candidates = compatibleSemesters(course, clampedMin, TOTAL_SEMESTERS);
        for (int s : candidates) {
            if (semesterCredits.getOrDefault(s, 0) + credits <= MAX_RECOMMENDED_CREDITS) {
                return s;
            }
        }
        int bestSem = candidates.get(0);
        int bestLoad = Integer.MAX_VALUE;
        for (int s : candidates) {
            int load = semesterCredits.getOrDefault(s, 0);
            if (load < bestLoad) {
                bestLoad = load;
                bestSem = s;
            }
        }
        return bestSem;
    }

    private Map<String, Integer> buildTermIndexMap(List<CourseCompletion> completions, int currentSem) {
        List<String> distinctTerms = completions.stream()
                .map(CourseCompletion::getSemesterTaken)
                .filter(StringUtils::hasText)
                .map(String::trim)
                .distinct()
                .sorted(Comparator.comparingInt(RoadmapService::termSortKey).thenComparing(String::compareToIgnoreCase))
                .toList();
        List<String> regularTerms = distinctTerms.stream()
                .filter(t -> !isSummerTerm(t))
                .toList();
        Map<String, Integer> map = new HashMap<>();
        int idx = 1;
        for (String term : regularTerms) {
            map.put(term, clampSemester(idx));
            idx++;
        }
        // Attach Summer terms to the immediately preceding regular semester so they never shift Fall/Spring numbering
        for (String term : distinctTerms) {
            if (!isSummerTerm(term)) continue;
            int sumKey = termSortKey(term);
            int targetSem = 1;
            for (String reg : regularTerms) {
                if (termSortKey(reg) < sumKey) {
                    targetSem = map.get(reg);
                }
            }
            map.put(term, clampSemester(targetSem));
        }
        return map;
    }

    private static boolean isSummerTerm(String semester) {
        return semester != null && semester.toLowerCase(Locale.ROOT).contains("summer");
    }

    private static int termSortKey(String semester) {
        String lower = semester.toLowerCase(Locale.ROOT);
        var matcher = java.util.regex.Pattern.compile("(\\d{4})").matcher(lower);
        int year = matcher.find() ? Integer.parseInt(matcher.group(1)) : 9999;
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

                boolean legacyTranscript = !curriculumByCourseId.isEmpty()
                        && !curriculumByCourseId.containsKey(course.getId())
                        && ("COMPLETED".equals(status) || "ENROLLED".equals(status));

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
                        seasonWarning,
                        legacyTranscript
                ));
            }

            boolean hasActiveOrPlanned = cards.stream().anyMatch(c -> !"COMPLETED".equals(c.status()));
            boolean overloaded = hasActiveOrPlanned && semCredits > MAX_RECOMMENDED_CREDITS;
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

        List<CurriculumGapCourseDto> curriculumDifferences = buildCurriculumDifferences(
                student, items, curriculumByCourseId, completedIds, completedCodes, enrolledIds, placedSemesterByCourseId);

        return new RoadmapBoardDto(
                semesterDtos,
                totalCreditsAll,
                totalCoursesAll,
                totalPrereqConflicts,
                totalSeasonConflicts,
                overloadedCount,
                pacingStrategy,
                pacingSummary,
                curriculumDifferences
        );
    }

    private List<CurriculumGapCourseDto> buildCurriculumDifferences(
            Student student,
            List<RoadmapItem> boardItems,
            Map<Long, CurriculumCourse> curriculumByCourseId,
            Set<Long> completedIds,
            Set<String> completedCodes,
            Set<Long> enrolledIds,
            Map<Long, Integer> placedSemesterByCourseId) {
        if (curriculumByCourseId.isEmpty()) {
            return List.of();
        }
        boolean hasLegacyTranscript = false;
        for (Long cid : completedIds) {
            if (!curriculumByCourseId.containsKey(cid)) {
                hasLegacyTranscript = true;
                break;
            }
        }
        if (!hasLegacyTranscript) {
            return List.of();
        }

        int currentSem = clampSemester(student.getCurrentSemester() != null ? student.getCurrentSemester() : 1);
        int futureStart = Math.min(TOTAL_SEMESTERS, currentSem + 1);
        Map<Integer, Integer> boardCredits = new HashMap<>();
        for (int s = 1; s <= TOTAL_SEMESTERS; s++) {
            boardCredits.put(s, 0);
        }
        for (RoadmapItem item : boardItems) {
            if (item.getCourse() != null) {
                boardCredits.merge(clampSemester(item.getSemester()),
                        item.getCourse().getCredits() != null ? item.getCourse().getCredits() : 0,
                        Integer::sum);
            }
        }

        return loadCurriculumList(student).stream()
                .filter(cc -> cc.getCourse() != null && cc.getCourse().getId() != null)
                .filter(cc -> "CORE".equalsIgnoreCase(cc.getCourseType()))
                .filter(cc -> !CartService.isPrerequisiteSatisfied(cc.getCourse(), completedIds, completedCodes))
                .filter(cc -> !enrolledIds.contains(cc.getCourse().getId()))
                .filter(cc -> !placedSemesterByCourseId.containsKey(cc.getCourse().getId()))
                .map(cc -> {
                    Course c = cc.getCourse();
                    int credits = c.getCredits() != null ? c.getCredits() : 5;
                    int recSem = cc.getSemester() != null ? clampSemester(cc.getSemester()) : 1;
                    String season = StringUtils.hasText(c.getSeason()) ? c.getSeason().toUpperCase(Locale.ROOT) : "BOTH";
                    int suggested = pickFutureSeasonSemester(c, futureStart, credits, boardCredits);
                    return new CurriculumGapCourseDto(
                            c.getId(),
                            c.getCode(),
                            c.getName(),
                            credits,
                            recSem,
                            season,
                            suggested
                    );
                })
                .toList();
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
