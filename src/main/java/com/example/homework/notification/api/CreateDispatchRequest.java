package com.example.homework.notification.api;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.Locale;

@Schema(description = "All fields require non-whitespace content. Channel and recipient are trimmed. Payload is preserved.",
        requiredProperties = {"channel", "recipient", "payload"})
public record CreateDispatchRequest(
        @Schema(example = "SMS", pattern = CONTAINS_NON_WHITESPACE)
        @NotNull(message = "Channel is mandatory.")
        @Pattern(regexp = CONTAINS_NON_WHITESPACE, message = "Channel is mandatory.")
        @Size(max = 32, message = "Channel must not exceed 32 characters.")
        String channel,

        @Schema(example = "buyer", pattern = CONTAINS_NON_WHITESPACE)
        @NotNull(message = "Target is mandatory.")
        @Size(max = 255, message = "Target must not exceed 255 characters.")
        @Pattern(regexp = CONTAINS_NON_WHITESPACE, message = "Target is mandatory.")
        String recipient,

        @Schema(example = "Hello", pattern = CONTAINS_NON_WHITESPACE)
        @NotNull(message = "Payload is mandatory.")
        @Size(max = 4000, message = "Payload must not exceed 4000 characters.")
        @Pattern(regexp = CONTAINS_NON_WHITESPACE, message = "Payload is mandatory.")
        String payload
) {
    // Explicit Unicode whitespace keeps the pattern portable between Java and OpenAPI.
    private static final String CONTAINS_NON_WHITESPACE =
            "[\\s\\S]*[^\\u0009-\\u000D\\u0020\\u0085\\u00A0\\u1680\\u2000-\\u200A\\u2028-\\u2029\\u202F\\u205F\\u3000][\\s\\S]*";

    public CreateDispatchRequest {
        channel = channel == null ? "" : channel.trim().toUpperCase(Locale.ROOT);
        recipient = recipient == null ? null : recipient.trim();
    }
}
