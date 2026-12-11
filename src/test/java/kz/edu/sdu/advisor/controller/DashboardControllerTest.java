package kz.edu.sdu.advisor.controller;

import kz.edu.sdu.advisor.service.AiService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DashboardControllerTest {

    private static final String VALID_STUDENT_ID = "240103000";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AiService aiService;

    @Test
    @DisplayName("Unauthenticated GET /dashboard should redirect to /login")
    void getDashboard_unauthenticated_shouldRedirectToLogin() throws Exception {
        mockMvc.perform(get("/dashboard"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"));
    }

    @Test
    @DisplayName("US-07 QA-1: Authenticated GET /dashboard renders GPA card and Academic Standing badge")
    void getDashboard_authenticated_shouldRenderGpaAndStandingBadge() throws Exception {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("authenticatedStudentId", VALID_STUDENT_ID);

        mockMvc.perform(get("/dashboard").session(session))
                .andExpect(status().isOk())
                .andExpect(view().name("dashboard"))
                .andExpect(model().attributeExists("student", "standing"))
                .andExpect(content().string(containsString("Cumulative GPA")))
                .andExpect(content().string(containsString("3.80")))
                .andExpect(content().string(containsString("Honor Standing")));
    }

    @Test
    @DisplayName("US-07 QA-2 & QA-3: Authenticated GET /dashboard renders Credit Progress Ring and stats")
    void getDashboard_authenticated_shouldRenderCreditProgressRing() throws Exception {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("authenticatedStudentId", VALID_STUDENT_ID);

        mockMvc.perform(get("/dashboard").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Academic Standing")))
                .andExpect(content().string(containsString("41 / 240 ECTS completed")))
                .andExpect(content().string(containsString("17.1%")))
                .andExpect(content().string(containsString("199 ECTS")))
                .andExpect(content().string(containsString("20 ECTS")));
    }

    @Test
    @DisplayName("US-07 QA-4: Authenticated GET /dashboard renders major and faculty program details")
    void getDashboard_authenticated_shouldRenderProgramDetails() throws Exception {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("authenticatedStudentId", VALID_STUDENT_ID);

        mockMvc.perform(get("/dashboard").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Information Systems")))
                .andExpect(content().string(containsString("SITAM")));
    }

    @Test
    @DisplayName("US-08 QA-1: Authenticated GET /dashboard renders currently enrolled courses and credit weights")
    void getDashboard_authenticated_shouldRenderCurrentlyEnrolledCourses() throws Exception {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("authenticatedStudentId", VALID_STUDENT_ID);

        mockMvc.perform(get("/dashboard").session(session))
                .andExpect(status().isOk())
                .andExpect(model().attributeExists("enrolledCourses"))
                .andExpect(content().string(containsString("Currently Enrolled Courses")))
                .andExpect(content().string(containsString("Edit in Cart")))
                .andExpect(content().string(not(containsString("/planner/enrolled/cancel"))))
                .andExpect(content().string(containsString("CSS215")))
                .andExpect(content().string(containsString("Introduction to Algorithms")))
                .andExpect(content().string(containsString("5 ECTS")))
                .andExpect(content().string(containsString("CSS331")))
                .andExpect(content().string(containsString("Operating Systems")))
                .andExpect(content().string(containsString("INF313")))
                .andExpect(content().string(containsString("MAT251")));
    }

    @Test
    @DisplayName("POST /dashboard/chat handles AI assistant messages")
    void postChat_authenticated_shouldReturnAiReply() throws Exception {
        when(aiService.sendPrompt(anyString())).thenReturn("Here is your degree advice.");

        MockHttpSession session = new MockHttpSession();
        session.setAttribute("authenticatedStudentId", VALID_STUDENT_ID);

        mockMvc.perform(post("/dashboard/chat")
                        .session(session)
                        .param("message", "What courses should I take next?"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reply", is("Here is your degree advice.")));
    }

    @Test
    @DisplayName("POST /dashboard/chat with history delegates to multi-turn sendConversation")
    void postChat_withHistory_usesSendConversation() throws Exception {
        when(aiService.sendConversation(anyString(), anyList(), anyString()))
                .thenReturn("Continuing from our last point, prioritize INF202.");

        MockHttpSession session = new MockHttpSession();
        session.setAttribute("authenticatedStudentId", VALID_STUDENT_ID);

        mockMvc.perform(post("/dashboard/chat")
                        .session(session)
                        .param("message", "What about databases?")
                        .param("history", "[{\"role\":\"user\",\"text\":\"Hi\"},{\"role\":\"model\",\"text\":\"Hello!\"}]"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reply", containsString("INF202")));
    }

    @Test
    @DisplayName("POST /dashboard/chat/stream emits SSE chunk and done events")
    void postChatStream_emitsSseChunksAndDone() throws Exception {
        doAnswer(invocation -> {
            @SuppressWarnings("unchecked")
            java.util.function.Consumer<String> onChunk = invocation.getArgument(3);
            onChunk.accept("Here is ");
            onChunk.accept("your plan.");
            return null;
        }).when(aiService).streamConversation(anyString(), anyList(), anyString(), any());

        MockHttpSession session = new MockHttpSession();
        session.setAttribute("authenticatedStudentId", VALID_STUDENT_ID);

        var mvcResult = mockMvc.perform(post("/dashboard/chat/stream")
                        .session(session)
                        .param("message", "Build my next semester"))
                .andExpect(request().asyncStarted())
                .andReturn();

        mockMvc.perform(asyncDispatch(mvcResult))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("event:chunk")))
                .andExpect(content().string(containsString("Here is ")))
                .andExpect(content().string(containsString("event:done")));
    }

    @Test
    @DisplayName("GET /dashboard displays Spring 2027 registration alert card when period is active")
    void showDashboard_displaysRegistrationAlertCard() throws Exception {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("authenticatedStudentId", VALID_STUDENT_ID);

        mockMvc.perform(get("/dashboard").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("id=\"registration-alert-card\"")))
                .andExpect(content().string(containsString("Spring 2027 Course Registration")))
                .andExpect(content().string(containsString("/planner")));
    }

    @Test
    @DisplayName("GET /dashboard displays recommended next action hero card")
    void showDashboard_displaysRecommendedNextActionCard() throws Exception {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("authenticatedStudentId", VALID_STUDENT_ID);

        mockMvc.perform(get("/dashboard").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("id=\"recommended-next-action-card\"")))
                .andExpect(content().string(containsString("Build your Spring 2027 plan")))
                .andExpect(content().string(containsString("Open Planner")));
    }
}
