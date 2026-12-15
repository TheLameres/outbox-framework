package io.txbox.payment.provider.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RejectPaymentRequest(
        @NotBlank @Size(max = 500) String reason
) {
}
