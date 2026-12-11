package kz.edu.sdu.advisor.service;

import kz.edu.sdu.advisor.model.dto.CompletedCourseDto;
import kz.edu.sdu.advisor.model.dto.SemesterGpaPointDto;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SduTranscriptParserTest {

    private final SduTranscriptParser parser = new SduTranscriptParser();
    private final CumulativeGpaService gpaService = new CumulativeGpaService();
    private final PdfTextExtractor pdfTextExtractor = new PdfTextExtractor();

    static final String SAMPLE_RUSSIAN_SDU_TRANSCRIPT = """
            АКАДЕМИЧЕСКИЙ ТРАНСКРИПТ
            № обучающегося : 240103174 Фамилия - имя : Игонин Никита
            Регистрационный номер : DS.08.1-21/26.11500 Дата выдачи : 13.11.2026
            Дата поступления : 23.08.2024 Дата окончания
            Major program
            Факультет/школа : Школа информационных технологий и прикладной математики Язык обучения : английский
            Профессия : 6B06101 Информационные системы Степень : Бакалавриат
            № Код предмета Название предмета Внутренний кредит Кредит / ECTS Оценка Буквенная Балл Традиционная
            2024 - 2025. 1
            1 CSS 105 Основы программирования 3 5 100 A 4 Отлично
            2 INF 106 Информационнокоммуникационные технологии
            3 5 84 B 3 Хорошо
            3 MAT 156 Дискретная математика 4 5 87 B+ 3.33 Хорошо
            4 MDE 003 Общий английский язык (уровень B1) 5 6 92 P Зачет
            5 MDE 160
            Взаимодействие с сообществом и
            формирование общества на основе ценностей 1
            1 0 93 P Зачет
            6 MDE 171 История Казахстана 3 5 89 B+ 3.33 Хорошо
            7 MDE 283 Турецкий язык 1 (А1 level) 3 4 63 C- 1.67 Удовлетворительно
            8 MDE 291 Физическая культура 1 1 2 89 B+ 3.33 Хорошо
            23 32 SA:85.77 GA:85.77 SPA:3.14 GPA:3.14
            2024 - 2025. 2
            1 CSS 108 Технологии программирования и Учебная практика 3 5 99 A 4 Отлично
            2 INF 202 Базы данных в ИС 3 3 5 90 A- 3.67 Отлично
            3 INF 329 Основы информационных систем 2 3 90 A- 3.67 Отлично
            4 MAT 137 Математика для информационных систем 1 3 5 85 B+ 3.33 Хорошо
            5 MAT 151 Линейная алгебра 3 5 90 A- 3.67 Отлично
            6 MAT 251 Теория вероятностей и математическая статистика 4 5 86 B+ 3.33 Хорошо
            7 MDE 170 Взаимодействие с сообществом и формирование общества на основе ценностей 2 1 0 94 P Зачет
            8 MDE 190
            Иностранный язык 1(
            Академический английский язык - уровень B1)
            3 5 90 A- 3.67 Отлично
            9 MDE 284 Турецкий язык 2 (А2 level) 3 4 65 C 2 Удовлетворительно
            10 MDE 292 Физическая культура 2 1 2 79 B- 2.67 Хорошо
            26 39 SA:86.87 GA:86.43 SPA:3.40 GPA:3.30
            2025 - 2026. 1
            Осы құжат «Электрондық құжат және электрондық цифрлық қолтаңба туралы» N 370-II Заңы
            13.11.26 17:10:58 Мақсұт Ғатиат
            1 / 5
            1 CSS 215 Введение в алгоритмы 3 5 100 A 4 Отлично
            2 CSS 217 Архитектура программного обеспечения и шаблоны проектирования 3 5 100 A 4 Отлично
            3 CSS 280 Производственная практика 1 1 2 W Отказ от предмета
            4 INF 203 Информационная безопасность 3 5 91 A- 3.67 Отлично
            5 INF 211 Образовательная практика 2 1 1 100 A 4 Отлично
            6 MDE 125 Русский язык 1 ( уровень B2) 3 5 90 A- 3.67 Отлично
            7 MDE 153 Модуль социально-политических знаний (Культурология) 1 2 97 A 4 Отлично
            8 MDE 154 Модуль социально-политических знаний (Психология) 1 2 94 A- 3.67 Отлично
            9 MDE 191 Иностранный язык 2 (Академический английский язык - уровень B1+) 3 5 92 A- 3.67 Отлично
            10 MDE 293 Физическая культура 3 1 2 89 B+ 3.33 Хорошо
            20 34 SA:94.53 GA:89.10 SPA:3.78 GPA:3.46
            2025 - 2026. 2
            1 INF 208 Бизнес в информационных системах 3 5 87 B+ 3.33 Хорошо
            2 INF 313 Компьютерные сети 1 3 5 85 B+ 3.33 Хорошо
            3 INF 377 Автоматизированное тестирование (INF новое) 3 5 92 A- 3.67 Отлично
            4 MDE 126 Русский язык 2 ( уровень B2) 3 5 80 B 3 Хорошо
            5 MDE 151 Модуль социально-политических знаний (Политология) 1 2 91 A- 3.67 Отлично
            6 MDE 152 Модуль социально-политических знаний (Социология) 1 2 78 B- 2.67 Хорошо
            7 MDE 172 Философия 3 5 89 B+ 3.33 Хорошо
            8 MDE 294 Физическая культура 4 1 2 89 B+ 3.33 Хорошо
            18 31 SA:86.48 GA:88.47 SPA:3.31 GPA:3.42
            2026 - 2027. 1
            1 CSS 314 Параллельные вычисления 3 5 IP В процессе
            2 CSS 331 Операционные системы 3 5 IP В процессе
            3 INF 345 Основы DevOps 3 5 IP В процессе
            4 INF 406 Этика данных и прикладная аналитика 3 5 IP В процессе
            5 INF 422 Основы облачных вычислений 3 5 IP В процессе
            6 INF 451 Информационная система управления проекта 3 5 IP В процессе
            7 INF 474 Аналитика данных информационной безопасности 3 5 IP В процессе
            8 MAT 138 Математика для информационных систем 2 3 5 IP В процессе
            24 40 SA:0.00 GA:88.47 SPA:0.00 GPA:3.42
            Общее кол-во внутренних кредитов: 86 Общее кол-во кредитов/ECTS: 134
            Приказы относительно студента
            1 Приказ о зачислении 26.08.2024 08.1-16/ 800
            Оценка
            В процентах Буквенная В баллах Традиционная
            95 - 100 A 4
            50 - 54 D 1 Удовлетворительно
            0 - 24 F 0
            Powered by TCPDF (www.tcpdf.org)
            """;

    @Test
    @DisplayName("Parses official Russian SDU transcript across pages matching exact courses, credits, IP/W, and 3.42 GPA")
    void parsesOfficialRussianSduTranscriptWithExactMetrics() {
        SduTranscriptParser.ParsedTranscriptDocument doc = parser.parse(SAMPLE_RUSSIAN_SDU_TRANSCRIPT);

        assertThat(doc.admissionYear()).isEqualTo(2024);
        assertThat(doc.reportedGpa()).isEqualTo(3.42);
        assertThat(doc.reportedEcts()).isEqualTo(134);

        List<SduTranscriptParser.ParsedCourseRow> completed = doc.courses().stream()
                .filter(c -> "COMPLETED".equals(c.status()))
                .toList();
        List<SduTranscriptParser.ParsedCourseRow> inProgress = doc.courses().stream()
                .filter(c -> "IN_PROGRESS".equals(c.status()))
                .toList();
        List<SduTranscriptParser.ParsedCourseRow> withdrawn = doc.courses().stream()
                .filter(c -> "WITHDRAWN".equals(c.status()))
                .toList();

        assertThat(completed).hasSize(35);
        assertThat(inProgress).hasSize(8);
        assertThat(withdrawn).hasSize(1);
        assertThat(withdrawn.get(0).code()).isEqualTo("CSS280");

        int totalEarnedEcts = completed.stream().mapToInt(SduTranscriptParser.ParsedCourseRow::ects).sum();
        int totalIpEcts = inProgress.stream().mapToInt(SduTranscriptParser.ParsedCourseRow::ects).sum();
        assertThat(totalEarnedEcts).isEqualTo(134);
        assertThat(totalIpEcts).isEqualTo(40);

        // Page 1 bottom term header carried over cleanly onto Page 2 rows
        assertThat(completed).anyMatch(c -> "CSS215".equals(c.code()) && "Fall 2025".equals(c.semester()));
        // Numeric suffix in course title preserved accurately
        assertThat(completed).anyMatch(c -> "INF202".equals(c.code())
                && "Базы данных в ИС 3".equals(c.title())
                && "A-".equals(c.letterGrade())
                && c.ects() == 5);
        // Zero-credit Pass course preserved
        assertThat(completed).anyMatch(c -> "MDE160".equals(c.code()) && "P".equals(c.letterGrade()) && c.ects() == 0);

        // Verify exact SDU ECTS-weighted semester & cumulative GPA formula
        List<CompletedCourseDto> completedDtos = completed.stream()
                .map(c -> new CompletedCourseDto(c.code(), c.title(), c.ects(), c.letterGrade(), c.semester()))
                .toList();
        assertThat(gpaService.calculate(completedDtos)).isEqualTo(3.42);

        List<SemesterGpaPointDto> trend = gpaService.calculateSemesterTrend(completedDtos);
        assertThat(trend).hasSize(4);
        assertThat(trend.get(0).semesterGpa()).isEqualTo(3.14);
        assertThat(trend.get(1).cumulativeGpa()).isEqualTo(3.30);
        assertThat(trend.get(2).cumulativeGpa()).isEqualTo(3.46);
        assertThat(trend.get(3).cumulativeGpa()).isEqualTo(3.42);
    }

    @Test
    @DisplayName("Parses English SDU academic transcript and skips Orders & Grading Scale")
    void parsesEnglishSduTranscript() {
        String englishTranscript = """
                SDU UNIVERSITY
                ACADEMIC TRANSCRIPT
                Student ID : 240103000 Full Name : John Doe
                Admission Date : 23.08.2024 Date of graduation
                No Course Code Course Name Internal Credits Credit / ECTS Grade Letter Grade Points Traditional
                2024 - 2025. 1
                1 CSS 105 Fundamentals of Programming 3 5 96 A 4.00 Excellent
                2 MDE 003 General English (B1) 5 6 92 P Pass
                2024 - 2025. 2
                1 CSS 215 Introduction to Algorithms 3 5 91 A- 3.67 Excellent
                2 CSS 280 Industrial Practice 1 1 2 W Withdrawn
                2025 - 2026. 1
                1 INF 345 Fundamentals of DevOps 3 5 IP In Progress
                Orders regarding student
                1 Enrollment Order 26.08.2024
                Grading Scale
                95 - 100 A 4.00 Excellent
                """;

        SduTranscriptParser.ParsedTranscriptDocument doc = parser.parse(englishTranscript);

        assertThat(doc.admissionYear()).isEqualTo(2024);
        assertThat(doc.courses()).hasSize(5);
        assertThat(doc.courses()).anyMatch(c -> "CSS105".equals(c.code()) && "Fall 2024".equals(c.semester()) && "A".equals(c.letterGrade()));
        assertThat(doc.courses()).anyMatch(c -> "MDE003".equals(c.code()) && "P".equals(c.letterGrade()) && c.ects() == 6);
        assertThat(doc.courses()).anyMatch(c -> "CSS280".equals(c.code()) && "WITHDRAWN".equals(c.status()));
        assertThat(doc.courses()).anyMatch(c -> "INF345".equals(c.code()) && "IN_PROGRESS".equals(c.status()));
    }

    @Test
    @DisplayName("Extracts real binary PDF bytes via Apache PDFBox and parses SDU courses")
    void extractsBinaryPdfViaPdfBoxAndParses() throws Exception {
        byte[] pdfBytes;
        try (PDDocument pdf = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            pdf.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(pdf, page)) {
                cs.beginText();
                cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 11);
                cs.setLeading(16f);
                cs.newLineAtOffset(50, 740);
                cs.showText("ACADEMIC TRANSCRIPT");
                cs.newLine();
                cs.showText("Admission Date : 23.08.2024");
                cs.newLine();
                cs.showText("2024 - 2025. 1");
                cs.newLine();
                cs.showText("1 CSS 105 Fundamentals of Programming 3 5 100 A 4 Excellent");
                cs.newLine();
                cs.showText("2 MAT 156 Discrete Mathematics 4 5 87 B+ 3.33 Good");
                cs.newLine();
                cs.showText("2025 - 2026. 1");
                cs.newLine();
                cs.showText("1 INF 345 Fundamentals of DevOps 3 5 IP In Progress");
                cs.endText();
            }
            pdf.save(out);
            pdfBytes = out.toByteArray();
        }

        String extracted = pdfTextExtractor.extractText(pdfBytes);
        SduTranscriptParser.ParsedTranscriptDocument doc = parser.parse(extracted);

        assertThat(doc.admissionYear()).isEqualTo(2024);
        assertThat(doc.courses()).hasSize(3);
        assertThat(doc.courses()).anyMatch(c -> "CSS105".equals(c.code()) && "A".equals(c.letterGrade()));
        assertThat(doc.courses()).anyMatch(c -> "MAT156".equals(c.code()) && "B+".equals(c.letterGrade()));
        assertThat(doc.courses()).anyMatch(c -> "INF345".equals(c.code()) && "IN_PROGRESS".equals(c.status()));
    }

    @Test
    @DisplayName("Does not misparse percentage scores (92, 99) as ECTS or numeric titles when PDFBox splits multi-line titles")
    void splitLineLayout_neverConfusesPercentWithEctsOrNumericTitles() {
        String splitPdfText = """
                2024 - 2025. 1
                1 CSS 105 Fundamentals of Programming 3 5 100 A 4 Excellent
                Общий английский язык (уровень B1)
                4 MDE 003 5 6 92 P Зачет
                2024 - 2025. 2
                1 CSS 108 3 5 99 A 4 Отлично
                """;

        SduTranscriptParser.ParsedTranscriptDocument doc = parser.parse(splitPdfText);
        assertThat(doc.courses()).hasSize(3);

        SduTranscriptParser.ParsedCourseRow mde003 = doc.courses().stream()
                .filter(c -> "MDE003".equals(c.code())).findFirst().orElseThrow();
        assertThat(mde003.ects()).isEqualTo(6);
        assertThat(mde003.percent()).isEqualTo(92);
        assertThat(mde003.letterGrade()).isEqualTo("P");
        assertThat(mde003.title()).doesNotMatch("^\\d+$");

        SduTranscriptParser.ParsedCourseRow css108 = doc.courses().stream()
                .filter(c -> "CSS108".equals(c.code())).findFirst().orElseThrow();
        assertThat(css108.ects()).isEqualTo(5);
        assertThat(css108.percent()).isEqualTo(99);
        assertThat(css108.letterGrade()).isEqualTo("A");
        assertThat(css108.title()).doesNotContain("5 99");
    }
}
