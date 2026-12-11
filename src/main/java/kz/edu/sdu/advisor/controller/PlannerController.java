package kz.edu.sdu.advisor.controller;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpSession;
import kz.edu.sdu.advisor.exception.PrerequisiteNotMetException;
import kz.edu.sdu.advisor.model.Course;
import kz.edu.sdu.advisor.model.CourseCompletion;
import kz.edu.sdu.advisor.model.CurriculumCourse;
import kz.edu.sdu.advisor.model.Prerequisite;
import kz.edu.sdu.advisor.model.Student;
import kz.edu.sdu.advisor.model.StudentSyllabusInsight;
import kz.edu.sdu.advisor.model.dto.AvailableCourseDto;
import kz.edu.sdu.advisor.model.dto.CartDto;
import kz.edu.sdu.advisor.model.dto.CourseDetailDto;
import kz.edu.sdu.advisor.model.dto.CustomRoadmapPreviewDto;
import kz.edu.sdu.advisor.model.dto.EnrolledCourseDto;
import kz.edu.sdu.advisor.model.dto.LoadedPlanDraftDto;
import kz.edu.sdu.advisor.model.dto.PlanDraftDto;
import kz.edu.sdu.advisor.model.dto.PrerequisiteGraphEdgeDto;
import kz.edu.sdu.advisor.model.dto.PrerequisiteGraphNodeDto;
import kz.edu.sdu.advisor.model.dto.RoadmapBoardDto;
import kz.edu.sdu.advisor.model.dto.SyllabusAnalysisDto;
import kz.edu.sdu.advisor.repository.CourseCompletionRepository;
import kz.edu.sdu.advisor.repository.CourseRepository;
import kz.edu.sdu.advisor.repository.CurriculumCourseRepository;
import kz.edu.sdu.advisor.repository.PrerequisiteRepository;
import kz.edu.sdu.advisor.repository.StudentSyllabusInsightRepository;
import kz.edu.sdu.advisor.service.AuthSessionHelper;
import kz.edu.sdu.advisor.service.CartService;
import kz.edu.sdu.advisor.service.PlanDraftService;
import kz.edu.sdu.advisor.service.PlanPdfExportService;
import kz.edu.sdu.advisor.service.RoadmapService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Controller
@RequiredArgsConstructor
public class PlannerController {

    private final AuthSessionHelper authSessionHelper;
    private final CourseRepository courseRepository;
    private final CourseCompletionRepository courseCompletionRepository;
    private final CurriculumCourseRepository curriculumCourseRepository;
    private final PrerequisiteRepository prerequisiteRepository;
    private final CartService cartService;
    private final RoadmapService roadmapService;
    private final PlanDraftService planDraftService;
    private final PlanPdfExportService planPdfExportService;
    private final StudentSyllabusInsightRepository studentSyllabusInsightRepository;
    private final ObjectMapper objectMapper;

    @GetMapping("/planner")
    public String showPlanner(HttpSession session, Model model) {
        Student student = authSessionHelper.resolveAuthenticatedStudent(session).orElse(null);
        if (student == null) {
            return "redirect:/login";
        }
        String studentId = student.getStudentId();

        CartDto cart = cartService.getCart(studentId);
        List<AvailableCourseDto> availableCourseDtos = buildAvailableCourses(student, cart);
        List<String> completedCodes = resolveCompletedCourses(student).values().stream()
                .map(Course::getCode)
                .filter(Objects::nonNull)
                .distinct()
                .sorted()
                .toList();

        List<EnrolledCourseDto> enrolledCourses = cartService.getEnrolledCourses(studentId);
        int enrolledCredits = enrolledCourses.stream().mapToInt(EnrolledCourseDto::credits).sum();
        RoadmapBoardDto roadmap = roadmapService.getRoadmap(studentId);
        List<PlanDraftDto> planDrafts = planDraftService.getDrafts(studentId);

        model.addAttribute("student", student);
        model.addAttribute("cart", cart);
        model.addAttribute("enrolledCourses", enrolledCourses);
        model.addAttribute("enrolledCredits", enrolledCredits);
        model.addAttribute("availableCourses", availableCourseDtos);
        model.addAttribute("completedCourseCodes", completedCodes);
        model.addAttribute("roadmap", roadmap);
        model.addAttribute("planDrafts", planDrafts);
        model.addAttribute("activePage", "planner");

        return "planner";
    }

    @GetMapping("/planner/roadmap")
    @ResponseBody
    public ResponseEntity<?> getRoadmap(HttpSession session) {
        String studentId = resolveStudentId(session);
        if (studentId == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Session expired. Please log in again."));
        }
        return ResponseEntity.ok(roadmapService.getRoadmap(studentId));
    }

    @GetMapping(value = "/planner/export/pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> exportPlanPdf(
            @RequestParam(value = "scope", defaultValue = "all") String scope,
            HttpSession session) {
        Student student = authSessionHelper.resolveAuthenticatedStudent(session).orElse(null);
        if (student == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        String studentId = student.getStudentId();
        CartDto cart = cartService.getCart(studentId);
        RoadmapBoardDto roadmap = roadmapService.getRoadmap(studentId);
        byte[] pdfBytes = planPdfExportService.generatePlanPdf(student, cart, roadmap, scope);
        String safeId = studentId.replaceAll("[^a-zA-Z0-9_-]", "");

        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"academic-plan-" + safeId + ".pdf\"")
                .body(pdfBytes);
    }

