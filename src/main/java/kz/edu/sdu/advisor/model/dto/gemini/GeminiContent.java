package kz.edu.sdu.advisor.model.dto.gemini;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * A block of content made up of one or more {@link GeminiPart}s.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record GeminiContent(
        String role,
        List<GeminiPart> parts
) {
    public GeminiContent(List<GeminiPart> parts) {
        this(null, parts);
    }
}
