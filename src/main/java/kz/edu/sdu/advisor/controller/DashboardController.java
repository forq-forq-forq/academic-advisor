package kz.edu.sdu.advisor.controller;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpSession;
import kz.edu.sdu.advisor.model.Course;
import kz.edu.sdu.advisor.model.Student;
import kz.edu.sdu.advisor.model.dto.AcademicStandingDto;
import kz.edu.sdu.advisor.model.dto.ChatTurnDto;
import kz.edu.sdu.advisor.model.dto.CompletedCourseDto;
import kz.edu.sdu.advisor.model.dto.CourseRecommendationDto;
import kz.edu.sdu.advisor.model.dto.EnrolledCourseDto;
import kz.edu.sdu.advisor.model.dto.SemesterGpaPointDto;
import kz.edu.sdu.advisor.repository.CourseCompletionRepository;
import kz.edu.sdu.advisor.repository.CourseRepository;
import kz.edu.sdu.advisor.service.AcademicContextService;
import kz.edu.sdu.advisor.service.AiService;
import kz.edu.sdu.advisor.service.AuthSessionHelper;
import kz.edu.sdu.advisor.service.CumulativeGpaService;
import kz.edu.sdu.advisor.service.DocumentIntelligenceService;
import kz.edu.sdu.advisor.service.RecommendedActionService;
import kz.edu.sdu.advisor.service.RegistrationAlertService;
import kz.edu.sdu.advisor.service.SemesterPlanService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Serves the student dashboard and handles chat message processing.
 *
 * <p>GET  /dashboard      — renders the dashboard page (requires session).
 * <p>POST /dashboard/chat — accepts a student message, calls AiService,
 *                           and returns the AI reply as JSON for the frontend.
 */
@Slf4j
@Controller
@RequiredArgsConstructor
public class DashboardController {

    private final AuthSessionHelper authSessionHelper;
    private final AiService aiService;
    private final CourseCompletionRepository courseCompletionRepository;
    private final CourseRepository courseRepository;
    private final CumulativeGpaService cumulativeGpaService;
    private final AcademicContextService academicContextService;
    private final SemesterPlanService semesterPlanService;
    private final RegistrationAlertService registrationAlertService;
    private final RecommendedActionService recommendedActionService;
    private final DocumentIntelligenceService documentIntelligenceService;
    private final ObjectMapper objectMapper;

    @GetMapping("/dashboard")
    public String showDashboard(HttpSession session, Model model) {
        Student student = authSessionHelper.resolveAuthenticatedStudent(session).orElse(null);
        if (student == null) {
            return "redirect:/login";
        }

        var completedCourses = courseCompletionRepository.findForStudent(student.getId())
                .stream().map(CompletedCourseDto::of).toList();
        var completedCodes = completedCourses.stream()
                .map(CompletedCourseDto::code)
                .collect(java.util.stream.Collectors.toSet());
        AcademicStandingDto academicStanding = AcademicStandingDto.of(student,
                cumulativeGpaService.calculate(completedCourses));
        List<EnrolledCourseDto> enrolledCourses = academicStanding.enrolledCourses().stream()
                .map(e -> new EnrolledCourseDto(
                        e.id(), e.code(), e.name(), e.credits(), e.formattedCredits(),
                        completedCodes.contains(e.code())))
                .toList();
        List<SemesterGpaPointDto> gpaTrend = cumulativeGpaService.calculateSemesterTrend(completedCourses);
        String gpaTrendJson = "[]";
        try {
            gpaTrendJson = objectMapper.writeValueAsString(gpaTrend);
        } catch (JsonProcessingException ignored) {}

        model.addAttribute("student", student);
        model.addAttribute("standing", academicStanding);
        model.addAttribute("enrolledCourses", enrolledCourses);
        model.addAttribute("completedCourses", completedCourses);
        model.addAttribute("gpaTrend", gpaTrend);
        model.addAttribute("gpaTrendJson", gpaTrendJson);
        model.addAttribute("activePage", "dashboard");
        model.addAttribute("registrationAlert", registrationAlertService.getActiveAlertForStudent(student.getStudentId()).orElse(null));
        model.addAttribute("recommendedAction", recommendedActionService.determineNextAction(
                student, academicStanding.completedCredits(), academicStanding.enrolledCredits()));
        return "dashboard";
    }

