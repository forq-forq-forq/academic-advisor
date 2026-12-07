package kz.edu.sdu.advisor.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import kz.edu.sdu.advisor.model.CartItem;
import kz.edu.sdu.advisor.model.Course;
import kz.edu.sdu.advisor.model.PlanDraft;
import kz.edu.sdu.advisor.model.RoadmapItem;
import kz.edu.sdu.advisor.model.Student;
import kz.edu.sdu.advisor.model.dto.AdvisorSubmissionDto;
import kz.edu.sdu.advisor.model.dto.CartDto;
import kz.edu.sdu.advisor.model.dto.CompletedCourseDto;
import kz.edu.sdu.advisor.model.dto.LoadedPlanDraftDto;
import kz.edu.sdu.advisor.model.dto.PlanDiffDto;
import kz.edu.sdu.advisor.model.dto.PlanDiffSideDto;
import kz.edu.sdu.advisor.model.dto.PlanDraftDto;
import kz.edu.sdu.advisor.model.dto.RoadmapBoardDto;
import kz.edu.sdu.advisor.model.dto.SharedPlanCourseDto;
import kz.edu.sdu.advisor.model.dto.SharedPlanViewDto;
import kz.edu.sdu.advisor.repository.CartItemRepository;
import kz.edu.sdu.advisor.repository.CourseCompletionRepository;
import kz.edu.sdu.advisor.repository.CourseRepository;
import kz.edu.sdu.advisor.repository.PlanDraftRepository;
import kz.edu.sdu.advisor.repository.RoadmapItemRepository;
import kz.edu.sdu.advisor.repository.StudentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Persists, lists, restores, and deletes named academic plan drafts (US-22).
 */
@Service
@RequiredArgsConstructor
public class PlanDraftService {

    private final PlanDraftRepository planDraftRepository;
    private final StudentRepository studentRepository;
    private final CartItemRepository cartItemRepository;
    private final RoadmapItemRepository roadmapItemRepository;
    private final CourseRepository courseRepository;
    private final CourseCompletionRepository courseCompletionRepository;
    private final CumulativeGpaService cumulativeGpaService;
    private final CartService cartService;
    private final RoadmapService roadmapService;
    private final ObjectMapper objectMapper;

    @Transactional
    public PlanDraftDto saveDraft(String studentId, String name, String pacingStrategy) {
        if (!StringUtils.hasText(name)) {
            throw new IllegalArgumentException("Draft name is required.");
        }
        String trimmedName = name.trim();
        if (trimmedName.length() > 120) {
            throw new IllegalArgumentException("Draft name must not exceed 120 characters.");
        }

        Student student = studentRepository.findByStudentId(studentId)
                .orElseThrow(() -> new IllegalArgumentException("Student not found: " + studentId));

        List<CartItem> cartItems = cartItemRepository.findByStudent_StudentIdOrderByCourse_CodeAsc(studentId);
        List<RoadmapItem> roadmapItems = roadmapItemRepository.findByStudent_StudentIdOrderBySemesterAscCourse_CodeAsc(studentId);

        List<Long> cartCourseIds = cartItems.stream()
                .map(i -> i.getCourse().getId())
                .toList();
        int cartCredits = cartItems.stream()
                .mapToInt(i -> i.getCourse().getCredits() != null ? i.getCourse().getCredits() : 0)
                .sum();
        String cartCodesSummary = cartItems.stream()
                .map(i -> i.getCourse().getCode())
                .collect(Collectors.joining(", "));

        List<RoadmapSlot> roadmapSlots = roadmapItems.stream()
                .filter(i -> i.getCourse() != null && i.getCourse().getId() != null)
                .map(i -> new RoadmapSlot(i.getCourse().getId(), i.getSemester()))
                .toList();
        int roadmapCredits = roadmapItems.stream()
                .filter(i -> i.getCourse() != null)
                .mapToInt(i -> i.getCourse().getCredits() != null ? i.getCourse().getCredits() : 0)
                .sum();

        int effectiveCredits = cartCredits > 0 ? cartCredits : roadmapCredits;
        String strategy = StringUtils.hasText(pacingStrategy)
                ? pacingStrategy.trim().toUpperCase()
                : RoadmapService.DEFAULT_PACING_STRATEGY;

        DraftPayload payload = new DraftPayload(
                cartCourseIds,
                cartCredits,
                cartCodesSummary,
                roadmapSlots,
                roadmapCredits
        );

        String json = writePayload(payload);
        LocalDateTime now = LocalDateTime.now();

        PlanDraft draft = planDraftRepository.findByStudent_StudentIdAndNameIgnoreCase(studentId, trimmedName)
                .orElseGet(PlanDraft::new);
        draft.setStudent(student);
        draft.setName(trimmedName);
        draft.setPacingStrategy(strategy);
        draft.setTotalCredits(effectiveCredits);
        draft.setItemsJson(json);
        if (draft.getCreatedAt() == null) {
            draft.setCreatedAt(now);
        }
        draft.setUpdatedAt(now);

        PlanDraft saved = planDraftRepository.saveAndFlush(draft);
        return toDto(saved, payload);
    }

