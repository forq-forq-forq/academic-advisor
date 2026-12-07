package kz.edu.sdu.advisor.model.dto.gemini;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Inline base64-encoded binary content (e.g., PDF documents or images) sent to Gemini multimodal models.
 */
public record GeminiInlineData(
        @JsonProperty("mime_type") String mimeType,
        String data
) {
}
