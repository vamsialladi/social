package com.truehunt.social.validation;

import com.truehunt.social.exception.BadRequestException;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Centralized email validation and lowercase normalization rules.
 */
public final class EmailPolicy {

    public static final String MSG_REQUIRED = "Email is required.";
    public static final String MSG_NO_SPACES = "Email cannot contain spaces.";
    public static final String MSG_INVALID = "Please enter a valid email address.";
    public static final String MSG_DUPLICATE = "Email already exists.";

    private static final Pattern LOCAL_PART_PATTERN = Pattern.compile("^[A-Za-z0-9._%+-]+$");
    private static final Pattern DOMAIN_LABEL_PATTERN = Pattern.compile("^[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?$");
    private static final Pattern TLD_PATTERN = Pattern.compile("^[A-Za-z]{2,24}$");

    private EmailPolicy() {
    }

    /**
     * Validates a trimmed email address. Returns null if valid, or a clear error message.
     */
    public static String validate(String rawEmail) {
        if (rawEmail == null) {
            return MSG_REQUIRED;
        }
        String trimmed = rawEmail.trim();
        if (trimmed.isEmpty()) {
            return MSG_REQUIRED;
        }
        if (trimmed.length() > 254) {
            return MSG_INVALID;
        }
        for (int i = 0; i < trimmed.length(); i++) {
            if (Character.isWhitespace(trimmed.charAt(i))) {
                return MSG_NO_SPACES;
            }
        }
        int atIndex = trimmed.indexOf('@');
        if (atIndex <= 0 || atIndex != trimmed.lastIndexOf('@') || atIndex == trimmed.length() - 1) {
            return MSG_INVALID;
        }
        String local = trimmed.substring(0, atIndex);
        String domain = trimmed.substring(atIndex + 1);
        if (local.length() > 64 || local.startsWith(".") || local.endsWith(".") || local.contains("..")) {
            return MSG_INVALID;
        }
        if (!LOCAL_PART_PATTERN.matcher(local).matches()) {
            return MSG_INVALID;
        }
        if (domain.startsWith(".") || domain.endsWith(".") || domain.contains("..") || !domain.contains(".")) {
            return MSG_INVALID;
        }
        String[] labels = domain.split("\\.", -1);
        if (labels.length < 2) {
            return MSG_INVALID;
        }
        for (String label : labels) {
            if (!DOMAIN_LABEL_PATTERN.matcher(label).matches()) {
                return MSG_INVALID;
            }
        }
        if (!TLD_PATTERN.matcher(labels[labels.length - 1]).matches()) {
            return MSG_INVALID;
        }
        return null;
    }

    public static String normalize(String rawEmail) {
        return rawEmail == null ? null : rawEmail.trim().toLowerCase(Locale.ROOT);
    }

    public static String validateAndNormalize(String rawEmail) {
        String error = validate(rawEmail);
        if (error != null) {
            throw new BadRequestException("VALIDATION_ERROR", error, Map.of("email", error));
        }
        return normalize(rawEmail);
    }

    public static class JakartaValidator implements ConstraintValidator<ValidEmail, String> {
        private boolean required = true;

        @Override
        public void initialize(ValidEmail constraintAnnotation) {
            this.required = constraintAnnotation.required();
        }

        @Override
        public boolean isValid(String value, ConstraintValidatorContext context) {
            if (value == null) {
                if (!required) {
                    return true;
                }
                return fail(context, MSG_REQUIRED);
            }
            if (!required && value.isBlank()) {
                return fail(context, MSG_REQUIRED);
            }
            String error = EmailPolicy.validate(value);
            if (error != null) {
                return fail(context, error);
            }
            return true;
        }

        private boolean fail(ConstraintValidatorContext context, String message) {
            context.disableDefaultConstraintViolation();
            context.buildConstraintViolationWithTemplate(message).addConstraintViolation();
            return false;
        }
    }
}