    /**
     * Processes a chat message submitted via AJAX.
     *
     * @param message the student's query text
     * @param session the current HTTP session (must be authenticated)
     * @return JSON object with either {@code reply} (AI text) or {@code error}
     */
    @PostMapping({"/dashboard/chat", "/api/chat"})
    @ResponseBody
    public ResponseEntity<Map<String, Object>> chat(
            @RequestParam("message") String message,
            @RequestParam(value = "page", required = false) String page,
            @RequestParam(value = "context", required = false) String runtimeContext,
            @RequestParam(value = "history", required = false) String historyJson,
            HttpSession session) {

        Student student = authSessionHelper.resolveAuthenticatedStudent(session).orElse(null);
        if (student == null) {
            return ResponseEntity.status(401)
                    .body(Map.of("error", "Session expired. Please log in again."));
        }

        String trimmed = message == null ? "" : message.trim();
        if (trimmed.isEmpty()) {
            return ResponseEntity.badRequest()
                    .body(Map.of("error", "Message cannot be empty."));
        }

        boolean includePlan = semesterPlanService.shouldIncludeRecommendations(trimmed);
        List<CourseRecommendationDto> recommendations = includePlan
                ? semesterPlanService.buildRecommendedPlan(student, trimmed)
                : List.of();
        List<ChatTurnDto> history = parseHistory(historyJson);

        try {
            String reply;
            if (history.isEmpty()) {
                String contextualPrompt = academicContextService.buildContextualPrompt(
                        student, trimmed, page, runtimeContext, recommendations);
                reply = aiService.sendPrompt(contextualPrompt);
            } else {
                String systemContext = academicContextService.buildSystemContext(
                        student, page, runtimeContext, recommendations, trimmed);
                reply = aiService.sendConversation(systemContext, history, trimmed);
            }
            if (reply == null || reply.isBlank()) {
                reply = semesterPlanService.buildSmartFallbackReply(student, trimmed, page, recommendations);
            }
            return ResponseEntity.ok(Map.of(
                    "reply", reply,
                    "recommendations", recommendations
            ));
        } catch (Exception ex) {
            log.warn("Gemini API unavailable ({}), serving context-aware local advisor response", ex.getMessage());
            String fallbackReply = semesterPlanService.buildSmartFallbackReply(student, trimmed, page, recommendations);
            return ResponseEntity.ok(Map.of(
                    "reply", fallbackReply,
                    "recommendations", recommendations
            ));
        }
    }

