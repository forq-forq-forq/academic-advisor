package kz.edu.sdu.advisor.service;

import kz.edu.sdu.advisor.model.dto.CustomRoadmapPreviewDto;
import kz.edu.sdu.advisor.model.dto.RoadmapBoardDto;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class RoadmapServiceAiPacingTest {

    @Autowired
    private RoadmapService roadmapService;

    @MockitoBean
    private AiService aiService;

    @Test
    @DisplayName("AI pacing applies valid placements, rejects season-incompatible suggestions, and achieves 0 conflicts")
    void applyPacingStrategy_withAiSuggestions_enforcesStrictSeasonAndPrerequisiteValidity() {
        // Return a mix of valid and invalid season placements:
        // CSS486 is SPRING-only (even semesters) -> 5 is invalid (FALL), must be repaired
        // INF381 is FALL-only (odd semesters) -> 6 is invalid (SPRING), must be repaired
        // INF202 is SPRING-only -> 4 is valid (Spring Sem 4)
        when(aiService.sendPrompt(anyString())).thenReturn("""
                ```json
                {
                  "placements": {
                    "CSS486": 5,
                    "INF381": 6,
                    "INF202": 4
                  },
                  "rationale": "AI balanced schedule keeping spring/fall offerings aligned."
                }
                ```
                """);

        RoadmapBoardDto balanced = roadmapService.applyPacingStrategy("240103000", "BALANCED");

        assertThat(balanced.seasonConflictCount()).isZero();
        assertThat(balanced.prerequisiteConflictCount()).isZero();
        assertThat(balanced.pacingSummary()).contains("AI balanced schedule");
        assertThat(balanced.semesters().get(3).courses())
                .anyMatch(c -> "INF202".equals(c.code()));
        assertThat(balanced.semesters().get(4).courses())
                .noneMatch(c -> "CSS486".equals(c.code()));
        assertThat(balanced.semesters().get(5).courses())
                .noneMatch(c -> "INF381".equals(c.code()));
    }

    @Test
    @DisplayName("Custom AI roadmap preview and apply validate seasons/prerequisites and persist CUSTOM_AI strategy")
    void previewAndApplyCustomAiStrategy_enforcesZeroConflictsAndPersistsCustomStrategy() {
        when(aiService.sendPrompt(anyString())).thenReturn("""
                {
                  "placements": {
                    "CSS486": 5,
                    "INF202": 4
                  },
                  "rationale": "Custom schedule freeing Semester 6 for part-time backend work."
                }
                """);

        CustomRoadmapPreviewDto preview = roadmapService.previewCustomAiStrategy(
                "240103000",
                "Light Sem 6 Plan",
                "Keep Sem 6 <= 20 ECTS for part-time internship"
        );

        assertThat(preview.seasonConflictCount()).isZero();
        assertThat(preview.prerequisiteConflictCount()).isZero();
        assertThat(preview.semesters()).hasSize(8);
        assertThat(preview.placementsByCourseId()).isNotEmpty();

        RoadmapBoardDto applied = roadmapService.applyCustomAiStrategy(
                "240103000",
                preview.title(),
                preview.goal(),
                preview.placementsByCourseId()
        );

        assertThat(applied.activePacingStrategy()).isEqualTo("CUSTOM_AI");
        assertThat(applied.seasonConflictCount()).isZero();
        assertThat(applied.prerequisiteConflictCount()).isZero();
        assertThat(applied.pacingSummary()).contains("Custom AI Strategy (Light Sem 6 Plan)");
    }
}
