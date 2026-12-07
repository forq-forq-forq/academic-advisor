package kz.edu.sdu.advisor.controller;

import kz.edu.sdu.advisor.model.Student;
import kz.edu.sdu.advisor.repository.StudentRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class SettingsControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private StudentRepository studentRepository;

    @Test
    @DisplayName("GET /settings redirects unauthenticated visitors to /login")
    void showSettings_unauthenticated_redirectsToLogin() throws Exception {
        mockMvc.perform(get("/settings"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"));
    }

    @Test
    @DisplayName("GET /settings renders appearance and academic preferences for authenticated student")
    void showSettings_authenticated_rendersSettingsView() throws Exception {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("authenticatedStudentId", "240103000");

        mockMvc.perform(get("/settings").session(session))
                .andExpect(status().isOk())
                .andExpect(view().name("settings"))
                .andExpect(model().attributeExists("student", "standing", "careerPresets"))
                .andExpect(content().string(containsString("Appearance &amp; Theme")));
    }

    @Test
    @DisplayName("POST /settings/preferences updates careerGoal, currentSemester, and pacingStrategy")
    void savePreferences_updatesStudentAndRedirects() throws Exception {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("authenticatedStudentId", "240103000");

        mockMvc.perform(post("/settings/preferences")
                        .session(session)
                        .with(csrf())
                        .param("currentSemester", "4")
                        .param("careerGoal", "Backend Software Engineer")
                        .param("pacingStrategy", "FAST_TRACK")
                        .param("telegramHandle", "@aigerim_sdu")
                        .param("telegramNotificationsEnabled", "true"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/settings"))
                .andExpect(flash().attribute("settingsSuccess", containsString("Settings saved")));

        Student updated = studentRepository.findByStudentId("240103000").orElseThrow();
        assertThat(updated.getCurrentSemester()).isEqualTo(4);
        assertThat(updated.getCareerGoal()).isEqualTo("Backend Software Engineer");
        assertThat(updated.getPacingStrategy()).isEqualTo("FAST_TRACK");
        assertThat(updated.getTelegramHandle()).isEqualTo("@aigerim_sdu");
        assertThat(updated.isTelegramNotificationsEnabled()).isTrue();
    }
}