    @Transactional(readOnly = true)
    public List<PlanDraftDto> getDrafts(String studentId) {
        return planDraftRepository.findByStudent_StudentIdOrderByUpdatedAtDesc(studentId).stream()
                .map(d -> toDto(d, readPayload(d.getItemsJson())))
                .toList();
    }

    @Transactional
    public LoadedPlanDraftDto loadDraft(String studentId, Long draftId) {
        Student student = studentRepository.findByStudentId(studentId)
                .orElseThrow(() -> new IllegalArgumentException("Student not found: " + studentId));
        PlanDraft draft = planDraftRepository.findByIdAndStudent_StudentId(draftId, studentId)
                .orElseThrow(() -> new IllegalArgumentException("Plan draft not found: " + draftId));

        DraftPayload payload = readPayload(draft.getItemsJson());

        // Restore cart items cleanly
        List<CartItem> existingCart = cartItemRepository.findByStudent_StudentIdOrderByCourse_CodeAsc(studentId);
        if (!existingCart.isEmpty()) {
            cartItemRepository.deleteAll(existingCart);
            cartItemRepository.flush();
        }
        Set<Long> addedCartIds = new LinkedHashSet<>();
        if (payload.cartCourseIds() != null) {
            for (Long courseId : payload.cartCourseIds()) {
                if (courseId == null || !addedCartIds.add(courseId)) continue;
                courseRepository.findById(courseId).ifPresent(course ->
                        cartItemRepository.save(new CartItem(student, course)));
            }
        }
        cartItemRepository.flush();

        // Restore roadmap placements if saved
        if (payload.roadmap() != null && !payload.roadmap().isEmpty()) {
            List<RoadmapItem> existingRoadmap = roadmapItemRepository
                    .findByStudent_StudentIdOrderBySemesterAscCourse_CodeAsc(studentId);
            if (!existingRoadmap.isEmpty()) {
                roadmapItemRepository.deleteAll(existingRoadmap);
                roadmapItemRepository.flush();
            }
            Set<Long> addedRoadmapIds = new LinkedHashSet<>();
            List<RoadmapItem> restored = new ArrayList<>();
            for (RoadmapSlot slot : payload.roadmap()) {
                if (slot.courseId() == null || !addedRoadmapIds.add(slot.courseId())) continue;
                courseRepository.findById(slot.courseId()).ifPresent(course -> {
                    int sem = Math.max(1, Math.min(RoadmapService.TOTAL_SEMESTERS, slot.semester()));
                    restored.add(new RoadmapItem(student, course, sem));
                });
            }
            roadmapItemRepository.saveAllAndFlush(restored);
        }

        CartDto cart = cartService.getCart(studentId);
        RoadmapBoardDto roadmap = roadmapService.getRoadmap(studentId);
        return new LoadedPlanDraftDto(toDto(draft, payload), cart, roadmap);
    }

