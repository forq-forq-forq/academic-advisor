package kz.edu.sdu.advisor.model.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class RegistrationForm {

    @Size(max = 120, message = "Full name must be 120 characters or fewer.")
    private String fullName;

    @NotBlank(message = "Student ID is required.")
    @Pattern(regexp = "^\\d{9}$", message = "Student ID must be exactly 9 digits (e.g., 240103111).")
    private String studentId;

    @Size(max = 254, message = "Email must be 254 characters or fewer.")
    private String email;

    @NotBlank(message = "Password is required.")
    @Pattern(regexp = "^(?=.*[a-z])(?=.*[A-Z])(?=.*\\d)(?=.*[^A-Za-z\\d])[\\x21-\\x7E]{12,64}$",
            message = "Use 12-64 characters with uppercase, lowercase, a number, and a symbol.")
    private String password;

    @NotBlank(message = "Confirm your password.")
    private String confirmPassword;

    @NotBlank(message = "Select a faculty.")
    private String facultyCode;

    @NotBlank(message = "Select a major.")
    private String majorCode;

    @Min(value = 2000, message = "Select a supported catalog year.")
    @Max(value = 2100, message = "Select a supported catalog year.")
    private Integer catalogYear;

    @Size(max = 255, message = "Career goal must be 255 characters or fewer.")
    private String careerGoal;

    public void setStudentId(String studentId) {
        this.studentId = studentId != null ? studentId.trim() : null;
    }

    public void setEmail(String email) {
        this.email = email != null ? email.trim() : null;
    }
}
