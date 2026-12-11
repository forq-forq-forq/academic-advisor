package kz.edu.sdu.advisor.service;

import kz.edu.sdu.advisor.model.Major;
import kz.edu.sdu.advisor.model.Role;
import kz.edu.sdu.advisor.model.Student;
import kz.edu.sdu.advisor.model.StudentAccount;
import kz.edu.sdu.advisor.model.dto.RegistrationForm;
import kz.edu.sdu.advisor.repository.StudentAccountRepository;
import kz.edu.sdu.advisor.repository.StudentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class StudentRegistrationService {

    private static final int DEFAULT_CATALOG_YEAR = 2026;

    private final StudentAccountRepository studentAccountRepository;
    private final StudentRepository studentRepository;
    private final PasswordEncoder passwordEncoder;

    @Transactional
    public StudentAccount register(RegistrationForm form, Major major) {
        String studentId = resolveStudentId(form);
        String email = (studentId + "@sdu.edu.kz").toLowerCase(Locale.ROOT);
        Integer catalogYear = form.getCatalogYear() != null
                ? form.getCatalogYear()
                : resolveCatalogYear(studentId, List.of(2022, 2023, 2024, 2025, 2026));
        String name = StringUtils.hasText(form.getFullName())
                ? form.getFullName().trim()
                : "Student " + studentId;

        String careerGoal = StringUtils.hasText(form.getCareerGoal())
                ? form.getCareerGoal().trim()
                : null;

        StudentAccount account = new StudentAccount();
        account.setEmail(email);
        account.setStudentId(studentId);
        account.setPasswordHash(passwordEncoder.encode(form.getPassword()));
        account.setMajor(major);
        account.setCatalogYear(catalogYear);
        account.setCareerGoal(careerGoal);
        account.setRole(Role.STUDENT);
        account = studentAccountRepository.save(account);

        Student student = new Student();
        student.setStudentId(studentId);
        student.setEmail(email);
        student.setName(name);
        student.setPasswordHash(account.getPasswordHash());
        student.setMajor(major);
        student.setCatalogYear(catalogYear);
        student.setCurrentSemester(1);
        student.setGpa(0.0);
        student.setRole(Role.STUDENT);
        student.setCareerGoal(careerGoal);
        student.setAccount(account);
        studentRepository.save(student);

        account.setStudent(student);
        return account;
    }

    public static Integer resolveCatalogYear(String studentId, List<Integer> supportedYears) {
        if (StringUtils.hasText(studentId) && studentId.trim().matches("^\\d{9}$")) {
            int prefixYear = 2000 + Integer.parseInt(studentId.trim().substring(0, 2));
            if (supportedYears != null && supportedYears.contains(prefixYear)) {
                return prefixYear;
            }
        }
        if (supportedYears != null && !supportedYears.isEmpty()) {
            return supportedYears.stream().max(Integer::compareTo).orElse(DEFAULT_CATALOG_YEAR);
        }
        return DEFAULT_CATALOG_YEAR;
    }

    public static String resolveStudentId(RegistrationForm form) {
        if (form == null) {
            return null;
        }
        if (StringUtils.hasText(form.getStudentId())) {
            return form.getStudentId().trim().toLowerCase(Locale.ROOT);
        }
        return extractStudentIdFromEmail(form.getEmail());
    }

    public static String extractStudentIdFromEmail(String email) {
        if (email == null) {
            return null;
        }
        int atIndex = email.indexOf('@');
        if (atIndex <= 0) {
            return null;
        }
        return email.substring(0, atIndex).trim().toLowerCase(Locale.ROOT);
    }
}