    @PostMapping("/planner/roadmap/move")
    @ResponseBody
    public ResponseEntity<?> moveRoadmapCourse(
            @RequestParam("courseId") Long courseId,
            @RequestParam("targetSemester") int targetSemester,
            HttpSession session) {
        String studentId = resolveStudentId(session);
        if (studentId == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Session expired. Please log in again."));
        }
        try {
            return ResponseEntity.ok(roadmapService.moveCourseToSemester(studentId, courseId, targetSemester));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
        }
    }

    @PostMapping("/planner/roadmap/remove")
    @ResponseBody
    public ResponseEntity<?> removeRoadmapCourse(
            @RequestParam("courseId") Long courseId,
            HttpSession session) {
        String studentId = resolveStudentId(session);
        if (studentId == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Session expired. Please log in again."));
        }
        try {
            return ResponseEntity.ok(roadmapService.removeCourseFromRoadmap(studentId, courseId));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
        }
    }

    @PostMapping("/planner/roadmap/pacing")
    @ResponseBody
    public ResponseEntity<?> applyRoadmapPacing(
            @RequestParam("strategy") String strategy,
            HttpSession session) {
        String studentId = resolveStudentId(session);
        if (studentId == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Session expired. Please log in again."));
        }
        try {
            return ResponseEntity.ok(roadmapService.applyPacingStrategy(studentId, strategy));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
        }
    }

    @PostMapping("/planner/roadmap/custom-ai/preview")
    @ResponseBody
    public ResponseEntity<?> previewCustomAiRoadmap(
            @RequestBody(required = false) Map<String, Object> body,
            @RequestParam(value = "title", required = false) String titleParam,
            @RequestParam(value = "goal", required = false) String goalParam,
            HttpSession session) {
        String studentId = resolveStudentId(session);
        if (studentId == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Session expired. Please log in again."));
        }
        String title = body != null && body.get("title") != null ? String.valueOf(body.get("title")) : titleParam;
        String goal = body != null && body.get("goal") != null ? String.valueOf(body.get("goal")) : goalParam;
        try {
            CustomRoadmapPreviewDto preview = roadmapService.previewCustomAiStrategy(studentId, title, goal);
            return ResponseEntity.ok(preview);
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
        }
    }

