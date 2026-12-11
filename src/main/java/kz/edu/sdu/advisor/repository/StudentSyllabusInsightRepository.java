package kz.edu.sdu.advisor.repository;

import kz.edu.sdu.advisor.model.StudentSyllabusInsight;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface StudentSyllabusInsightRepository extends JpaRepository<StudentSyllabusInsight, Long> {

    Optional<StudentSyllabusInsight> findTopByStudent_IdAndCourse_IdOrderByAnalyzedAtDesc(Long studentId, Long courseId);

    List<StudentSyllabusInsight> findByStudent_IdOrderByAnalyzedAtDesc(Long studentId);
}
