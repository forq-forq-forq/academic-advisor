package kz.edu.sdu.advisor.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import kz.edu.sdu.advisor.exception.GeminiApiException;
import jakarta.persistence.EntityManager;
import kz.edu.sdu.advisor.model.Course;
import kz.edu.sdu.advisor.model.CourseCompletion;
import kz.edu.sdu.advisor.model.CurriculumCourse;
import kz.edu.sdu.advisor.model.Student;
import kz.edu.sdu.advisor.model.dto.CartDto;
import kz.edu.sdu.advisor.model.dto.CompletedCourseDto;
import kz.edu.sdu.advisor.model.dto.JobMatchResultDto;
import kz.edu.sdu.advisor.model.dto.JobMatchedCourseDto;
import kz.edu.sdu.advisor.model.dto.LanguageExemptionResultDto;
import kz.edu.sdu.advisor.model.dto.SyllabusAnalysisDto;
import kz.edu.sdu.advisor.model.dto.TranscriptImportResultDto;
import kz.edu.sdu.advisor.repository.CartItemRepository;
import kz.edu.sdu.advisor.repository.CourseCompletionRepository;
import kz.edu.sdu.advisor.repository.CourseRepository;
import kz.edu.sdu.advisor.repository.CurriculumCourseRepository;
import kz.edu.sdu.advisor.repository.PrerequisiteRepository;
import kz.edu.sdu.advisor.repository.RoadmapItemRepository;
import kz.edu.sdu.advisor.repository.StudentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Provides v2.0 Document & Market Intelligence: PDF transcript import (US-32),
 * language certificate exemptions (US-33), syllabus PDF analysis (US-45),
 * and job-description to SDU elective matching (US-46).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DocumentIntelligenceService {

    private static final Pattern CODE_PATTERN = Pattern.compile("\\b([A-Z]{2,5}\\s?\\d{3})\\b");
    private static final Set<String> VALID_GRADES = Set.copyOf(TranscriptService.SUPPORTED_GRADES);

    private static final List<String> TRACKED_SKILLS = List.of(
            "Java", "Spring", "Spring Boot", "Python", "SQL", "PostgreSQL", "Docker", "Kubernetes",
            "CI/CD", "DevOps", "Linux", "Cloud", "AWS", "React", "TypeScript", "JavaScript", "HTML", "CSS",
            "Machine Learning", "AI", "LLM", "Data Analysis", "Pandas", "Statistics", "Cybersecurity",
            "Cryptography", "Networking", "Microservices", "Architecture", "Design Patterns", "Testing",
            "QA", "Agile", "Scrum", "Product", "Mobile", "Android", "REST API", "Databases"
    );

    private final AiService aiService;
    private final PdfTextExtractor pdfTextExtractor;
    private final SduTranscriptParser sduTranscriptParser;
    private final CourseRepository courseRepository;
    private final CourseCompletionRepository courseCompletionRepository;
    private final CartItemRepository cartItemRepository;
    private final RoadmapItemRepository roadmapItemRepository;
    private final CurriculumCourseRepository curriculumCourseRepository;
    private final PrerequisiteRepository prerequisiteRepository;
    private final StudentRepository studentRepository;
    private final TranscriptService transcriptService;
    private final CumulativeGpaService cumulativeGpaService;
    private final CartService cartService;
    private final ObjectMapper objectMapper;
    private final EntityManager entityManager;

    @Transactional
    public TranscriptImportResultDto importTranscriptPdf(String studentId, MultipartFile file) {
        return importTranscriptPdf(studentId, file, true);
    }

    @Transactional
    public TranscriptImportResultDto importTranscriptPdf(String studentId, MultipartFile file, boolean replaceExisting) {
        byte[] bytes = readRequiredFile(file, "Please choose a transcript PDF or text file to import.");
        String extractedText = pdfTextExtractor.extractText(bytes);
        SduTranscriptParser.ParsedTranscriptDocument parsedDoc = sduTranscriptParser.parse(extractedText);

        List<SduTranscriptParser.ParsedCourseRow> rows = new ArrayList<>(parsedDoc.courses());
        String engineUsed = "SDU PDF Transcript Parser";

        boolean hasStructuredRows = rows.stream().anyMatch(r -> r.ects() != null);
        if (rows.isEmpty() || !hasStructuredRows) {
            List<SduTranscriptParser.ParsedCourseRow> aiRows = tryExtractTranscriptWithGemini(bytes, extractedText);
            if (!aiRows.isEmpty()) {
                rows = aiRows;
                engineUsed = "Gemini Multimodal AI";
            }
        }

        if (rows.isEmpty()) {
            throw new IllegalArgumentException(
                    "No course codes and grades were detected in the uploaded transcript. "
                            + "Please upload a valid Russian or English SDU PDF transcript.");
        }

        Student student = studentRepository.findByStudentId(studentId)
                .orElseThrow(() -> new IllegalArgumentException("Student not found: " + studentId));
        Long studentDbId = student.getId();

        if (replaceExisting) {
            student.getCompletedCourses().clear();
            student.getEnrolledCourses().clear();
            studentRepository.saveAndFlush(student);
            courseCompletionRepository.deleteAllForStudent(studentDbId);
            roadmapItemRepository.deleteByStudent_StudentId(studentId);
            entityManager.flush();
            entityManager.clear();
            student = studentRepository.findByStudentId(studentId)
                    .orElseThrow(() -> new IllegalArgumentException("Student not found: " + studentId));
        }

        Map<String, Course> byCode = courseRepository.findAll(Sort.by("code")).stream()
                .collect(Collectors.toMap(c -> normalizeCode(c.getCode()), c -> c, (a, b) -> a));

        List<String> importedCourses = new ArrayList<>();
        List<String> enrolledCoursesLabel = new ArrayList<>();
        Set<Course> inProgressCourseEntities = new LinkedHashSet<>();
        Set<String> completedTerms = new LinkedHashSet<>();

        int createdCoursesCount = 0;
        int withdrawnCount = 0;
        int skippedCount = 0;
        int enrolledCredits = 0;

        for (SduTranscriptParser.ParsedCourseRow row : rows) {
            String code = normalizeCode(row.code());
            if (!StringUtils.hasText(code)) {
                skippedCount++;
                continue;
            }
            if ("WITHDRAWN".equals(row.status()) || "INCOMPLETE".equals(row.status())) {
                withdrawnCount++;
                continue;
            }

            Course course = byCode.get(code);
            if (course == null) {
                course = new Course();
                course.setCode(code);
                course.setName(StringUtils.hasText(row.title()) ? abbreviate(row.title(), 250) : code);
                course.setCredits(row.ects() != null ? row.ects() : 5);
                course.setDifficulty(3);
                course.setDescription("Imported from official SDU academic transcript.");
                course.setSeason("BOTH");
                course = courseRepository.saveAndFlush(course);
                byCode.put(code, course);
                createdCoursesCount++;
            }

            // Clear from cart if already completed or in-progress
            if (cartItemRepository.existsByStudent_StudentIdAndCourse_Id(studentId, course.getId())) {
                cartItemRepository.deleteByStudent_StudentIdAndCourse_Id(studentId, course.getId());
            }

            if ("IN_PROGRESS".equals(row.status())) {
                inProgressCourseEntities.add(course);
                enrolledCoursesLabel.add(code);
                enrolledCredits += course.getCredits() != null ? course.getCredits() : 0;
                continue;
            }

            if (!VALID_GRADES.contains(row.letterGrade())) {
                skippedCount++;
                continue;
            }

            String semester = TranscriptService.normalizeSemester(row.semester());
            if (StringUtils.hasText(semester)) {
                completedTerms.add(semester);
            }

            CourseCompletion.Id completionId = new CourseCompletion.Id(studentDbId, course.getId());
            Course finalCourse = course;
            CourseCompletion completion = courseCompletionRepository.findById(completionId)
                    .orElseGet(() -> new CourseCompletion(studentDbId, finalCourse, row.letterGrade(), semester));
            completion.setLetterGrade(row.letterGrade());
            completion.setSemesterTaken(semester);
            courseCompletionRepository.save(completion);
            importedCourses.add(code + " (" + row.letterGrade() + ")");
        }

        courseCompletionRepository.flush();
        entityManager.flush();
        entityManager.clear();

        Student reloaded = studentRepository.findByStudentId(studentId)
                .orElseThrow(() -> new IllegalArgumentException("Student not found: " + studentId));

        if (!inProgressCourseEntities.isEmpty()) {
            reloaded.setEnrolledCourses(new LinkedHashSet<>(inProgressCourseEntities));
        }

        Integer detectedSemester = null;
        if (!completedTerms.isEmpty() || !inProgressCourseEntities.isEmpty()) {
            int semCount = completedTerms.size() + (inProgressCourseEntities.isEmpty() ? 0 : 1);
            detectedSemester = Math.max(1, Math.min(8, semCount));
            reloaded.setCurrentSemester(detectedSemester);
        }
        if (parsedDoc.admissionYear() != null) {
            reloaded.setCatalogYear(parsedDoc.admissionYear());
        }

        List<CompletedCourseDto> completedDtos = transcriptService.getCompletedCourses(reloaded.getId());
        int totalEarnedCredits = completedDtos.stream()
                .mapToInt(c -> c.credits() != null ? c.credits() : 0)
                .sum();
        Double newGpa = cumulativeGpaService.calculate(completedDtos);
        reloaded.setGpa(newGpa != null ? newGpa : (parsedDoc.reportedGpa() != null ? parsedDoc.reportedGpa() : 0.0));
        studentRepository.saveAndFlush(reloaded);

        StringBuilder summary = new StringBuilder();
        summary.append("Imported ").append(importedCourses.size()).append(" completed course(s) (")
                .append(totalEarnedCredits).append(" ECTS");
        if (newGpa != null) {
            summary.append(String.format(Locale.US, ", GPA %.2f", newGpa));
        }
        summary.append(")");
        if (!inProgressCourseEntities.isEmpty()) {
            summary.append(", ").append(inProgressCourseEntities.size()).append(" in-progress (")
                    .append(enrolledCredits).append(" ECTS)");
        }
        if (withdrawnCount > 0) {
            summary.append(", ").append(withdrawnCount).append(" withdrawn skipped");
        }
        summary.append(" via ").append(engineUsed).append(".");

        return new TranscriptImportResultDto(
                importedCourses.size(),
                inProgressCourseEntities.size(),
                withdrawnCount,
                createdCoursesCount,
                totalEarnedCredits,
                enrolledCredits,
                detectedSemester,
                skippedCount,
                importedCourses,
                enrolledCoursesLabel,
                newGpa,
                engineUsed,
                summary.toString()
        );
    }

    @Transactional
    public LanguageExemptionResultDto applyLanguageCertificate(
            String studentId,
            String testType,
            String scoreText,
            MultipartFile file) {

        Student student = studentRepository.findByStudentId(studentId)
                .orElseThrow(() -> new IllegalArgumentException("Student not found: " + studentId));

        String rawDocText = "";
        if (file != null && !file.isEmpty()) {
            rawDocText = pdfTextExtractor.extractText(readBytesQuietly(file));
        }

        String resolvedType = StringUtils.hasText(testType) ? testType.trim().toUpperCase(Locale.ROOT) : "IELTS";
        double numericScore = resolveScore(resolvedType, scoreText, rawDocText);

        boolean qualifies = switch (resolvedType) {
            case "IELTS" -> numericScore >= 6.0 && numericScore <= 9.0;
            case "DUOLINGO" -> numericScore >= 105 && numericScore <= 160;
            case "TOEFL" -> numericScore >= 72 && numericScore <= 120;
            default -> throw new IllegalArgumentException("Unsupported certificate type: " + testType);
        };

        if (!qualifies) {
            throw new IllegalArgumentException(
                    resolvedType + " score " + scoreText + " does not meet the minimum SDU exemption threshold "
                            + "(IELTS >= 6.0, Duolingo >= 105, TOEFL iBT >= 72).");
        }

        String label = resolvedType + " " + formatScore(resolvedType, numericScore);
        String semesterLabel = "Exempt (" + label + ")";
        List<String> exempted = new ArrayList<>();
        int freedCredits = 0;

        for (String code : List.of("MDE190", "MDE191")) {
            Course langCourse = courseRepository.findByCode(code).orElse(null);
            if (langCourse != null) {
                transcriptService.saveCompletion(studentId, langCourse.getId(), "P", semesterLabel);
                exempted.add(code);
                freedCredits += langCourse.getCredits() != null ? langCourse.getCredits() : 0;
            }
        }

        student.setLanguageCertificate(label);
        studentRepository.save(student);

        String summary = "Verified " + label + ". Marked " + String.join(", ", exempted)
                + " as exempt (Pass), freeing " + freedCredits + " ECTS for electives.";
        return new LanguageExemptionResultDto(label, exempted, freedCredits, summary);
    }

    @Transactional(readOnly = true)
    public SyllabusAnalysisDto analyzeSyllabus(Student student, MultipartFile file, String courseHint) {
        byte[] bytes = readRequiredFile(file, "Please upload a PDF or text syllabus file.");
        String fileName = StringUtils.hasText(file.getOriginalFilename()) ? file.getOriginalFilename() : "syllabus.pdf";
        String extractedText = pdfTextExtractor.extractText(bytes);
        String careerGoal = student != null && StringUtils.hasText(student.getCareerGoal())
                ? student.getCareerGoal()
                : "Software Engineering";

        try {
            String prompt = """
                    Analyze the attached university course syllabus for an SDU student targeting career goal: "%s".
                    Course hint: "%s". Extracted text preview: "%s".
                    Return ONLY raw valid JSON (no markdown fences) with exact keys:
                    {"courseTitle":"string","estimatedWeeklyHours":integer_3_to_20,"estimatedDifficulty":integer_1_to_5,"careerRelevanceScore":integer_0_to_100,"techStack":["skill1","skill2"],"workloadSummary":"1-2 sentences","careerFitSummary":"1-2 sentences"}
                    """.formatted(
                    careerGoal,
                    StringUtils.hasText(courseHint) ? courseHint : fileName,
                    abbreviate(extractedText, 3000)
            );
            String reply = aiService.sendMultimodalPrompt(prompt, resolveMimeType(file), bytes);
            JsonNode json = objectMapper.readTree(stripJsonFences(reply));
            List<String> techStack = new ArrayList<>();
            if (json.has("techStack") && json.get("techStack").isArray()) {
                json.get("techStack").forEach(n -> {
                    if (StringUtils.hasText(n.asText())) techStack.add(n.asText().trim());
                });
            }
            return new SyllabusAnalysisDto(
                    fileName,
                    json.path("courseTitle").asText(inferCourseTitle(fileName, courseHint, extractedText)),
                    clamp(json.path("estimatedWeeklyHours").asInt(8), 2, 24),
                    clamp(json.path("estimatedDifficulty").asInt(3), 1, 5),
                    clamp(json.path("careerRelevanceScore").asInt(75), 5, 100),
                    techStack.isEmpty() ? detectSkills(extractedText) : techStack,
                    json.path("workloadSummary").asText("Balanced mix of lectures, labs, and project assessments."),
                    json.path("careerFitSummary").asText("Relevant to " + careerGoal + "."),
                    "Gemini Multimodal AI"
            );
        } catch (IOException | RuntimeException ex) {
            log.debug("Using deterministic syllabus analyzer fallback: {}", ex.getMessage());
            return buildHeuristicSyllabusAnalysis(fileName, courseHint, extractedText, careerGoal);
        }
    }

    @Transactional(readOnly = true)
    public JobMatchResultDto matchJobDescription(Student student, String jobDescription) {
        if (!StringUtils.hasText(jobDescription) || jobDescription.trim().length() < 15) {
            throw new IllegalArgumentException("Paste a job description (at least 15 characters) to match courses.");
        }
        String text = jobDescription.trim();
        List<String> extractedSkills = detectSkills(text);
        if (extractedSkills.isEmpty()) {
            extractedSkills = extractFallbackKeywords(text);
        }

        List<Course> allCourses = courseRepository.findAll(Sort.by("code"));
        Set<String> completedCodes = student != null
                ? transcriptService.getCompletedCourses(student.getId()).stream()
                        .map(CompletedCourseDto::code)
                        .collect(Collectors.toSet())
                : Set.of();

        CartDto cart = student != null ? cartService.getCart(student.getStudentId()) : null;
        Set<Long> inCartIds = cart != null && cart.items() != null
                ? cart.items().stream().map(i -> i.courseId()).collect(Collectors.toSet())
                : Set.of();

        Map<Long, CurriculumCourse> curriculumByCourseId = (student != null && student.getMajor() != null && student.getCatalogYear() != null)
                ? curriculumCourseRepository.findByMajorAndCatalogYearOrderBySemesterAsc(student.getMajor(), student.getCatalogYear())
                        .stream().collect(Collectors.toMap(cc -> cc.getCourse().getId(), cc -> cc, (a, b) -> a))
                : Map.of();

        Map<Long, List<String>> prereqsByCourseId = prerequisiteRepository.findAll().stream()
                .collect(Collectors.groupingBy(
                        p -> p.getCourse().getId(),
                        Collectors.mapping(p -> p.getPrerequisiteCourse().getCode(), Collectors.toList())
                ));

        List<String> lowerTokens = tokenize(text);
        List<JobMatchedCourseDto> ranked = new ArrayList<>();

        for (Course course : allCourses) {
            String corpus = (course.getCode() + " " + course.getName() + " "
                    + (course.getDescription() != null ? course.getDescription() : "")).toLowerCase(Locale.ROOT);
            List<String> matchedSkills = new ArrayList<>();
            int score = 0;

            for (String skill : extractedSkills) {
                if (corpus.contains(skill.toLowerCase(Locale.ROOT))) {
                    matchedSkills.add(skill);
                    score += 24;
                }
            }
            for (String token : lowerTokens) {
                if (token.length() >= 4 && corpus.contains(token)) {
                    score += 5;
                }
            }

            CurriculumCourse cc = curriculumByCourseId.get(course.getId());
            if (cc != null && "ELECTIVE".equalsIgnoreCase(cc.getCourseType()) && score > 0) {
                score += 10;
            }
            boolean completed = completedCodes.contains(course.getCode());
            if (!completed && score > 0) {
                score += 8;
            }

            if (score <= 0) {
                continue;
            }

            int normalizedScore = Math.min(99, Math.max(35, score));
            List<String> reqs = prereqsByCourseId.getOrDefault(course.getId(), List.of());
            boolean prereqsMet = completedCodes.containsAll(reqs);
            String reason = matchedSkills.isEmpty()
                    ? "Strong topical overlap with role responsibilities."
                    : "Covers " + String.join(", ", matchedSkills) + ".";

            ranked.add(new JobMatchedCourseDto(
                    course.getId(),
                    course.getCode(),
                    course.getName(),
                    course.getCredits() != null ? course.getCredits() : 0,
                    course.getDifficulty() != null ? course.getDifficulty() : 3,
                    normalizedScore,
                    matchedSkills,
                    completed,
                    prereqsMet,
                    inCartIds.contains(course.getId()),
                    reason
            ));
        }

        ranked.sort(Comparator.comparingInt(JobMatchedCourseDto::relevanceScore).reversed()
                .thenComparing(JobMatchedCourseDto::completed));
        List<JobMatchedCourseDto> topMatches = ranked.stream().limit(8).toList();

        String engineUsed = "SDU Curriculum Skill Matcher";
        String summary;
        try {
            if (!topMatches.isEmpty()) {
                String matchCodes = topMatches.stream().limit(4)
                        .map(m -> m.code() + " (" + m.name() + ", " + m.relevanceScore() + "% fit)")
                        .collect(Collectors.joining("; "));
                summary = aiService.sendPrompt(
                        "In 2 concise sentences, explain how these SDU courses prepare the student for this role ("
                                + String.join(", ", extractedSkills) + "): " + matchCodes);
                engineUsed = "Gemini AI + SDU Catalog Matcher";
            } else {
                summary = "No exact catalog overlaps found. Try pasting technical skills, frameworks, or domain keywords.";
            }
        } catch (RuntimeException ex) {
            summary = topMatches.isEmpty()
                    ? "No strong technical keyword matches found in the SDU course catalog."
                    : "Identified " + extractedSkills.size() + " key skill(s) and ranked top "
                            + topMatches.size() + " matching SDU courses.";
        }

        return new JobMatchResultDto(extractedSkills, topMatches, summary, engineUsed);
    }

    private List<SduTranscriptParser.ParsedCourseRow> tryExtractTranscriptWithGemini(
            byte[] bytes,
            String extractedText) {
        try {
            String prompt = """
                    Extract ALL academic courses from this SDU university transcript (it may be in Russian or English).
                    Skip the grading scale legend and student orders tables.
                    For semester format "YYYY - YYYY. 1" use "Fall YYYY", and for "YYYY - YYYY. 2" use "Spring YYYY+1".
                    For grade "IP" use status "IN_PROGRESS". For "W" use status "WITHDRAWN". Otherwise use "COMPLETED".
                    Extracted text preview: "%s".
                    Return ONLY a valid JSON array with exact keys:
                    [{"code":"CSS105","name":"Programming","ects":5,"grade":"A","semester":"Fall 2024","status":"COMPLETED"}]
                    """.formatted(abbreviate(extractedText, 3500));
            String reply = aiService.sendMultimodalPrompt(prompt, "application/pdf", bytes);
            List<Map<String, Object>> rawList = objectMapper.readValue(
                    stripJsonFences(reply), new TypeReference<>() {});
            List<SduTranscriptParser.ParsedCourseRow> parsed = new ArrayList<>();
            for (Map<String, Object> item : rawList) {
                String code = normalizeCode(item.get("code") != null ? String.valueOf(item.get("code")) : "");
                String name = item.get("name") != null ? String.valueOf(item.get("name")).trim() : code;
                Integer ects = null;
                if (item.get("ects") instanceof Number n) {
                    ects = n.intValue();
                } else if (item.get("ects") != null) {
                    try { ects = Integer.parseInt(String.valueOf(item.get("ects")).trim()); } catch (NumberFormatException ignored) {}
                }
                String grade = item.get("grade") != null ? String.valueOf(item.get("grade")).trim().toUpperCase(Locale.ROOT) : "";
                String semester = item.get("semester") != null && StringUtils.hasText(String.valueOf(item.get("semester")))
                        ? String.valueOf(item.get("semester")).trim() : "Imported PDF";
                String statusRaw = item.get("status") != null ? String.valueOf(item.get("status")).trim().toUpperCase(Locale.ROOT) : "";
                String status = "IP".equals(grade) || "IN_PROGRESS".equals(statusRaw)
                        ? "IN_PROGRESS"
                        : ("W".equals(grade) || "WITHDRAWN".equals(statusRaw) ? "WITHDRAWN" : "COMPLETED");
                if (StringUtils.hasText(code) && (VALID_GRADES.contains(grade) || "IN_PROGRESS".equals(status) || "WITHDRAWN".equals(status))) {
                    parsed.add(new SduTranscriptParser.ParsedCourseRow(code, name, ects, ects, null, grade, semester, status));
                }
            }
            return parsed;
        } catch (IOException | RuntimeException ex) {
            log.debug("Gemini transcript extraction unavailable: {}", ex.getMessage());
            return List.of();
        }
    }

    private SyllabusAnalysisDto buildHeuristicSyllabusAnalysis(
            String fileName,
            String courseHint,
            String text,
            String careerGoal) {
        List<String> skills = detectSkills(text);
        String lower = text.toLowerCase(Locale.ROOT);

        int difficulty = 3;
        if (lower.contains("capstone") || lower.contains("thesis") || lower.contains("distributed")
                || lower.contains("neural") || lower.contains("compiler") || lower.contains("proof")) {
            difficulty = 4;
        }
        if (lower.contains("final project") && lower.contains("midterm") && skills.size() >= 4) {
            difficulty = Math.min(5, difficulty + 1);
        } else if (lower.contains("introductory") || lower.contains("beginner")) {
            difficulty = 2;
        }

        int weeklyHours = 5 + difficulty * 2 + Math.min(4, skills.size() / 2);
        List<String> goalTokens = tokenize(careerGoal);
        long overlap = goalTokens.stream().filter(t -> t.length() >= 3 && lower.contains(t)).count();
        int careerScore = clamp((int) (52 + overlap * 14 + skills.size() * 4), 45, 97);

        String title = inferCourseTitle(fileName, courseHint, text);
        String workloadSummary = "Estimated ~" + weeklyHours + " hrs/week based on syllabus topics"
                + (lower.contains("project") ? " including practical project deliverables." : " across lectures and labs.");
        String fitSummary = skills.isEmpty()
                ? "Provides solid academic foundations aligned with " + careerGoal + "."
                : "Directly builds " + String.join(", ", skills.stream().limit(5).toList())
                        + " skills relevant to " + careerGoal + ".";

        return new SyllabusAnalysisDto(
                fileName,
                title,
                weeklyHours,
                difficulty,
                careerScore,
                skills.isEmpty() ? List.of("Academic Writing", "Problem Solving") : skills,
                workloadSummary,
                fitSummary,
                "Curriculum Syllabus Analyzer"
        );
    }

    private double resolveScore(String testType, String scoreText, String docText) {
        String source = StringUtils.hasText(scoreText) ? scoreText : docText;
        if (!StringUtils.hasText(source)) {
            throw new IllegalArgumentException("Enter your official score or upload the score certificate file.");
        }
        Matcher m = Pattern.compile("(\\d+(?:\\.\\d+)?)").matcher(source);
        if (!m.find()) {
            throw new IllegalArgumentException("Could not parse numeric score for " + testType + ".");
        }
        return Double.parseDouble(m.group(1));
    }

    private String formatScore(String testType, double score) {
        if ("IELTS".equals(testType)) {
            return String.format(Locale.US, "%.1f", score);
        }
        return String.valueOf((int) Math.round(score));
    }

    private List<String> detectSkills(String text) {
        if (!StringUtils.hasText(text)) {
            return List.of();
        }
        String lower = text.toLowerCase(Locale.ROOT);
        Set<String> matched = new LinkedHashSet<>();
        for (String skill : TRACKED_SKILLS) {
            if (lower.contains(skill.toLowerCase(Locale.ROOT))) {
                matched.add(skill);
            }
        }
        return new ArrayList<>(matched);
    }

    private List<String> extractFallbackKeywords(String text) {
        List<String> tokens = tokenize(text);
        return tokens.stream()
                .filter(t -> t.length() >= 4)
                .distinct()
                .limit(6)
                .map(this::capitalize)
                .toList();
    }

    private List<String> tokenize(String text) {
        if (!StringUtils.hasText(text)) {
            return List.of();
        }
        String[] parts = text.toLowerCase(Locale.ROOT).split("[^a-z0-9]+");
        List<String> out = new ArrayList<>();
        for (String p : parts) {
            if (StringUtils.hasText(p)) {
                out.add(p);
            }
        }
        return out;
    }

    private byte[] readRequiredFile(MultipartFile file, String emptyMsg) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException(emptyMsg);
        }
        try {
            return file.getBytes();
        } catch (IOException ex) {
            throw new IllegalArgumentException("Could not read uploaded file.", ex);
        }
    }

    private byte[] readBytesQuietly(MultipartFile file) {
        try {
            return file.getBytes();
        } catch (IOException ex) {
            return new byte[0];
        }
    }

    private String resolveMimeType(MultipartFile file) {
        String ct = file.getContentType();
        if (StringUtils.hasText(ct) && (ct.contains("pdf") || ct.startsWith("text/"))) {
            return ct;
        }
        return "application/pdf";
    }

    private String inferCourseTitle(String fileName, String hint, String text) {
        if (StringUtils.hasText(hint)) {
            return hint.trim();
        }
        Matcher m = CODE_PATTERN.matcher(text.toUpperCase(Locale.ROOT));
        if (m.find()) {
            String code = normalizeCode(m.group(1));
            return courseRepository.findByCode(code)
                    .map(c -> c.getCode() + " — " + c.getName())
                    .orElse(code);
        }
        return fileName.replaceFirst("\\.[^.]+$", "").replace('_', ' ').replace('-', ' ');
    }

    private String normalizeCode(String raw) {
        return raw == null ? "" : raw.replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
    }

    private String stripJsonFences(String raw) {
        if (raw == null) return "";
        String cleaned = raw.trim();
        if (cleaned.startsWith("```")) {
            cleaned = cleaned.replaceFirst("^```[a-zA-Z]*\\s*", "");
            cleaned = cleaned.replaceFirst("\\s*```$", "");
        }
        return cleaned.trim();
    }

    private String abbreviate(String s, int maxLen) {
        if (s == null) return "";
        return s.length() <= maxLen ? s : s.substring(0, maxLen);
    }

    private String capitalize(String s) {
        if (!StringUtils.hasText(s)) return "";
        String lower = s.toLowerCase(Locale.ROOT);
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }

    private int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
