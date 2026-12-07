package kz.edu.sdu.advisor.model.dto.gemini;

import java.util.Base64;
import java.util.List;

/**
 * Request body for the Gemini {@code generateContent} endpoint.
 */
public record GeminiRequest(List<GeminiContent> contents) {

    /**
     * Builds a single-turn request carrying a single text prompt.
     */
    public static GeminiRequest ofPrompt(String prompt) {
        return new GeminiRequest(List.of(new GeminiContent(List.of(new GeminiPart(prompt)))));
    }

    /**
     * Builds a multimodal request containing both a text prompt and inline binary data (such as a PDF).
     */
    public static GeminiRequest ofMultimodal(String prompt, String mimeType, byte[] bytes) {
        String encoded = Base64.getEncoder().encodeToString(bytes);
        return new GeminiRequest(List.of(new GeminiContent(List.of(
                new GeminiPart(prompt),
                GeminiPart.ofInlineData(mimeType, encoded)
        ))));
    }
}