    @Transactional
    public void deleteDraft(String studentId, Long draftId) {
        PlanDraft draft = planDraftRepository.findByIdAndStudent_StudentId(draftId, studentId)
                .orElseThrow(() -> new IllegalArgumentException("Plan draft not found: " + draftId));
        planDraftRepository.delete(draft);
        planDraftRepository.flush();
    }

    @Transactional
    public PlanDraftDto generateShareLink(String studentId, Long draftId) {
        PlanDraft draft = planDraftRepository.findByIdAndStudent_StudentId(draftId, studentId)
                .orElseThrow(() -> new IllegalArgumentException("Plan draft not found: " + draftId));
        if (!StringUtils.hasText(draft.getShareToken())) {
            draft.setShareToken(UUID.randomUUID().toString().replace("-", ""));
            draft.setUpdatedAt(LocalDateTime.now());
            draft = planDraftRepository.saveAndFlush(draft);
        }
        return toDto(draft, readPayload(draft.getItemsJson()));
    }

    @Transactional(readOnly = true)
    public SharedPlanViewDto getSharedPlan(String shareToken) {
        if (!StringUtils.hasText(shareToken)) {
            throw new IllegalArgumentException("Share token is required.");
        }
        PlanDraft draft = planDraftRepository.findByShareToken(shareToken.trim())
                .orElseThrow(() -> new IllegalArgumentException("Shared plan link not found or expired."));
        DraftPayload payload = readPayload(draft.getItemsJson());
        Student student = draft.getStudent();

        List<Course> cartEntities = payload.cartCourseIds() != null && !payload.cartCourseIds().isEmpty()
                ? courseRepository.findAllById(payload.cartCourseIds())
                : List.of();
        Map<Long, Course> byId = new LinkedHashMap<>();
        cartEntities.forEach(c -> byId.put(c.getId(), c));

        List<SharedPlanCourseDto> cartCourses = new ArrayList<>();
        double diffSum = 0;
        double weeklyHours = 0;
        for (Long cid : payload.cartCourseIds() != null ? payload.cartCourseIds() : List.<Long>of()) {
            Course c = byId.get(cid);
            if (c == null) continue;
            int cr = c.getCredits() != null ? c.getCredits() : 0;
            int df = c.getDifficulty() != null ? c.getDifficulty() : 3;
            diffSum += df;
            weeklyHours += cr * (1.2 + df * 0.35);
            cartCourses.add(new SharedPlanCourseDto(c.getCode(), c.getName(), cr, df, c.getSeason() != null ? c.getSeason() : "BOTH"));
        }

        Map<Integer, List<SharedPlanCourseDto>> roadmapBySem = new TreeMap<>();
        if (payload.roadmap() != null && !payload.roadmap().isEmpty()) {
            List<Long> rmIds = payload.roadmap().stream().map(RoadmapSlot::courseId).distinct().toList();
            Map<Long, Course> rmById = courseRepository.findAllById(rmIds).stream()
                    .collect(Collectors.toMap(Course::getId, c -> c, (a, b) -> a));
            for (RoadmapSlot slot : payload.roadmap()) {
                Course c = rmById.get(slot.courseId());
                if (c == null) continue;
                int cr = c.getCredits() != null ? c.getCredits() : 0;
                int df = c.getDifficulty() != null ? c.getDifficulty() : 3;
                roadmapBySem.computeIfAbsent(slot.semester(), k -> new ArrayList<>())
                        .add(new SharedPlanCourseDto(c.getCode(), c.getName(), cr, df, c.getSeason() != null ? c.getSeason() : "BOTH"));
            }
        }

        double avgDiff = cartCourses.isEmpty() ? 0.0 : Math.round((diffSum / cartCourses.size()) * 10.0) / 10.0;
        return new SharedPlanViewDto(
                draft.getShareToken(),
                draft.getName(),
                student != null ? student.getName() : "SDU Student",
                student != null && student.getMajor() != null ? student.getMajor().getName() : "Information Systems",
                student != null ? student.getCatalogYear() : null,
                draft.getPacingStrategy(),
                draft.getTotalCredits() != null ? draft.getTotalCredits() : 0,
                payload.cartCredits(),
                avgDiff,
                Math.round(weeklyHours * 10.0) / 10.0,
                draft.getApprovalStatus() != null ? draft.getApprovalStatus() : "DRAFT",
                cartCourses,
                roadmapBySem,
                draft.getUpdatedAt()
        );
    }