    @PostMapping("/planner/roadmap/custom-ai/apply")
    @ResponseBody
    public ResponseEntity<?> applyCustomAiRoadmap(
            @RequestBody Map<String, Object> body,
            HttpSession session) {
        String studentId = resolveStudentId(session);
        if (studentId == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Session expired. Please log in again."));
        }
        String title = body != null && body.get("title") != null ? String.valueOf(body.get("title")) : "Custom AI Strategy";
        String goal = body != null && body.get("goal") != null ? String.valueOf(body.get("goal")) : "";
        Map<Long, Integer> placements = new LinkedHashMap<>();
        if (body != null && body.get("placements") instanceof Map<?, ?> rawPlacements) {
            for (Map.Entry<?, ?> entry : rawPlacements.entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null) continue;
                try {
                    Long courseId = Long.parseLong(String.valueOf(entry.getKey()).trim());
                    Integer sem = entry.getValue() instanceof Number n
                            ? n.intValue()
                            : Integer.parseInt(String.valueOf(entry.getValue()).trim());
                    placements.put(courseId, sem);
                } catch (NumberFormatException ignored) {}
            }
        }
        try {
            return ResponseEntity.ok(roadmapService.applyCustomAiStrategy(studentId, title, goal, placements));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
        }
    }

    @PostMapping("/planner/roadmap/reset")
    @ResponseBody
    public ResponseEntity<?> resetRoadmap(HttpSession session) {
        String studentId = resolveStudentId(session);
        if (studentId == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Session expired. Please log in again."));
        }
        try {
            return ResponseEntity.ok(roadmapService.resetRoadmap(studentId));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
        }
    }

    @GetMapping("/planner/drafts")
    @ResponseBody
    public ResponseEntity<?> listPlanDrafts(HttpSession session) {
        String studentId = resolveStudentId(session);
        if (studentId == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Session expired. Please log in again."));
        }
        return ResponseEntity.ok(planDraftService.getDrafts(studentId));
    }

    @PostMapping("/planner/drafts/save")
    @ResponseBody
    public ResponseEntity<?> savePlanDraft(
            @RequestParam("name") String name,
            @RequestParam(value = "pacingStrategy", required = false) String pacingStrategy,
            HttpSession session) {
        String studentId = resolveStudentId(session);
        if (studentId == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Session expired. Please log in again."));
        }
        try {
            PlanDraftDto saved = planDraftService.saveDraft(studentId, name, pacingStrategy);
            List<PlanDraftDto> drafts = planDraftService.getDrafts(studentId);
            return ResponseEntity.ok(Map.of("draft", saved, "drafts", drafts));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
        }
    }

    @PostMapping("/planner/drafts/{draftId}/load")
    public Object loadPlanDraft(
            @PathVariable("draftId") Long draftId,
            @RequestParam(value = "redirect", required = false) String redirect,
            HttpSession session) {
        String studentId = resolveStudentId(session);
        if (studentId == null) {
            if (redirect != null && !redirect.isBlank()) {
                return "redirect:/login";
            }
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Session expired. Please log in again."));
        }
        try {
            LoadedPlanDraftDto loaded = planDraftService.loadDraft(studentId, draftId);
            if (redirect != null && !redirect.isBlank()) {
                return "redirect:" + (redirect.startsWith("/") ? redirect : "/" + redirect);
            }
            return ResponseEntity.ok(loaded);
        } catch (IllegalArgumentException ex) {
            if (redirect != null && !redirect.isBlank()) {
                return "redirect:" + (redirect.startsWith("/") ? redirect : "/" + redirect);
            }
            return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
        }
    }

    @PostMapping("/planner/drafts/{draftId}/delete")
    public Object deletePlanDraft(
            @PathVariable("draftId") Long draftId,
            @RequestParam(value = "redirect", required = false) String redirect,
            HttpSession session) {
        String studentId = resolveStudentId(session);
        if (studentId == null) {
            if (redirect != null && !redirect.isBlank()) {
                return "redirect:/login";
            }
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Session expired. Please log in again."));
        }
        try {
            planDraftService.deleteDraft(studentId, draftId);
            if (redirect != null && !redirect.isBlank()) {
                return "redirect:" + (redirect.startsWith("/") ? redirect : "/" + redirect);
            }
            return ResponseEntity.ok(Map.of("drafts", planDraftService.getDrafts(studentId)));
        } catch (IllegalArgumentException ex) {
            if (redirect != null && !redirect.isBlank()) {
                return "redirect:" + (redirect.startsWith("/") ? redirect : "/" + redirect);
            }
            return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
        }
    }

    @PostMapping("/planner/drafts/{draftId}/share")
    public Object sharePlanDraft(
            @PathVariable("draftId") Long draftId,
            @RequestParam(value = "redirect", required = false) String redirect,
            HttpSession session) {
        String studentId = resolveStudentId(session);
        if (studentId == null) {
            if (redirect != null && !redirect.isBlank()) {
                return "redirect:/login";
            }
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Session expired. Please log in again."));
        }
        try {
            PlanDraftDto shared = planDraftService.generateShareLink(studentId, draftId);
            String shareUrl = "/shared/plans/" + shared.shareToken();
            if (redirect != null && !redirect.isBlank()) {
                return "redirect:" + (redirect.startsWith("/") ? redirect : "/" + redirect);
            }
            return ResponseEntity.ok(Map.of(
                    "draft", shared,
                    "shareUrl", shareUrl,
                    "drafts", planDraftService.getDrafts(studentId)
            ));
        } catch (IllegalArgumentException ex) {
            if (redirect != null && !redirect.isBlank()) {
                return "redirect:" + (redirect.startsWith("/") ? redirect : "/" + redirect);
            }
            return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
        }
    }

    @PostMapping("/planner/drafts/{draftId}/submit")
    public Object submitPlanDraft(
            @PathVariable("draftId") Long draftId,
            @RequestParam(value = "redirect", required = false) String redirect,
            HttpSession session) {
        String studentId = resolveStudentId(session);
        if (studentId == null) {
            if (redirect != null && !redirect.isBlank()) {
                return "redirect:/login";
            }
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Session expired. Please log in again."));
        }
        try {
            PlanDraftDto submitted = planDraftService.submitForApproval(studentId, draftId);
            if (redirect != null && !redirect.isBlank()) {
                return "redirect:" + (redirect.startsWith("/") ? redirect : "/" + redirect);
            }
            return ResponseEntity.ok(Map.of(
                    "draft", submitted,
                    "drafts", planDraftService.getDrafts(studentId)
            ));
        } catch (IllegalArgumentException ex) {
            if (redirect != null && !redirect.isBlank()) {
                return "redirect:" + (redirect.startsWith("/") ? redirect : "/" + redirect);
            }
            return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
        }
    }

    @GetMapping("/planner/drafts/compare")
    @ResponseBody
    public ResponseEntity<?> comparePlanDrafts(
            @RequestParam("leftId") Long leftId,
            @RequestParam("rightId") Long rightId,
            HttpSession session) {
        String studentId = resolveStudentId(session);
        if (studentId == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Session expired. Please log in again."));
        }
        try {
            return ResponseEntity.ok(planDraftService.compareDrafts(studentId, leftId, rightId));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
        }
    }

    @GetMapping("/planner/curriculum-graph")
    @ResponseBody
    public ResponseEntity<?> getFullCurriculumGraph(HttpSession session) {
        String studentId = resolveStudentId(session);
        if (studentId == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Session expired. Please log in again."));
        }
        try {
            return ResponseEntity.ok(roadmapService.getFullCurriculumGraph(studentId));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
        }
    }

    @GetMapping("/planner/catalog")
    @ResponseBody
    public ResponseEntity<?> searchCatalog(
            @RequestParam(value = "q", required = false) String query,
            @RequestParam(value = "type", required = false) String type,
            @RequestParam(value = "season", required = false) String season,
            @RequestParam(value = "difficulty", required = false) Integer difficulty,
            HttpSession session) {
        Student student = authSessionHelper.resolveAuthenticatedStudent(session).orElse(null);
        if (student == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Session expired. Please log in again."));
        }

        CartDto cart = cartService.getCart(student.getStudentId());
        List<AvailableCourseDto> courses = buildAvailableCourses(student, cart);

        if (query != null && !query.isBlank()) {
            String normalized = query.trim().toLowerCase(Locale.ROOT);
            courses = courses.stream()
                    .filter(c -> (c.code() != null && c.code().toLowerCase(Locale.ROOT).contains(normalized))
                            || (c.name() != null && c.name().toLowerCase(Locale.ROOT).contains(normalized)))
                    .toList();
        }
        if (type != null && !type.isBlank() && !"ALL".equalsIgnoreCase(type.trim())) {
            String filterType = type.trim().toUpperCase(Locale.ROOT);
            courses = courses.stream()
                    .filter(c -> switch (filterType) {
                        case "CORE", "ELECTIVE", "GENERAL" -> filterType.equalsIgnoreCase(c.category());
                        case "READY" -> c.prerequisitesMet() && !c.completed();
                        case "UNCOMPLETED" -> !c.completed();
                        default -> true;
                    })
                    .toList();
        }
        if (season != null && !season.isBlank() && !"ALL".equalsIgnoreCase(season.trim())) {
            String targetSeason = season.trim().toUpperCase(Locale.ROOT);
            courses = courses.stream()
                    .filter(c -> "BOTH".equalsIgnoreCase(c.season()) || targetSeason.equalsIgnoreCase(c.season()))
                    .toList();
        }
        if (difficulty != null) {
            courses = courses.stream()
                    .filter(c -> c.difficulty() != null && c.difficulty().equals(difficulty))
                    .toList();
        }
        return ResponseEntity.ok(courses);
    }

    @GetMapping("/planner/courses/{courseId}")
    @ResponseBody
    public ResponseEntity<?> getCourseDetail(
            @PathVariable("courseId") Long courseId,
            HttpSession session) {
        Student student = authSessionHelper.resolveAuthenticatedStudent(session).orElse(null);
        if (student == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Session expired. Please log in again."));
        }

        CartDto cart = cartService.getCart(student.getStudentId());
        List<AvailableCourseDto> allAvailable = buildAvailableCourses(student, cart, true);
        AvailableCourseDto course = allAvailable.stream()
                .filter(c -> c.id().equals(courseId))
                .findFirst()
                .orElse(null);

        if (course == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("error", "Course not found: " + courseId));
        }

        List<Prerequisite> allPrerequisites = prerequisiteRepository.findAllWithCourses();
        Map<Long, List<Course>> prereqMap = allPrerequisites.stream()
                .filter(p -> p.getCourse() != null && p.getPrerequisiteCourse() != null)
                .collect(Collectors.groupingBy(
                        p -> p.getCourse().getId(),
                        Collectors.mapping(Prerequisite::getPrerequisiteCourse, Collectors.toList())
                ));

        List<String> chain = new ArrayList<>();
        collectPrerequisiteChain(courseId, prereqMap, new HashSet<>(), new LinkedHashSet<>(), chain);

        List<String> unlocks = allPrerequisites.stream()
                .filter(p -> p.getPrerequisiteCourse() != null
                        && courseId.equals(p.getPrerequisiteCourse().getId())
                        && p.getCourse() != null)
                .map(p -> p.getCourse().getCode())
                .distinct()
                .sorted()
                .toList();

        Map<String, AvailableCourseDto> availableByCode = allAvailable.stream()
                .collect(Collectors.toMap(AvailableCourseDto::code, c -> c, (a, b) -> a));

        List<PrerequisiteGraphNodeDto> graphNodes = new ArrayList<>();
        List<PrerequisiteGraphEdgeDto> graphEdges = new ArrayList<>();
        buildCourseDag(course, prereqMap, allPrerequisites, availableByCode, graphNodes, graphEdges);

        int diff = course.difficulty() != null ? course.difficulty() : 3;
        String difficultyLabel = formatDifficultyLabel(diff);
        String seasonLabel = formatSeasonLabel(course.season());
        String description = (course.description() != null && !course.description().isBlank())
                ? course.description()
                : "SDU curriculum course (" + course.code() + ").";

        SyllabusAnalysisDto syllabusInsight = null;
        if (student.getId() != null) {
            StudentSyllabusInsight saved = studentSyllabusInsightRepository
                    .findTopByStudent_IdAndCourse_IdOrderByAnalyzedAtDesc(student.getId(), courseId)
                    .orElse(null);
            if (saved != null) {
                List<String> stack = (saved.getTechStack() != null && !saved.getTechStack().isBlank())
                        ? java.util.Arrays.stream(saved.getTechStack().split(","))
                                .map(String::trim)
                                .filter(s -> !s.isEmpty())
                                .toList()
                        : List.of();
                syllabusInsight = new SyllabusAnalysisDto(
                        saved.getFileName(),
                        saved.getCourseTitle(),
                        saved.getEstimatedWeeklyHours(),
                        saved.getEstimatedDifficulty(),
                        saved.getCareerRelevanceScore(),
                        stack,
                        saved.getWorkloadSummary(),
                        saved.getCareerFitSummary(),
                        saved.getEngineUsed(),
                        course.id(),
                        course.code()
                );
            }
        }

        CourseDetailDto detail = new CourseDetailDto(
                course.id(),
                course.code(),
                course.name(),
                course.credits(),
                diff,
                difficultyLabel,
                description,
                course.courseType(),
                course.category(),
                course.recommendedSemester(),
                seasonLabel,
                course.prerequisiteCodes(),
                chain,
                unlocks,
                course.completed(),
                course.enrolled(),
                course.inCart(),
                course.prerequisitesMet(),
                course.missingSummary(),
                graphNodes,
                graphEdges,
                syllabusInsight
        );
        return ResponseEntity.ok(detail);
    }

    private void buildCourseDag(
            AvailableCourseDto target,
            Map<Long, List<Course>> prereqMap,
            List<Prerequisite> allPrerequisites,
            Map<String, AvailableCourseDto> availableByCode,
            List<PrerequisiteGraphNodeDto> graphNodes,
            List<PrerequisiteGraphEdgeDto> graphEdges) {

        Map<String, Integer> depthMap = new LinkedHashMap<>();
        computeUpstreamLayers(target.id(), target.code(), 0, prereqMap, new HashSet<>(), depthMap, graphEdges);

        Map<String, PrerequisiteGraphNodeDto> nodeByCode = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> entry : depthMap.entrySet()) {
            String code = entry.getKey();
            int layer = Math.max(-3, entry.getValue());
            AvailableCourseDto dto = availableByCode.get(code);
            if (dto != null) {
                nodeByCode.put(code, toGraphNode(dto, layer));
            }
        }

        // Direct downstream courses unlocked by target (layer +1)
        allPrerequisites.stream()
                .filter(p -> p.getPrerequisiteCourse() != null
                        && target.id().equals(p.getPrerequisiteCourse().getId())
                        && p.getCourse() != null)
                .map(p -> p.getCourse().getCode())
                .distinct()
                .sorted()
                .forEach(depCode -> {
                    AvailableCourseDto dto = availableByCode.get(depCode);
                    if (dto != null) {
                        nodeByCode.putIfAbsent(depCode, toGraphNode(dto, 1));
                        graphEdges.add(new PrerequisiteGraphEdgeDto(target.code(), depCode));
                    }
                });

        graphNodes.addAll(nodeByCode.values());
    }

    private void computeUpstreamLayers(
            Long courseId,
            String courseCode,
            int currentLayer,
            Map<Long, List<Course>> prereqMap,
            Set<Long> visiting,
            Map<String, Integer> depthMap,
            List<PrerequisiteGraphEdgeDto> graphEdges) {
        depthMap.merge(courseCode, currentLayer, Math::min);
        if (!visiting.add(courseId)) {
            return;
        }
        for (Course req : prereqMap.getOrDefault(courseId, List.of())) {
            if (req.getId() != null && req.getCode() != null) {
                PrerequisiteGraphEdgeDto edge = new PrerequisiteGraphEdgeDto(req.getCode(), courseCode);
                if (!graphEdges.contains(edge)) {
                    graphEdges.add(edge);
                }
                computeUpstreamLayers(req.getId(), req.getCode(), currentLayer - 1, prereqMap, visiting, depthMap, graphEdges);
            }
        }
        visiting.remove(courseId);
    }

    private PrerequisiteGraphNodeDto toGraphNode(AvailableCourseDto dto, int layer) {
        String status;
        if (dto.completed()) {
            status = "COMPLETED";
        } else if (dto.enrolled()) {
            status = "ENROLLED";
        } else if (dto.inCart()) {
            status = "IN_CART";
        } else if (dto.prerequisitesMet()) {
            status = "ELIGIBLE";
        } else {
            status = "LOCKED";
        }
        return new PrerequisiteGraphNodeDto(
                dto.id(),
                dto.code(),
                dto.name(),
                dto.credits() != null ? dto.credits() : 0,
                dto.difficulty() != null ? dto.difficulty() : 3,
                status,
                layer
        );
    }

    private void collectPrerequisiteChain(
            Long courseId,
            Map<Long, List<Course>> prereqMap,
            Set<Long> visiting,
            Set<String> visitedCodes,
            List<String> orderedChain) {
        if (!visiting.add(courseId)) {
            return;
        }
        List<Course> direct = prereqMap.getOrDefault(courseId, List.of());
        for (Course req : direct) {
            if (req.getId() != null) {
                collectPrerequisiteChain(req.getId(), prereqMap, visiting, visitedCodes, orderedChain);
            }
            if (req.getCode() != null && visitedCodes.add(req.getCode())) {
                orderedChain.add(req.getCode());
            }
        }
        visiting.remove(courseId);
    }

    private String formatDifficultyLabel(int difficulty) {
        return switch (difficulty) {
            case 1 -> "1/5 — Very Light";
            case 2 -> "2/5 — Light";
            case 3 -> "3/5 — Moderate";
            case 4 -> "4/5 — Challenging";
            case 5 -> "5/5 — Very Challenging";
            default -> difficulty + "/5";
        };
    }

    private String formatSeasonLabel(String season) {
        if ("FALL".equalsIgnoreCase(season)) {
            return "Fall";
        }
        if ("SPRING".equalsIgnoreCase(season)) {
            return "Spring";
        }
        return "Fall & Spring";
    }

    protected List<AvailableCourseDto> buildAvailableCourses(Student student, CartDto cart) {
        return buildAvailableCourses(student, cart, false);
    }

    protected List<AvailableCourseDto> buildAvailableCourses(Student student, CartDto cart, boolean includeNonCurriculum) {
        List<Course> allCourses = courseRepository.findAll(Sort.by(Sort.Direction.ASC, "code"));

        Set<Long> inCartCourseIds = cart.items().stream()
                .map(item -> item.courseId())
                .collect(Collectors.toSet());

        Map<Long, CurriculumCourse> curriculumByCourseId = new HashMap<>();
        if (student.getMajor() != null && student.getCatalogYear() != null) {
            List<CurriculumCourse> curriculum = curriculumCourseRepository
                    .findByMajor_CodeAndCatalogYearOrderBySemesterAsc(student.getMajor().getCode(), student.getCatalogYear());
            for (CurriculumCourse cc : curriculum) {
                if (cc.getCourse() != null && cc.getCourse().getId() != null) {
                    curriculumByCourseId.put(cc.getCourse().getId(), cc);
                }
            }
        }

        List<Prerequisite> allPrerequisites = prerequisiteRepository.findAllWithCourses();
        Map<Long, List<Course>> prereqMap = allPrerequisites.stream()
                .filter(p -> p.getCourse() != null && p.getPrerequisiteCourse() != null)
                .collect(Collectors.groupingBy(
                        p -> p.getCourse().getId(),
                        Collectors.mapping(Prerequisite::getPrerequisiteCourse, Collectors.toList())
                ));

        Map<Long, Course> completedCourseMap = resolveCompletedCourses(student);
        Set<Long> completedIds = completedCourseMap.keySet();
        Set<String> completedCodesUpper = completedCourseMap.values().stream()
                .map(Course::getCode)
                .filter(Objects::nonNull)
                .map(code -> code.toUpperCase(Locale.ROOT))
                .collect(Collectors.toSet());

        Set<Long> enrolledIds = student.getEnrolledCourses() == null
                ? Set.of()
                : student.getEnrolledCourses().stream()
                        .map(Course::getId)
                        .collect(Collectors.toSet());

        boolean filterByCurriculum = !includeNonCurriculum && !curriculumByCourseId.isEmpty();

        return allCourses.stream()
                .filter(c -> !filterByCurriculum
                        || curriculumByCourseId.containsKey(c.getId())
                        || enrolledIds.contains(c.getId())
                        || inCartCourseIds.contains(c.getId()))
                .map(c -> {
                    List<Course> prereqs = prereqMap.getOrDefault(c.getId(), List.of());
                    List<Course> missing = prereqs.stream()
                            .filter(p -> !CartService.isPrerequisiteSatisfied(p, completedIds, completedCodesUpper))
                            .toList();
                    List<String> prereqCodes = prereqs.stream().map(Course::getCode).toList();
                    List<String> missingCodes = missing.stream().map(Course::getCode).toList();
                    boolean hasPrereqs = !prereqs.isEmpty();
                    boolean met = missing.isEmpty();
                    String summary = missing.stream()
                            .map(m -> m.getCode() + " (" + m.getName() + ")")
                            .collect(Collectors.joining(", "));
                    CurriculumCourse cc = curriculumByCourseId.get(c.getId());
                    String courseType = cc != null && cc.getCourseType() != null ? cc.getCourseType() : "ELECTIVE";
                    String category = resolveCourseCategory(c.getCode(), courseType);
                    String season = c.getSeason() != null && !c.getSeason().isBlank()
                            ? c.getSeason().toUpperCase(Locale.ROOT)
                            : "BOTH";
                    Integer recommendedSemester = cc != null ? cc.getSemester() : null;

                    return new AvailableCourseDto(
                            c.getId(),
                            c.getCode(),
                            c.getName(),
                            c.getCredits(),
                            c.getDifficulty() != null ? c.getDifficulty() : 3,
                            c.getDescription(),
                            courseType,
                            category,
                            season,
                            recommendedSemester,
                            completedIds.contains(c.getId()),
                            enrolledIds.contains(c.getId()),
                            inCartCourseIds.contains(c.getId()),
                            prereqCodes,
                            hasPrereqs,
                            met,
                            missingCodes,
                            summary
                    );
                })
                .toList();
    }

    private Map<Long, Course> resolveCompletedCourses(Student student) {
        Map<Long, Course> merged = new LinkedHashMap<>();
        if (student == null) {
            return merged;
        }
        if (student.getCompletedCourses() != null) {
            for (Course course : student.getCompletedCourses()) {
                if (course != null && course.getId() != null) {
                    merged.put(course.getId(), course);
                }
            }
        }
        if (student.getId() != null) {
            for (CourseCompletion completion : courseCompletionRepository.findForStudent(student.getId())) {
                Course course = completion.getCourse();
                if (course != null && course.getId() != null) {
                    merged.putIfAbsent(course.getId(), course);
                }
            }
        }
        return merged;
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

    @PostMapping("/planner/cart/add")
    @ResponseBody
    public ResponseEntity<?> addCourseToCart(
            @RequestParam("courseId") Long courseId,
            HttpSession session) {

        String studentId = resolveStudentId(session);
        if (studentId == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Session expired. Please log in again."));
        }

        try {
            CartDto updatedCart = cartService.addCourse(studentId, courseId);
            return ResponseEntity.ok(updatedCart);
        } catch (PrerequisiteNotMetException ex) {
            return ResponseEntity.badRequest().body(Map.of(
                    "error", ex.getMessage(),
                    "missingPrerequisites", ex.getMissingPrerequisites().stream().map(Course::getCode).toList()
            ));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
        } catch (Exception ex) {
            log.error("Error adding course {} to cart", courseId, ex);
            return ResponseEntity.internalServerError().body(Map.of("error", "Failed to add course to cart."));
        }
    }

    @PostMapping("/planner/cart/add-batch")
    @ResponseBody
    public ResponseEntity<?> addCoursesBatchToCart(
            @RequestBody Map<String, Object> body,
            HttpSession session) {
        String studentId = resolveStudentId(session);
        if (studentId == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Session expired. Please log in again."));
        }
        List<Long> courseIds = new ArrayList<>();
        if (body != null && body.get("courseIds") instanceof List<?> rawList) {
            for (Object item : rawList) {
                if (item == null) continue;
                try {
                    courseIds.add(item instanceof Number n ? n.longValue() : Long.parseLong(String.valueOf(item).trim()));
                } catch (NumberFormatException ignored) {}
            }
        }
        if (courseIds.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "No valid course IDs provided."));
        }

        List<String> addedCodes = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        for (Long id : courseIds) {
            Course course = courseRepository.findById(id).orElse(null);
            if (course == null) {
                skipped.add("ID " + id + ": not found");
                continue;
            }
            try {
                cartService.addCourse(studentId, id);
                addedCodes.add(course.getCode());
            } catch (IllegalArgumentException ex) {
                skipped.add(course.getCode() + ": " + ex.getMessage());
            }
        }
        CartDto updatedCart = cartService.getCart(studentId);
        return ResponseEntity.ok(Map.of(
                "addedCodes", addedCodes,
                "skipped", skipped,
                "cart", updatedCart
        ));
    }

    @RequestMapping(value = "/planner/cart/remove", method = {RequestMethod.DELETE, RequestMethod.POST})
    @ResponseBody
    public ResponseEntity<?> removeCourseFromCart(
            @RequestParam("courseId") Long courseId,
            HttpSession session) {

        String studentId = resolveStudentId(session);
        if (studentId == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Session expired. Please log in again."));
        }

        try {
            CartDto updatedCart = cartService.removeCourse(studentId, courseId);
            return ResponseEntity.ok(updatedCart);
        } catch (Exception ex) {
            log.error("Error removing course {} from cart", courseId, ex);
            return ResponseEntity.internalServerError().body(Map.of("error", "Failed to remove course from cart."));
        }
    }

    @GetMapping("/planner/cart")
    @ResponseBody
    public ResponseEntity<?> getCartData(HttpSession session) {
        String studentId = resolveStudentId(session);
        if (studentId == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Session expired. Please log in again."));
        }

        return ResponseEntity.ok(cartService.getCart(studentId));
    }

    @PostMapping("/planner/cart/enroll")
    @ResponseBody
    public ResponseEntity<?> enrollCartCourses(HttpSession session) {
        String studentId = resolveStudentId(session);
        if (studentId == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Session expired. Please log in again."));
        }

        try {
            List<EnrolledCourseDto> enrolledCourses = cartService.enrollCartCourses(studentId);
            int enrolledCredits = enrolledCourses.stream().mapToInt(EnrolledCourseDto::credits).sum();
            CartDto updatedCart = cartService.getCart(studentId);
            return ResponseEntity.ok(Map.of(
                    "cart", updatedCart,
                    "enrolledCourses", enrolledCourses,
                    "enrolledCredits", enrolledCredits,
                    "message", "Courses accepted! They are now listed as your Currently Enrolled Courses."
            ));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
        } catch (Exception ex) {
            log.error("Error enrolling cart courses for student {}", studentId, ex);
            return ResponseEntity.internalServerError().body(Map.of("error", "Failed to confirm course enrollment."));
        }
    }

    @PostMapping("/planner/enrolled/cancel")
    public Object cancelEnrolledCourse(
            @RequestParam("courseId") Long courseId,
            @RequestParam(value = "redirect", required = false) String redirect,
            HttpSession session) {

        String studentId = resolveStudentId(session);
        if (studentId == null) {
            if (redirect != null && !redirect.isBlank()) {
                return "redirect:/login";
            }
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Session expired. Please log in again."));
        }

        try {
            List<EnrolledCourseDto> enrolledCourses = cartService.cancelEnrolledCourse(studentId, courseId);
            if (redirect != null && !redirect.isBlank()) {
                return "redirect:" + (redirect.startsWith("/") ? redirect : "/" + redirect);
            }
            int enrolledCredits = enrolledCourses.stream().mapToInt(EnrolledCourseDto::credits).sum();
            CartDto updatedCart = cartService.getCart(studentId);
            return ResponseEntity.ok(Map.of(
                    "cart", updatedCart,
                    "enrolledCourses", enrolledCourses,
                    "enrolledCredits", enrolledCredits
            ));
        } catch (Exception ex) {
            log.error("Error cancelling enrolled course {} for student {}", courseId, studentId, ex);
            if (redirect != null && !redirect.isBlank()) {
                return "redirect:" + (redirect.startsWith("/") ? redirect : "/" + redirect);
            }
            return ResponseEntity.internalServerError().body(Map.of("error", "Failed to cancel enrolled course."));
        }
    }

    @PostMapping("/planner/enrolled/return-to-cart")
    public Object returnEnrolledToCart(
            @RequestParam(value = "redirect", required = false) String redirect,
            HttpSession session) {

        String studentId = resolveStudentId(session);
        if (studentId == null) {
            if (redirect != null && !redirect.isBlank()) {
                return "redirect:/login";
            }
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Session expired. Please log in again."));
        }

        try {
            CartDto updatedCart = cartService.returnEnrolledToCart(studentId);
            if (redirect != null && !redirect.isBlank()) {
                return "redirect:" + (redirect.startsWith("/") ? redirect : "/" + redirect);
            }
            List<EnrolledCourseDto> enrolledCourses = cartService.getEnrolledCourses(studentId);
            int enrolledCredits = enrolledCourses.stream().mapToInt(EnrolledCourseDto::credits).sum();
            return ResponseEntity.ok(Map.of(
                    "cart", updatedCart,
                    "enrolledCourses", enrolledCourses,
                    "enrolledCredits", enrolledCredits,
                    "message", "Enrolled courses returned to your Semester Cart for editing."
            ));
        } catch (Exception ex) {
            log.error("Error returning enrolled courses to cart for student {}", studentId, ex);
            if (redirect != null && !redirect.isBlank()) {
                return "redirect:" + (redirect.startsWith("/") ? redirect : "/" + redirect);
            }
            return ResponseEntity.internalServerError().body(Map.of("error", "Failed to return enrolled courses to cart."));
        }
    }

    @PostMapping("/planner/enrolled/pass")
    public Object passEnrolledCourse(
            @RequestParam("courseId") Long courseId,
            @RequestParam(value = "letterGrade", defaultValue = "A") String letterGrade,
            @RequestParam(value = "semesterTaken", defaultValue = "Fall 2026") String semesterTaken,
            @RequestParam(value = "redirect", required = false) String redirect,
            HttpSession session) {

        String studentId = resolveStudentId(session);
        if (studentId == null) {
            if (redirect != null && !redirect.isBlank()) {
                return "redirect:/login";
            }
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Session expired. Please log in again."));
        }

        try {
            CartService.PassCourseResult result = cartService.completeEnrolledCourse(
                    studentId, courseId, letterGrade, semesterTaken);
            if (redirect != null && !redirect.isBlank()) {
                return "redirect:" + (redirect.startsWith("/") ? redirect : "/" + redirect);
            }
            return ResponseEntity.ok(Map.of(
                    "enrolledCourses", result.enrolledCourses(),
                    "enrolledCredits", result.enrolledCredits(),
                    "completedCourseCodes", result.completedCourseCodes(),
                    "gpa", result.gpa() != null ? result.gpa() : 0.0,
                    "retake", result.retake(),
                    "message", result.message()
            ));
        } catch (IllegalArgumentException ex) {
            if (redirect != null && !redirect.isBlank()) {
                return "redirect:" + (redirect.startsWith("/") ? redirect : "/" + redirect);
            }
            return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
        } catch (Exception ex) {
            log.error("Error completing enrolled course {} for student {}", courseId, studentId, ex);
            if (redirect != null && !redirect.isBlank()) {
                return "redirect:" + (redirect.startsWith("/") ? redirect : "/" + redirect);
            }
            return ResponseEntity.internalServerError().body(Map.of("error", "Failed to record course completion."));
        }
    }

    @PostMapping("/planner/enrolled/complete-semester")
    public Object completeAllEnrolledCourses(
            @RequestParam(value = "semesterTaken", defaultValue = "Fall 2026") String semesterTaken,
            @RequestParam(value = "gradesJson", required = false) String gradesJson,
            @RequestParam(value = "redirect", required = false) String redirect,
            HttpSession session) {

        String studentId = resolveStudentId(session);
        if (studentId == null) {
            if (redirect != null && !redirect.isBlank()) {
                return "redirect:/login";
            }
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Session expired. Please log in again."));
        }

        try {
            Map<Long, String> gradesMap = new HashMap<>();
            if (gradesJson != null && !gradesJson.isBlank()) {
                Map<String, String> raw = objectMapper.readValue(gradesJson, new TypeReference<>() {});
                for (Map.Entry<String, String> entry : raw.entrySet()) {
                    try {
                        gradesMap.put(Long.parseLong(entry.getKey()), entry.getValue());
                    } catch (NumberFormatException ignored) {}
                }
            }
            CartService.CompleteSemesterResult result = cartService.completeAllEnrolledCourses(
                    studentId, gradesMap, semesterTaken);
            if (redirect != null && !redirect.isBlank()) {
                return "redirect:" + (redirect.startsWith("/") ? redirect : "/" + redirect);
            }
            return ResponseEntity.ok(Map.of(
                    "enrolledCourses", result.enrolledCourses(),
                    "enrolledCredits", result.enrolledCredits(),
                    "completedCourseCodes", result.completedCourseCodes(),
                    "gpa", result.gpa() != null ? result.gpa() : 0.0,
                    "currentSemester", result.currentSemester() != null ? result.currentSemester() : 1,
                    "message", result.message()
            ));
        } catch (IllegalArgumentException ex) {
            if (redirect != null && !redirect.isBlank()) {
                return "redirect:" + (redirect.startsWith("/") ? redirect : "/" + redirect);
            }
            return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
        } catch (Exception ex) {
            log.error("Error completing semester for student {}", studentId, ex);
            if (redirect != null && !redirect.isBlank()) {
                return "redirect:" + (redirect.startsWith("/") ? redirect : "/" + redirect);
            }
            return ResponseEntity.internalServerError().body(Map.of("error", "Failed to complete semester."));
        }
    }

    private String resolveStudentId(HttpSession session) {
        return authSessionHelper.resolveStudentId(session);
    }
}