    @PostMapping(value = "/dashboard/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter chatStream(
            @RequestParam("message") String message,
            @RequestParam(value = "page", required = false) String page,
            @RequestParam(value = "context", required = false) String runtimeContext,
            @RequestParam(value = "history", required = false) String historyJson,
            HttpSession session) {

        Student student = authSessionHelper.resolveAuthenticatedStudent(session).orElse(null);
        if (student == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Session expired. Please log in again.");
        }

        String trimmed = message == null ? "" : message.trim();
        if (trimmed.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Message cannot be empty.");
        }

        boolean includePlan = semesterPlanService.shouldIncludeRecommendations(trimmed);
        List<CourseRecommendationDto> recommendations = includePlan
                ? semesterPlanService.buildRecommendedPlan(student, trimmed)
                : List.of();
        List<ChatTurnDto> history = parseHistory(historyJson);
        String systemContext = academicContextService.buildSystemContext(
                student, page, runtimeContext, recommendations, trimmed);
        String fallbackReply = semesterPlanService.buildSmartFallbackReply(student, trimmed, page, recommendations);

        SseEmitter emitter = new SseEmitter(60_000L);
        CompletableFuture.runAsync(() -> {
            AtomicBoolean emittedAny = new AtomicBoolean(false);
            try {
                aiService.streamConversation(systemContext, history, trimmed, chunk -> {
                    if (chunk != null && !chunk.isEmpty()) {
                        try {
                            emitter.send(SseEmitter.event().name("chunk").data(Map.of("text", chunk)));
                            emittedAny.set(true);
                        } catch (IOException ioEx) {
                            throw new RuntimeException(ioEx);
                        }
                    }
                });
                if (!emittedAny.get()) {
                    streamTextInWords(emitter, fallbackReply);
                }
                emitter.send(SseEmitter.event().name("done").data(Map.of("recommendations", recommendations)));
                emitter.complete();
            } catch (Exception ex) {
                if (!emittedAny.get()) {
                    log.warn("Gemini SSE stream unavailable ({}), streaming context-aware fallback", ex.getMessage());
                    try {
                        streamTextInWords(emitter, fallbackReply);
                        emitter.send(SseEmitter.event().name("done").data(Map.of("recommendations", recommendations)));
                        emitter.complete();
                        return;
                    } catch (Exception fallbackEx) {
                        emitter.completeWithError(fallbackEx);
                        return;
                    }
                }
                try {
                    emitter.send(SseEmitter.event().name("done").data(Map.of("recommendations", recommendations)));
                    emitter.complete();
                } catch (Exception finishEx) {
                    emitter.completeWithError(finishEx);
                }
            }
        });
        return emitter;
    }

    private void streamTextInWords(SseEmitter emitter, String text) throws IOException, InterruptedException {
        if (text == null || text.isEmpty()) {
            return;
        }
        String[] tokens = text.split("(?<=\\s)");
        StringBuilder batch = new StringBuilder();
        int count = 0;
        for (String token : tokens) {
            batch.append(token);
            count++;
            if (count >= 3) {
                emitter.send(SseEmitter.event().name("chunk").data(Map.of("text", batch.toString())));
                batch.setLength(0);
                count = 0;
                Thread.sleep(16);
            }
        }
        if (batch.length() > 0) {
            emitter.send(SseEmitter.event().name("chunk").data(Map.of("text", batch.toString())));
        }
    }

    private List<ChatTurnDto> parseHistory(String historyJson) {
        if (historyJson == null || historyJson.isBlank()) {
            return List.of();
        }
        try {
            List<ChatTurnDto> turns = objectMapper.readValue(historyJson, new TypeReference<>() {});
            if (turns == null || turns.isEmpty()) {
                return List.of();
            }
            int start = Math.max(0, turns.size() - 12);
            return turns.subList(start, turns.size());
        } catch (Exception ex) {
            return List.of();
        }
    }

    @PostMapping("/api/chat/plan")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> buildPlan(
            @RequestParam(value = "focus", required = false) String focus,
            HttpSession session) {

        Student student = authSessionHelper.resolveAuthenticatedStudent(session).orElse(null);
        if (student == null) {
            return ResponseEntity.status(401)
                    .body(Map.of("error", "Session expired. Please log in again."));
        }

        String query = (focus == null || focus.isBlank()) ? "Build my next semester" : focus.trim();
        List<CourseRecommendationDto> recommendations = semesterPlanService.buildRecommendedPlan(student, query);
        String reply = semesterPlanService.buildFallbackAdvisorReply(student, recommendations);
        return ResponseEntity.ok(Map.of(
                "reply", reply,
                "recommendations", recommendations
        ));
    }

