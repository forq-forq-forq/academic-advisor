package kz.edu.sdu.advisor.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

@Entity
@Table(name = "student_syllabus_insights")
@Getter
@Setter
@NoArgsConstructor
public class StudentSyllabusInsight {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "student_id", nullable = false)
    private Student student;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "course_id")
    private Course course;

    @Column(name = "course_code", length = 32)
    private String courseCode;

    @Column(name = "file_name", nullable = false, length = 255)
    private String fileName;

    @Column(name = "course_title", nullable = false, length = 255)
    private String courseTitle;

    @Column(name = "estimated_weekly_hours", nullable = false)
    private Integer estimatedWeeklyHours;

    @Column(name = "estimated_difficulty", nullable = false)
    private Integer estimatedDifficulty;

    @Column(name = "career_relevance_score", nullable = false)
    private Integer careerRelevanceScore;

    @Column(name = "tech_stack", length = 1000)
    private String techStack;

    @Column(name = "workload_summary", length = 1000)
    private String workloadSummary;

    @Column(name = "career_fit_summary", length = 1000)
    private String careerFitSummary;

    @Column(name = "engine_used", length = 120)
    private String engineUsed;

    @Column(name = "analyzed_at", nullable = false)
    private LocalDateTime analyzedAt = LocalDateTime.now();
}
