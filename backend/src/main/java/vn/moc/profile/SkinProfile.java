package vn.moc.profile;

import jakarta.validation.constraints.*;

public record SkinProfile(
    @NotBlank @Size(max = 40) String skin,
    @Min(1) @Max(100000000) long budget,
    @NotNull @Size(max = 1000) String avoid,
    @Positive Long categoryId
    ) {}
