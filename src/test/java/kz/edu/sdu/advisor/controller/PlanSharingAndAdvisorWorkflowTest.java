package kz.edu.sdu.advisor.controller;

import kz.edu.sdu.advisor.model.Course;
import kz.edu.sdu.advisor.model.dto.PlanDraftDto;
import kz.edu.sdu.advisor.repository.CartItemRepository;
import kz.edu.sdu.advisor.repository.CourseRepository;
import kz.edu.sdu.advisor.service.CartService;
import kz.edu.sdu.advisor.service.PlanDraftService;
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
import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class PlanSharingAndAdvisorWorkflowTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private CourseRepository courseRepository;

    @Autowired
    private CartItemRepository cartItemRepository;

    @Autowired
    private CartService cartService;

    @Autowired
    private PlanDraftService planDraftService;

    @Test
    @DisplayName("US-24 & Plan Diff & Degree Map: share token is publicly viewable, drafts compare side-by-side, and full curriculum graph exposes critical path")
    void sharingComparisonAndCurriculumGraph_workEndToEnd() throws Exception {
        cartItemRepository.deleteAll();
        Course inf202 = courseRepository.findByCode("INF202").orElseThrow();
        Course inf995 = courseRepository.findByCode("INF995").orElseThrow();

        cartService.addCourse("240103000", inf202.getId());
        PlanDraftDto safeDraft = planDraftService.saveDraft("240103000", "Safe plan", "BALANCED");

        cartService.addCourse("240103000", inf995.getId());
        PlanDraftDto fastDraft = planDraftService.saveDraft("240103000", "Fast internship plan", "FAST_TRACK");

        MockHttpSession studentSession = new MockHttpSession();
        studentSession.setAttribute("authenticatedStudentId", "240103000");

        // 1. Share token generation + unauthenticated public access
        PlanDraftDto shared = planDraftService.generateShareLink("240103000", safeDraft.id());
        assertThat(shared.shareToken()).isNotBlank();

        mockMvc.perform(get("/shared/plans/" + shared.shareToken()))
                .andExpect(status().isOk())
                .andExpect(view().name("shared-plan"))
                .andExpect(content().string(containsString("Safe plan")))
                .andExpect(content().string(containsString("INF202")));

        // 2. Plan Diff endpoint
        mockMvc.perform(get("/planner/drafts/compare")
                        .session(studentSession)
                        .param("leftId", safeDraft.id().toString())
                        .param("rightId", fastDraft.id().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sharedCodes", hasItem("INF202")))
                .andExpect(jsonPath("$.onlyInRight", hasItem("INF995")));

        // 3. Full Curriculum Graph endpoint
        mockMvc.perform(get("/planner/curriculum-graph").session(studentSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nodes", hasSize(greaterThan(10))))
                .andExpect(jsonPath("$.edges", not(empty())))
                .andExpect(jsonPath("$.criticalPathCodes", not(empty())));
    }

    @Test
    @DisplayName("US-47 & US-48: student submits draft, RBAC blocks student from reviewing, and advisor approves/rejects on /advisor")
    void advisorApprovalWorkflow_enforcesRbacAndPersistsDecision() throws Exception {
        cartItemRepository.deleteAll();
        Course inf202 = courseRepository.findByCode("INF202").orElseThrow();
        cartService.addCourse("240103000", inf202.getId());
        PlanDraftDto draft = planDraftService.saveDraft("240103000", "Fall Approval Candidate", "BALANCED");

        MockHttpSession studentSession = new MockHttpSession();
        studentSession.setAttribute("authenticatedStudentId", "240103000");

        mockMvc.perform(post("/planner/drafts/" + draft.id() + "/submit")
                        .session(studentSession)
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.draft.approvalStatus", is("SUBMITTED")));

        // Student role must receive 403 Forbidden when trying to review
        mockMvc.perform(post("/advisor/drafts/" + draft.id() + "/review")
                        .with(user("240103000").roles("STUDENT"))
                        .with(csrf())
                        .param("decision", "APPROVED"))
                .andExpect(status().isForbidden());

        // Advisor sees submission on /advisor and approves it
        mockMvc.perform(get("/advisor").with(user("advisor01").roles("ADVISOR")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Fall Approval Candidate")));

        mockMvc.perform(post("/advisor/drafts/" + draft.id() + "/review")
                        .with(user("advisor01").roles("ADVISOR"))
                        .with(csrf())
                        .param("decision", "APPROVED")
                        .param("comment", "Balanced load for your Backend track."))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/advisor"));

        PlanDraftDto approved = planDraftService.getDrafts("240103000").stream()
                .filter(d -> d.id().equals(draft.id()))
                .findFirst()
                .orElseThrow();
        assertThat(approved.approvalStatus()).isEqualTo("APPROVED");
        assertThat(approved.advisorComment()).isEqualTo("Balanced load for your Backend track.");
    }
}