    @Transactional(readOnly = true)
    public PlanDiffDto compareDrafts(String studentId, Long leftId, Long rightId) {
        PlanDraft leftDraft = planDraftRepository.findByIdAndStudent_StudentId(leftId, studentId)
                .orElseThrow(() -> new IllegalArgumentException("Left draft not found: " + leftId));
        PlanDraft rightDraft = planDraftRepository.findByIdAndStudent_StudentId(rightId, studentId)
                .orElseThrow(() -> new IllegalArgumentException("Right draft not found: " + rightId));

        PlanDiffSideDto leftSide = buildDiffSide(leftDraft);
        PlanDiffSideDto rightSide = buildDiffSide(rightDraft);

        Set<String> leftSet = new LinkedHashSet<>(leftSide.cartCodes());
        Set<String> rightSet = new LinkedHashSet<>(rightSide.cartCodes());

        List<String> shared = leftSet.stream().filter(rightSet::contains).toList();
        List<String> onlyLeft = leftSet.stream().filter(c -> !rightSet.contains(c)).toList();
        List<String> onlyRight = rightSet.stream().filter(c -> !leftSet.contains(c)).toList();

        String recommendation;
        if (Math.abs(leftSide.cartCredits() - rightSide.cartCredits()) > 5) {
            PlanDiffSideDto lighter = leftSide.cartCredits() <= rightSide.cartCredits() ? leftSide : rightSide;
            recommendation = lighter.name() + " offers a lighter semester load (" + lighter.cartCredits()
                    + " ECTS, ~" + lighter.estimatedWeeklyHours() + " hrs/wk).";
        } else if (leftSide.year4Credits() != rightSide.year4Credits()) {
            PlanDiffSideDto internFriendly = leftSide.year4Credits() <= rightSide.year4Credits() ? leftSide : rightSide;
            recommendation = internFriendly.name() + " keeps Year 4 lighter (" + internFriendly.year4Credits()
                    + " ECTS) for internships.";
        } else {
            PlanDiffSideDto lowerDiff = leftSide.avgDifficulty() <= rightSide.avgDifficulty() ? leftSide : rightSide;
            recommendation = lowerDiff.name() + " has lower average difficulty (" + lowerDiff.avgDifficulty() + "/5).";
        }

        return new PlanDiffDto(leftSide, rightSide, shared, onlyLeft, onlyRight, recommendation);
    }

    @Transactional
    public PlanDraftDto submitForApproval(String studentId, Long draftId) {
        PlanDraft draft = planDraftRepository.findByIdAndStudent_StudentId(draftId, studentId)
                .orElseThrow(() -> new IllegalArgumentException("Plan draft not found: " + draftId));
        draft.setApprovalStatus("SUBMITTED");
        draft.setSubmittedAt(LocalDateTime.now());
        draft.setUpdatedAt(LocalDateTime.now());
        PlanDraft saved = planDraftRepository.saveAndFlush(draft);
        return toDto(saved, readPayload(saved.getItemsJson()));
    }

