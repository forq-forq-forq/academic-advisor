package kz.edu.sdu.advisor.model.dto;

/**
 * Represents one prior turn ("user" or "model") in the AI Advisor Copilot conversation.
 */
public record ChatTurnDto(
        String role,
        String text
) {
}