    @PostMapping("/api/copilot/analyze-syllabus")
    @ResponseBody
    public ResponseEntity<?> analyzeSyllabus(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "courseHint", required = false) String courseHint,
            HttpSession session) {
        Student student = authSessionHelper.resolveAuthenticatedStudent(session).orElse(null);
        if (student == null) {
            return ResponseEntity.status(401).body(Map.of("error", "Session expired. Please log in again."));
        }
        try {
            return ResponseEntity.ok(documentIntelligenceService.analyzeSyllabus(student, file, courseHint));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
        }
    }

    @PostMapping("/api/copilot/match-job")
    @ResponseBody
    public ResponseEntity<?> matchJob(
            @RequestParam("jobDescription") String jobDescription,
            HttpSession session) {
        Student student = authSessionHelper.resolveAuthenticatedStudent(session).orElse(null);
        if (student == null) {
            return ResponseEntity.status(401).body(Map.of("error", "Session expired. Please log in again."));
        }
        try {
            return ResponseEntity.ok(documentIntelligenceService.matchJobDescription(student, jobDescription));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
        }
    }

    @PostMapping("/api/copilot/simulate-gpa")
    @ResponseBody
    public ResponseEntity<?> simulateGpaFromCopilot(
            @RequestBody Map<String, Object> body,
            HttpSession session) {
        Student student = authSessionHelper.resolveAuthenticatedStudent(session).orElse(null);
        if (student == null) {
            return ResponseEntity.status(401).body(Map.of("error", "Session expired. Please log in again."));
        }
        if (body == null || !(body.get("grades") instanceof Map<?, ?> rawGrades) || rawGrades.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Provide at least one course code and grade to simulate."));
        }

        List<CompletedCourseDto> completed = courseCompletionRepository.findForStudent(student.getId())
                .stream()
                .map(CompletedCourseDto::of)
                .toList();
        Double baselineGpa = cumulativeGpaService.calculate(completed);
        double currentGpa = baselineGpa != null
                ? baselineGpa
                : (student.getGpa() != null ? student.getGpa() : 0.0);

        Map<String, CompletedCourseDto> simulatedByCode = new LinkedHashMap<>();
        for (CompletedCourseDto c : completed) {
            if (c.code() != null) {
                simulatedByCode.put(c.code().toUpperCase(Locale.ROOT), c);
            }
        }

        List<Map<String, Object>> simulatedCourseRows = new ArrayList<>();
        try {
            for (Map.Entry<?, ?> entry : rawGrades.entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null) continue;
                String code = String.valueOf(entry.getKey()).trim().toUpperCase(Locale.ROOT);
                String grade = String.valueOf(entry.getValue()).trim().toUpperCase(Locale.ROOT);
                Integer pts = cumulativeGpaService.gradePoints(grade);
                if (pts == null) {
                    return ResponseEntity.badRequest().body(Map.of("error", "Unsupported GPA grade for " + code + ": " + grade));
                }
                Course course = courseRepository.findByCode(code)
                        .orElseThrow(() -> new IllegalArgumentException("Course not found in catalog: " + code));
                int credits = course.getCredits() != null && course.getCredits() > 0 ? course.getCredits() : 5;
                CompletedCourseDto existing = simulatedByCode.get(code);
                boolean isRetake = existing != null;
                simulatedByCode.put(code, new CompletedCourseDto(
                        course.getCode(),
                        course.getName(),
                        credits,
                        grade,
                        "Simulated"
                ));
                simulatedCourseRows.add(Map.of(
                        "code", course.getCode(),
                        "name", course.getName(),
                        "credits", credits,
                        "grade", grade,
                        "points", String.format(Locale.US, "%.2f", pts / 100.0),
                        "retake", isRetake
                ));
            }
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
        }

        if (simulatedCourseRows.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "No valid course grades supplied for simulation."));
        }

        Double computedProjected = cumulativeGpaService.calculate(new ArrayList<>(simulatedByCode.values()));
        double projectedGpa = computedProjected != null ? computedProjected : currentGpa;
        double delta = BigDecimal.valueOf(projectedGpa - currentGpa)
                .setScale(2, RoundingMode.HALF_UP)
                .doubleValue();

        return ResponseEntity.ok(Map.of(
                "currentGpa", currentGpa,
                "projectedGpa", projectedGpa,
                "delta", delta,
                "scholarshipSafe", projectedGpa >= 3.00,
                "simulatedCourses", simulatedCourseRows
        ));
    }
}