    @Transactional(readOnly = true)
    public List<AdvisorSubmissionDto> getAdvisorSubmissions() {
        List<PlanDraft> drafts = planDraftRepository.findByApprovalStatusNotOrderByUpdatedAtDesc("DRAFT");
        return drafts.stream()
                .sorted(Comparator
                        .comparingInt((PlanDraft d) -> "SUBMITTED".equals(d.getApprovalStatus()) ? 0 : 1)
                        .thenComparing(d -> d.getSubmittedAt() != null ? d.getSubmittedAt() : d.getUpdatedAt(),
                                Comparator.reverseOrder()))
                .map(draft -> {
                    Student student = draft.getStudent();
                    DraftPayload payload = readPayload(draft.getItemsJson());
                    String formattedGpa = "N/A";
                    if (student != null && student.getId() != null) {
                        List<CompletedCourseDto> completed = courseCompletionRepository.findForStudent(student.getId())
                                .stream().map(CompletedCourseDto::of).toList();
                        Double gpa = cumulativeGpaService.calculate(completed);
                        if (gpa == null) gpa = student.getGpa();
                        if (gpa != null) formattedGpa = String.format(Locale.US, "%.2f", gpa);
                    }
                    String summary = StringUtils.hasText(payload.cartCodesSummary())
                            ? payload.cartCodesSummary()
                            : ("4-year roadmap (" + (payload.roadmap() != null ? payload.roadmap().size() : 0) + " courses)");
                    return new AdvisorSubmissionDto(
                            draft.getId(),
                            draft.getName(),
                            student != null ? student.getStudentId() : "-",
                            student != null ? student.getName() : "Student",
                            student != null && student.getMajor() != null ? student.getMajor().getName() : "Information Systems",
                            formattedGpa,
                            draft.getPacingStrategy(),
                            draft.getTotalCredits() != null ? draft.getTotalCredits() : 0,
                            payload.cartCredits(),
                            summary,
                            draft.getApprovalStatus(),
                            draft.getAdvisorComment(),
                            draft.getReviewedBy(),
                            draft.getSubmittedAt(),
                            draft.getReviewedAt()
                    );
                })
                .toList();
    }

    @Transactional
    public AdvisorSubmissionDto reviewDraft(Long draftId, String advisorName, String decision, String comment) {
        PlanDraft draft = planDraftRepository.findById(draftId)
                .orElseThrow(() -> new IllegalArgumentException("Plan draft not found: " + draftId));

        String upper = decision != null ? decision.trim().toUpperCase(Locale.ROOT) : "";
        if (!"APPROVED".equals(upper) && !"REJECTED".equals(upper)) {
            throw new IllegalArgumentException("Review decision must be APPROVED or REJECTED.");
        }
        String trimmedComment = comment != null ? comment.trim() : "";
        if ("REJECTED".equals(upper) && trimmedComment.isEmpty()) {
            throw new IllegalArgumentException("Please provide feedback when requesting changes.");
        }
        if (trimmedComment.length() > 500) {
            trimmedComment = trimmedComment.substring(0, 500);
        }

        draft.setApprovalStatus(upper);
        draft.setAdvisorComment(trimmedComment.isEmpty() ? null : trimmedComment);
        draft.setReviewedBy(StringUtils.hasText(advisorName) ? advisorName.trim() : "Faculty Advisor");
        draft.setReviewedAt(LocalDateTime.now());
        draft.setUpdatedAt(LocalDateTime.now());
        PlanDraft saved = planDraftRepository.saveAndFlush(draft);

        return getAdvisorSubmissions().stream()
                .filter(s -> s.draftId().equals(saved.getId()))
                .findFirst()
                .orElseThrow();
    }

