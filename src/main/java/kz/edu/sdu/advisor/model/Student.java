package kz.edu.sdu.advisor.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.HashSet;
import java.util.Set;

@Entity
@Table(name = "students")
@Getter
@Setter
@NoArgsConstructor
public class Student {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "student_id", nullable = false, unique = true)
    private String studentId;

    @Column(nullable = false)
    private String name;

    @Column(unique = true)
    private String email;

    @Column(name = "password_hash")
    private String passwordHash;

    private Double gpa;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "major_id")
    private Major major;

    @Column(name = "catalog_year")
    private Integer catalogYear;

    @Column(name = "current_semester")
    private Integer currentSemester;

    @Column(name = "career_goal", length = 255)
    private String careerGoal;

    @Column(name = "pacing_strategy", length = 32)
    private String pacingStrategy = "BALANCED";

    @Column(name = "telegram_handle", length = 64)
    private String telegramHandle;

    @Column(name = "telegram_notifications_enabled", nullable = false)
    private boolean telegramNotificationsEnabled = false;

    @Column(name = "language_certificate", length = 120)
    private String languageCertificate;

    @Enumerated(EnumType.STRING)
    @Column(name = "role", length = 30)
    private Role role = Role.STUDENT;

    @OneToOne(cascade = CascadeType.ALL)
    @JoinColumn(name = "account_id")
    private StudentAccount account;

    @ManyToMany
    @JoinTable(
        name = "student_courses",
        joinColumns = @JoinColumn(name = "student_id"),
        inverseJoinColumns = @JoinColumn(name = "course_id")
    )
    private Set<Course> completedCourses = new HashSet<>();

    @ManyToMany
    @JoinTable(
        name = "student_enrolled_courses",
        joinColumns = @JoinColumn(name = "student_id"),
        inverseJoinColumns = @JoinColumn(name = "course_id")
    )
    private Set<Course> enrolledCourses = new HashSet<>();

    public int getCompletedCredits() {
        if (completedCourses == null) {
            return 0;
        }
        return completedCourses.stream()
                .mapToInt(c -> c.getCredits() != null ? c.getCredits() : 0)
                .sum();
    }

    public int getEnrolledCredits() {
        if (enrolledCourses == null) {
            return 0;
        }
        return enrolledCourses.stream()
                .mapToInt(c -> c.getCredits() != null ? c.getCredits() : 0)
                .sum();
    }

    public String getEffectivePasswordHash() {
        if (passwordHash != null && !passwordHash.isBlank()) {
            return passwordHash;
        }
        if (account != null && account.getPasswordHash() != null && !account.getPasswordHash().isBlank()) {
            return account.getPasswordHash();
        }
        return null;
    }

    public Role getEffectiveRole() {
        if (role != null) {
            return role;
        }
        if (account != null && account.getRole() != null) {
            return account.getRole();
        }
        return Role.STUDENT;
    }
}
