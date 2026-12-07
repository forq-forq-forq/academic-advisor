package kz.edu.sdu.advisor.model.dto.gemini;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * A single piece of text or inline multimodal content, as used by Gemini requests and responses.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record GeminiPart(
        String text,
        @JsonProperty("inline_data") GeminiInlineData inlineData
) {
    public GeminiPart(String text) {
        this(text, null);
    }

    public static GeminiPart ofInlineData(String mimeType, String base64Data) {
        return new GeminiPart(null, new GeminiInlineData(mimeType, base64Data));
    }
}