    private PlanDiffSideDto buildDiffSide(PlanDraft draft) {
        DraftPayload payload = readPayload(draft.getItemsJson());
        List<Long> cartIds = payload.cartCourseIds() != null ? payload.cartCourseIds() : List.of();
        Map<Long, Course> byId = cartIds.isEmpty() ? Map.of() : courseRepository.findAllById(cartIds).stream()
                .collect(Collectors.toMap(Course::getId, c -> c, (a, b) -> a));
        List<String> cartCodes = new ArrayList<>();
        double diffSum = 0;
        double weeklyHours = 0;
        for (Long cid : cartIds) {
            Course c = byId.get(cid);
            if (c == null) continue;
            cartCodes.add(c.getCode());
            int cr = c.getCredits() != null ? c.getCredits() : 0;
            int df = c.getDifficulty() != null ? c.getDifficulty() : 3;
            diffSum += df;
            weeklyHours += cr * (1.2 + df * 0.35);
        }
        int year4Credits = 0;
        if (payload.roadmap() != null && !payload.roadmap().isEmpty()) {
            List<Long> rmIds = payload.roadmap().stream().filter(s -> s.semester() >= 7).map(RoadmapSlot::courseId).distinct().toList();
            if (!rmIds.isEmpty()) {
                Map<Long, Course> rmById = courseRepository.findAllById(rmIds).stream()
                        .collect(Collectors.toMap(Course::getId, c -> c, (a, b) -> a));
                for (RoadmapSlot s : payload.roadmap()) {
                    if (s.semester() >= 7 && rmById.containsKey(s.courseId())) {
                        Course c = rmById.get(s.courseId());
                        year4Credits += c.getCredits() != null ? c.getCredits() : 0;
                    }
                }
            }
        }
        double avgDiff = cartCodes.isEmpty() ? 0.0 : Math.round((diffSum / cartCodes.size()) * 10.0) / 10.0;
        return new PlanDiffSideDto(
                draft.getId(),
                draft.getName(),
                draft.getPacingStrategy(),
                draft.getTotalCredits() != null ? draft.getTotalCredits() : 0,
                payload.cartCredits(),
                avgDiff,
                Math.round(weeklyHours * 10.0) / 10.0,
                year4Credits,
                cartCodes
        );
    }

    private PlanDraftDto toDto(PlanDraft draft, DraftPayload payload) {
        int cartCount = payload.cartCourseIds() != null ? payload.cartCourseIds().size() : 0;
        int roadmapCount = payload.roadmap() != null ? payload.roadmap().size() : 0;
        String summary = StringUtils.hasText(payload.cartCodesSummary())
                ? payload.cartCodesSummary()
                : (roadmapCount > 0 ? ("4-year roadmap (" + roadmapCount + " courses)") : "Empty draft");

        return new PlanDraftDto(
                draft.getId(),
                draft.getName(),
                draft.getPacingStrategy(),
                draft.getTotalCredits() != null ? draft.getTotalCredits() : 0,
                payload.cartCredits(),
                cartCount,
                roadmapCount,
                summary,
                draft.getUpdatedAt(),
                draft.getShareToken(),
                draft.getApprovalStatus() != null ? draft.getApprovalStatus() : "DRAFT",
                draft.getAdvisorComment(),
                draft.getReviewedBy(),
                draft.getSubmittedAt(),
                draft.getReviewedAt()
        );
    }

    private String writePayload(DraftPayload payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize plan draft", ex);
        }
    }

    private DraftPayload readPayload(String json) {
        if (!StringUtils.hasText(json)) {
            return new DraftPayload(List.of(), 0, "", List.of(), 0);
        }
        try {
            return objectMapper.readValue(json, DraftPayload.class);
        } catch (JsonProcessingException ex) {
            return new DraftPayload(List.of(), 0, "", List.of(), 0);
        }
    }

    public record DraftPayload(
            List<Long> cartCourseIds,
            int cartCredits,
            String cartCodesSummary,
            List<RoadmapSlot> roadmap,
            int roadmapCredits
    ) {}

    public record RoadmapSlot(Long courseId, int semester) {}
}
