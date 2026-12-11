package kz.edu.sdu.advisor.service;

import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic parser for official SDU academic transcripts (both Russian and English TCPDF layouts).
 * Supports multi-line wrapped course titles, multi-page term headers (e.g. "2024 - 2025. 1"),
 * Pass (P), In-Progress (IP), Withdrawn (W), and simple text transcripts.
 */
@Component
public class SduTranscriptParser {

    private static final Pattern SDU_TERM_PATTERN = Pattern.compile(
            "^(20\\d{2})\\s*[-–]\\s*(20\\d{2})\\s*\\.\\s*([123])\\b.*$");
    private static final Pattern TEXT_TERM_PATTERN = Pattern.compile(
            "^(Fall|Spring|Summer|Осень|Весна|Лето)\\s+(20\\d{2})\\b.*$", Pattern.CASE_INSENSITIVE);

    private static final Pattern COURSE_ROW_START = Pattern.compile(
            "^(?:\\d{1,2}\\s+)?([A-Za-zА-Яа-я]{2,5}\\s?\\d{3})\\*{0,2}(?:\\s+(.*))?$");

    private static final Pattern GRADED_ROW_PATTERN = Pattern.compile(
            "^(?:(.+?)\\s+)?(\\d{1,2})\\s+(\\d{1,2})\\s+(\\d{1,3})\\s+(A-|А-|A|А|B\\+|В\\+|B-|В-|B|В|C\\+|С\\+|C-|С-|C|С|D\\+|D|FX|F|AW)\\s+(\\d(?:\\.\\d{1,2})?)(?:\\s+(?:Отлично|Хорошо|Удовлетворительно|Неудовлетворительно|Excellent|Good|Satisfactory|Unsatisfactory|Fail)(?:\\s+(.*))?|\\s+(.*))?$",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private static final Pattern PASS_ROW_WITH_PERCENT_PATTERN = Pattern.compile(
            "^(?:(.+?)\\s+)?(\\d{1,2})\\s+(\\d{1,2})\\s+(\\d{1,3})\\s+(P|Р|NP)(?:\\s+(?:Зачет|Незачет|Pass|Fail|Not Passed|Credit)(?:\\s+(.*))?)?$",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private static final Pattern PASS_ROW_NO_PERCENT_PATTERN = Pattern.compile(
            "^(?:(.+?)\\s+)?(\\d{1,2})\\s+(\\d{1,2})\\s+(P|Р|NP)(?:\\s+(?:Зачет|Незачет|Pass|Fail|Not Passed|Credit)(?:\\s+(.*))?)?$",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private static final Pattern STATUS_ROW_PATTERN = Pattern.compile(
            "^(?:(.+?)\\s+)?(\\d{1,2})\\s+(\\d{1,2})\\s+(IP|W|I)(?:\\s+(?:В процессе|In Progress|Отказ от предмета|Withdrawn|Незавершено|Incomplete)(?:\\s+(.*))?)?$",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private static final Pattern ADMISSION_DATE_PATTERN = Pattern.compile(
            "(?:Дата поступления|Admission Date|Date of admission)\\s*:?\\s*(?:\\d{2}\\.\\d{2}\\.)?(20\\d{2})",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private static final Pattern OVERALL_GPA_PATTERN = Pattern.compile(
            "(?:Общий средний балл|Overall GPA|Cumulative GPA)\\s*:?\\s*(\\d(?:\\.\\d{1,2})?)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private static final Pattern SUMMARY_GPA_PATTERN = Pattern.compile(
            "\\bGPA\\s*:\\s*(\\d(?:\\.\\d{1,2})?)\\b");

    private static final Pattern TOTAL_ECTS_PATTERN = Pattern.compile(
            "(?:Общее кол-во кредитов/ECTS|Total\\s+(?:number of\\s+)?credits/ECTS|Всего кредитов/ECTS)\\s*:?\\s*(\\d{1,3})",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private static final Set<String> VALID_GRADES = Set.copyOf(TranscriptService.SUPPORTED_GRADES);

    public ParsedTranscriptDocument parse(String rawText) {
        if (!StringUtils.hasText(rawText)) {
            return new ParsedTranscriptDocument(null, null, null, List.of());
        }

        String normalized = rawText
                .replace('\u00A0', ' ')
                .replace("\uFFFD", "-")
                .replace("\r\n", "\n")
                .replace('\r', '\n');

        Integer admissionYear = extractAdmissionYear(normalized);
        Double reportedGpa = extractReportedGpa(normalized);
        Integer reportedEcts = extractTotalEcts(normalized);

        String[] lines = normalized.split("\n");
        String activeSemester = "Imported PDF";
        StringBuilder currentRowBuffer = new StringBuilder();
        StringBuilder pendingTitlePreamble = new StringBuilder();
        Map<String, ParsedCourseRow> parsedByCode = new LinkedHashMap<>();
        boolean tableStopped = false;

        for (String rawLine : lines) {
            String line = rawLine == null ? "" : rawLine.trim().replaceAll("\\s+", " ");
            if (line.isEmpty()) {
                continue;
            }
            if (isStopSection(line)) {
                flushRow(currentRowBuffer, activeSemester, parsedByCode, pendingTitlePreamble);
                currentRowBuffer.setLength(0);
                pendingTitlePreamble.setLength(0);
                tableStopped = true;
                break;
            }
            if (isSubtotalLine(line)) {
                flushRow(currentRowBuffer, activeSemester, parsedByCode, pendingTitlePreamble);
                currentRowBuffer.setLength(0);
                pendingTitlePreamble.setLength(0);
                continue;
            }
            if (isNoiseLine(line)) {
                continue;
            }

            String detectedTerm = parseTermHeader(line);
            if (detectedTerm != null) {
                flushRow(currentRowBuffer, activeSemester, parsedByCode, pendingTitlePreamble);
                currentRowBuffer.setLength(0);
                pendingTitlePreamble.setLength(0);
                activeSemester = detectedTerm;
                continue;
            }

            if (isCourseRowStart(line)) {
                flushRow(currentRowBuffer, activeSemester, parsedByCode, pendingTitlePreamble);
                currentRowBuffer.setLength(0);
                currentRowBuffer.append(line);
            } else if (!isMetadataHeaderLine(line)) {
                if (currentRowBuffer.length() > 0 && isBufferCompleteStructuredRow(currentRowBuffer)) {
                    flushRow(currentRowBuffer, activeSemester, parsedByCode, pendingTitlePreamble);
                    currentRowBuffer.setLength(0);
                    pendingTitlePreamble.append(line);
                } else if (currentRowBuffer.length() > 0) {
                    currentRowBuffer.append(' ').append(line);
                } else if (!line.matches("^\\d+(?:\\s+\\d+)*$")) {
                    if (pendingTitlePreamble.length() > 0) {
                        pendingTitlePreamble.append(' ');
                    }
                    pendingTitlePreamble.append(line);
                }
            }
        }

        if (!tableStopped) {
            flushRow(currentRowBuffer, activeSemester, parsedByCode, pendingTitlePreamble);
        }

        return new ParsedTranscriptDocument(
                admissionYear,
                reportedGpa,
                reportedEcts,
                new ArrayList<>(parsedByCode.values())
        );
    }

    private boolean isBufferCompleteStructuredRow(StringBuilder buffer) {
        if (buffer == null || buffer.length() == 0) {
            return false;
        }
        String row = buffer.toString().trim().replaceAll("\\s+", " ");
        Matcher startMatcher = COURSE_ROW_START.matcher(row);
        if (!startMatcher.matches()) {
            return false;
        }
        String remainder = startMatcher.group(2) != null ? startMatcher.group(2).trim() : "";
        return !remainder.isEmpty() && tryParseStructuredRow(normalizeCode(startMatcher.group(1)), remainder, "Imported PDF") != null;
    }

    private void flushRow(
            StringBuilder buffer,
            String activeSemester,
            Map<String, ParsedCourseRow> out,
            StringBuilder pendingTitlePreamble) {
        if (buffer == null || buffer.length() == 0) {
            return;
        }
        String row = buffer.toString().trim().replaceAll("\\s+", " ");
        Matcher startMatcher = COURSE_ROW_START.matcher(row);
        if (!startMatcher.matches()) {
            return;
        }

        String rawCode = startMatcher.group(1);
        String code = normalizeCode(rawCode);
        if (!code.matches("^[A-Z]{2,5}\\d{3}$")) {
            return;
        }
        String remainder = startMatcher.group(2) != null ? startMatcher.group(2).trim() : "";
        if (remainder.isEmpty()) {
            return;
        }

        ParsedCourseRow parsed = tryParseStructuredRow(code, remainder, activeSemester);
        if (parsed == null) {
            parsed = tryParseSimpleRow(code, remainder, activeSemester);
        }
        if (parsed != null) {
            if (!StringUtils.hasText(parsed.title()) && pendingTitlePreamble != null && pendingTitlePreamble.length() > 0) {
                String fallbackTitle = cleanTitle(pendingTitlePreamble.toString());
                if (StringUtils.hasText(fallbackTitle)) {
                    parsed = new ParsedCourseRow(
                            parsed.code(), fallbackTitle, parsed.internalCredits(), parsed.ects(),
                            parsed.percent(), parsed.letterGrade(), parsed.semester(), parsed.status());
                }
            }
            if (pendingTitlePreamble != null) {
                pendingTitlePreamble.setLength(0);
            }
            out.put(code, parsed);
        }
    }

    private ParsedCourseRow tryParseStructuredRow(String code, String remainder, String activeSemester) {
        Matcher graded = GRADED_ROW_PATTERN.matcher(remainder);
        if (graded.matches()) {
            int internal = Integer.parseInt(graded.group(2));
            int ects = Integer.parseInt(graded.group(3));
            int percent = Integer.parseInt(graded.group(4));
            if (isValidCreditsAndPercent(internal, ects, percent)) {
                String title = cleanTitle(graded.group(1));
                if (!StringUtils.hasText(title)) {
                    String trailing = graded.group(7) != null ? graded.group(7) : graded.group(8);
                    title = cleanTitle(trailing);
                }
                String grade = normalizeCyrillicGradeChars(graded.group(5)).toUpperCase(Locale.ROOT);
                return new ParsedCourseRow(code, title, internal, ects, percent, grade, activeSemester, "COMPLETED");
            }
        }

        Matcher passPercent = PASS_ROW_WITH_PERCENT_PATTERN.matcher(remainder);
        if (passPercent.matches()) {
            int internal = Integer.parseInt(passPercent.group(2));
            int ects = Integer.parseInt(passPercent.group(3));
            int percent = Integer.parseInt(passPercent.group(4));
            if (isValidCreditsAndPercent(internal, ects, percent)) {
                String title = cleanTitle(passPercent.group(1));
                if (!StringUtils.hasText(title)) {
                    title = cleanTitle(passPercent.group(6));
                }
                String grade = normalizeCyrillicGradeChars(passPercent.group(5)).toUpperCase(Locale.ROOT);
                return new ParsedCourseRow(code, title, internal, ects, percent, grade, activeSemester, "COMPLETED");
            }
        }

        Matcher passNoPercent = PASS_ROW_NO_PERCENT_PATTERN.matcher(remainder);
        if (passNoPercent.matches()) {
            int internal = Integer.parseInt(passNoPercent.group(2));
            int ects = Integer.parseInt(passNoPercent.group(3));
            if (isValidCreditsAndPercent(internal, ects, null)) {
                String title = cleanTitle(passNoPercent.group(1));
                if (!StringUtils.hasText(title)) {
                    title = cleanTitle(passNoPercent.group(5));
                }
                String grade = normalizeCyrillicGradeChars(passNoPercent.group(4)).toUpperCase(Locale.ROOT);
                return new ParsedCourseRow(code, title, internal, ects, null, grade, activeSemester, "COMPLETED");
            }
        }

        Matcher status = STATUS_ROW_PATTERN.matcher(remainder);
        if (status.matches()) {
            int internal = Integer.parseInt(status.group(2));
            int ects = Integer.parseInt(status.group(3));
            if (isValidCreditsAndPercent(internal, ects, null)) {
                String title = cleanTitle(status.group(1));
                if (!StringUtils.hasText(title)) {
                    title = cleanTitle(status.group(5));
                }
                String codeStatus = status.group(4).toUpperCase(Locale.ROOT);
                String semanticStatus = switch (codeStatus) {
                    case "IP" -> "IN_PROGRESS";
                    case "W" -> "WITHDRAWN";
                    default -> "INCOMPLETE";
                };
                return new ParsedCourseRow(code, title, internal, ects, null, codeStatus, activeSemester, semanticStatus);
            }
        }

        return null;
    }

    private boolean isValidCreditsAndPercent(int internal, int ects, Integer percent) {
        return internal >= 0 && internal <= 15
                && ects >= 0 && ects <= 15
                && (percent == null || (percent >= 0 && percent <= 100));
    }

    private ParsedCourseRow tryParseSimpleRow(String code, String remainder, String activeSemester) {
        String[] tokens = remainder.replaceAll("[,;|()\\[\\]]", " ").split("\\s+");
        String detectedGrade = null;
        int gradeTokenIdx = -1;
        for (int i = tokens.length - 1; i >= 0; i--) {
            String candidate = normalizeCyrillicGradeChars(tokens[i].trim()).toUpperCase(Locale.ROOT);
            if (VALID_GRADES.contains(candidate)) {
                detectedGrade = candidate;
                gradeTokenIdx = i;
                break;
            }
        }
        if (detectedGrade == null) {
            return null;
        }

        StringBuilder titleSb = new StringBuilder();
        for (int i = 0; i < gradeTokenIdx; i++) {
            if (!tokens[i].matches("^\\d{1,3}(?:\\.\\d{1,2})?$")) {
                titleSb.append(tokens[i]).append(' ');
            }
        }
        String title = cleanTitle(titleSb.toString());
        String status = switch (detectedGrade) {
            case "IP" -> "IN_PROGRESS";
            case "W" -> "WITHDRAWN";
            case "I" -> "INCOMPLETE";
            default -> "COMPLETED";
        };
        return new ParsedCourseRow(code, title, null, null, null, detectedGrade, activeSemester, status);
    }

    private boolean isCourseRowStart(String line) {
        Matcher m = COURSE_ROW_START.matcher(line);
        if (!m.matches()) {
            return false;
        }
        String code = normalizeCode(m.group(1));
        return code.matches("^[A-Z]{2,5}\\d{3}$");
    }

    private String parseTermHeader(String line) {
        Matcher sdu = SDU_TERM_PATTERN.matcher(line);
        if (sdu.matches()) {
            String y1 = sdu.group(1);
            String y2 = sdu.group(2);
            return switch (sdu.group(3)) {
                case "1" -> "Fall " + y1;
                case "2" -> "Spring " + y2;
                default -> "Summer " + y2;
            };
        }
        Matcher textTerm = TEXT_TERM_PATTERN.matcher(line);
        if (textTerm.matches()) {
            String seasonRaw = textTerm.group(1).toLowerCase(Locale.ROOT);
            String season = switch (seasonRaw) {
                case "осень", "fall" -> "Fall";
                case "весна", "spring" -> "Spring";
                default -> "Summer";
            };
            return season + " " + textTerm.group(2);
        }
        return null;
    }

    private boolean isStopSection(String line) {
        String lower = line.toLowerCase(Locale.ROOT);
        return lower.startsWith("приказы относительно студента")
                || lower.startsWith("orders regarding")
                || lower.startsWith("student orders")
                || lower.startsWith("общий внутренний кредитный балл")
                || lower.startsWith("total internal credit")
                || lower.startsWith("общее кол-во внутренних кредитов")
                || lower.startsWith("total number of internal credits")
                || (lower.startsWith("оценка") && lower.contains("в процентах"))
                || lower.startsWith("grading scale")
                || lower.startsWith("grading system")
                || lower.startsWith("примечания")
                || lower.startsWith("notes :");
    }

    private boolean isSubtotalLine(String line) {
        return line.contains("SA:") || line.contains("GA:") || line.contains("SPA:") || line.contains("GPA:");
    }

    private boolean isNoiseLine(String line) {
        String lower = line.toLowerCase(Locale.ROOT);
        return lower.contains("sdu university")
                || lower.contains("abylaykhan")
                || lower.contains("абылай хан")
                || lower.contains("info@sdu.edu.kz")
                || lower.contains("www.sdu.edu.kz")
                || lower.contains("ezsigner.kz")
                || lower.contains("powered by tcpdf")
                || lower.contains("осы құжат")
                || lower.contains("электрондық цифрлық")
                || lower.contains("сәйкес қағаз")
                || lower.contains("qr коде")
                || lower.contains("подлинность документа")
                || line.matches("^\\d+\\s*/\\s*\\d+$")
                || line.matches("^\\d{2}\\.\\d{2}\\.\\d{2,4}\\s+\\d{2}:\\d{2}:\\d{2}.*$")
                || isTableHeaderLine(lower);
    }

    private boolean isTableHeaderLine(String lower) {
        return (lower.contains("код предмета") && lower.contains("название"))
                || (lower.contains("course code") && lower.contains("course"))
                || lower.equals("№")
                || lower.equals("код")
                || lower.equals("предмета")
                || lower.equals("кредит")
                || lower.equals("/ ects")
                || lower.contains("традиционная");
    }

    private boolean isMetadataHeaderLine(String line) {
        String lower = line.toLowerCase(Locale.ROOT);
        return lower.startsWith("академический транскрипт")
                || lower.startsWith("academic transcript")
                || lower.startsWith("№ обучающегося")
                || lower.startsWith("student id")
                || lower.startsWith("фамилия")
                || lower.startsWith("регистрационный")
                || lower.startsWith("дата ")
                || lower.startsWith("major program")
                || lower.startsWith("факультет")
                || lower.startsWith("faculty")
                || lower.startsWith("профессия")
                || lower.startsWith("major ")
                || lower.startsWith("язык обучения")
                || lower.startsWith("специалист центра");
    }

    private Integer extractAdmissionYear(String text) {
        Matcher m = ADMISSION_DATE_PATTERN.matcher(text);
        if (m.find()) {
            try {
                return Integer.parseInt(m.group(1));
            } catch (NumberFormatException ignored) {}
        }
        return null;
    }

    private Double extractReportedGpa(String text) {
        Matcher m = OVERALL_GPA_PATTERN.matcher(text);
        if (m.find()) {
            try {
                return Double.parseDouble(m.group(1));
            } catch (NumberFormatException ignored) {}
        }
        Double lastGpa = null;
        Matcher sm = SUMMARY_GPA_PATTERN.matcher(text);
        while (sm.find()) {
            try {
                lastGpa = Double.parseDouble(sm.group(1));
            } catch (NumberFormatException ignored) {}
        }
        return lastGpa;
    }

    private Integer extractTotalEcts(String text) {
        Matcher m = TOTAL_ECTS_PATTERN.matcher(text);
        if (m.find()) {
            try {
                return Integer.parseInt(m.group(1));
            } catch (NumberFormatException ignored) {}
        }
        return null;
    }

    private String normalizeCode(String raw) {
        if (raw == null) return "";
        String latinized = normalizeCyrillicGradeChars(raw);
        return latinized.replaceAll("[\\s*]+", "").toUpperCase(Locale.ROOT);
    }

    private String normalizeCyrillicGradeChars(String s) {
        return s.replace('А', 'A')
                .replace('а', 'a')
                .replace('В', 'B')
                .replace('С', 'C')
                .replace('с', 'c')
                .replace('Р', 'P')
                .replace('р', 'p');
    }

    private String cleanTitle(String raw) {
        if (!StringUtils.hasText(raw)) return "";
        String cleaned = raw.trim().replaceAll("\\s+", " ");
        // Strip leading serial number if stray
        cleaned = cleaned.replaceFirst("^\\d{1,2}\\s+", "");
        if (cleaned.matches("^[\\d\\s.,/%-]+$")) {
            return "";
        }
        return cleaned.length() > 240 ? cleaned.substring(0, 240).trim() : cleaned;
    }

    public record ParsedCourseRow(
            String code,
            String title,
            Integer internalCredits,
            Integer ects,
            Integer percent,
            String letterGrade,
            String semester,
            String status
    ) {}

    public record ParsedTranscriptDocument(
            Integer admissionYear,
            Double reportedGpa,
            Integer reportedEcts,
            List<ParsedCourseRow> courses
    ) {}
}
