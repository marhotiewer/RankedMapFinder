package io.github.marhotiewer;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.time.format.DateTimeParseException;

/** Null-safe reading of the API answers. Package-private. */
final class Json {

    private Json() {
    }

    /** Trimmed text value ("" if missing or null). */
    static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (value.isMissingNode() || value.isNull()) return "";
        return value.asText("").trim();
    }

    /** Number value, NaN if missing, null or not a number. */
    static double number(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isNumber() ? value.asDouble() : Double.NaN;
    }

    /** An ISO time ("2025-01-12T14:45:15.000Z") or Unix seconds; null if missing. */
    static Instant time(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (value.isNumber()) return Instant.ofEpochSecond(value.asLong());
        if (value.isTextual()) {
            String text = value.asText();
            try {
                return Instant.parse(text);
            } catch (DateTimeParseException e) {
                try {
                    return Instant.ofEpochSecond(Long.parseLong(text.trim()));
                } catch (NumberFormatException ignored) {
                    return null;
                }
            }
        }
        return null;
    }
}
