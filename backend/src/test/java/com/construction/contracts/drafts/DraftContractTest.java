package com.construction.contracts.drafts;

import static org.junit.jupiter.api.Assertions.*;

import com.construction.contracts.drafts.domain.DraftContract;
import com.construction.contracts.drafts.domain.DraftContract.InvalidField;
import com.construction.contracts.drafts.domain.DraftContract.Terms;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class DraftContractTest {
    @Test
    void acceptsAmountsAtTheStorageAndCurrencyLimits() {
        assertEquals(new BigDecimal("999999999999999.99"), terms("USD", "999999999999999.99").baseAmount());
        assertEquals("KWD", terms("kwd", "1.001").currency());
        assertEquals(new BigDecimal("0"), terms("JPY", "0").baseAmount());
    }

    @Test
    void rejectsUnsupportedCurrenciesAndUnstorableAmounts() {
        assertEquals("currency", assertThrows(InvalidField.class, () -> terms("QQQ", "1.00")).field());
        assertEquals("baseAmount", assertThrows(InvalidField.class, () -> terms("JPY", "0.1")).field());
        assertEquals("baseAmount", assertThrows(InvalidField.class, () -> terms("USD", "1000000000000000")).field());
        assertEquals("baseAmount", assertThrows(InvalidField.class, () -> terms("USD", "-1.00")).field());
    }

    @Test
    void validatesReferenceAndDateRange() {
        assertEquals("BUILD-01", DraftContract.normalizeReference("build-01"));
        assertThrows(InvalidField.class, () -> DraftContract.normalizeReference("build 01"));
        var start = LocalDate.of(2026, 6, 1);
        assertEquals("endDate", assertThrows(InvalidField.class, () ->
            new Terms(1, "Title", "Scope", "USD", BigDecimal.TEN, start, start.minusDays(1))).field());
        assertEquals("dates", assertThrows(InvalidField.class, () ->
            new Terms(1, "Title", "Scope", "USD", BigDecimal.TEN, LocalDate.of(999, 1, 1), null)).field());
    }

    private Terms terms(String currency, String amount) {
        return new Terms(1, "Title", "Scope", currency, new BigDecimal(amount), null, null);
    }
}
