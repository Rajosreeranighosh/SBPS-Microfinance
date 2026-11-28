package bd.uoms.server.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record CashOpeningRequest(
    @Positive long amountPoisha,
    @NotBlank @Size(max = 500) String narration
) {}
