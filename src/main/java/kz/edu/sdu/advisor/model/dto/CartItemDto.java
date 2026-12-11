package kz.edu.sdu.advisor.model.dto;

public record CartItemDto(
        Long id,
        Long courseId,
        String code,
        String name,
        Integer credits,
        boolean retake
) {
    public CartItemDto(Long id, Long courseId, String code, String name, Integer credits) {
        this(id, courseId, code, name, credits, false);
    }
}

