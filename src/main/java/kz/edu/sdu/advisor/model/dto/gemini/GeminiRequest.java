package kz.edu.sdu.advisor.model.dto.gemini;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Base64;
import java.util.List;

/**
 * Request body for the Gemini {@code generateContent} / {@code streamGenerateContent} endpoints.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record GeminiRequest(
        @JsonProperty("system_instruction") GeminiContent systemInstruction,
        List<GeminiContent> contents
) {
    public GeminiRequest(List<GeminiContent> contents) {
        this(null, contents);
    }

    /**
     * Builds a single-turn request carrying a single text prompt.
     */
    public static GeminiRequest ofPrompt(String prompt) {
        return new GeminiRequest(null, List.of(new GeminiContent(List.of(new GeminiPart(prompt)))));
    }

    /**
     * Builds a multi-turn conversation request with a system instruction and ordered user/model turns.
     */
    public static GeminiRequest ofConversation(String systemInstruction, List<GeminiContent> contents) {
        GeminiContent sys = (systemInstruction != null && !systemInstruction.isBlank())
                ? new GeminiContent(List.of(new GeminiPart(systemInstruction)))
                : null;
        return new GeminiRequest(sys, contents);
    }

    /**
     * Builds a multimodal request containing both a text prompt and inline binary data (such as a PDF).
     */
    public static GeminiRequest ofMultimodal(String prompt, String mimeType, byte[] bytes) {
        String encoded = Base64.getEncoder().encodeToString(bytes);
        return new GeminiRequest(null, List.of(new GeminiContent(List.of(
                new GeminiPart(prompt),
                GeminiPart.ofInlineData(mimeType, encoded)
        ))));
    }
}
