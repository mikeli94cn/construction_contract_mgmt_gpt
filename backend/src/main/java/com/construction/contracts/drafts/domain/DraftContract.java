package com.construction.contracts.drafts.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Currency;
import java.util.Locale;

public record DraftContract(long id, long projectId, String reference, long version, int revision, Terms terms) {
    public record Terms(long partnerId, String title, String scopeSummary, String currency, BigDecimal baseAmount,
                        LocalDate startDate, LocalDate endDate) {
        public Terms {
            if (partnerId <= 0) throw invalid("partnerId", "Select a business partner");
            title = text("title", title, 160);
            scopeSummary = text("scopeSummary", scopeSummary, 4000);
            currency = currencyCode(currency);
            int scale = Math.min(Currency.getInstance(currency).getDefaultFractionDigits(), 4);
            if (baseAmount == null || baseAmount.signum() < 0 || baseAmount.scale() > scale
                || baseAmount.precision() - baseAmount.scale() > 15) {
                throw invalid("baseAmount", "Enter a nonnegative amount with at most 15 whole digits and "
                    + scale + " decimal places for " + currency);
            }
            if (outsideDateRange(startDate) || outsideDateRange(endDate)) {
                throw invalid("dates", "Use dates between years 1000 and 9999");
            }
            if (startDate != null && endDate != null && endDate.isBefore(startDate)) {
                throw invalid("endDate", "End date must be on or after the start date");
            }
        }

        private static boolean outsideDateRange(LocalDate date) {
            return date != null && (date.getYear() < 1000 || date.getYear() > 9999);
        }

        private static String currencyCode(String currency) {
            if (currency != null && currency.matches("[A-Za-z]{3}")) {
                String code = currency.toUpperCase(Locale.ROOT);
                try {
                    if (Currency.getInstance(code).getDefaultFractionDigits() >= 0) return code;
                } catch (IllegalArgumentException ignored) {
                    // An unrecognized currency is reported through the same validation error.
                }
            }
            throw invalid("currency", "Enter a supported three-letter currency code");
        }
    }

    public static String normalizeReference(String reference) {
        if (reference == null || !reference.matches("[A-Za-z0-9_-]{1,40}")) {
            throw invalid("reference", "Use 1–40 letters, digits, hyphens or underscores");
        }
        return reference.toUpperCase(Locale.ROOT);
    }

    private static String text(String field, String value, int max) {
        if (value == null || value.isBlank() || value.strip().length() > max) {
            throw invalid(field, "Enter a value up to " + max + " characters");
        }
        return value.strip();
    }

    private static IllegalArgumentException invalid(String field, String detail) {
        return new InvalidField(field, detail);
    }

    public static final class InvalidField extends IllegalArgumentException {
        private final String field;

        public InvalidField(String field, String detail) {
            super(detail);
            this.field = field;
        }

        public String field() { return field; }
    }
}
