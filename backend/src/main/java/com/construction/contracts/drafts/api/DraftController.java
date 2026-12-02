package com.construction.contracts.drafts.api;

import com.construction.contracts.drafts.application.DraftService;
import com.construction.contracts.drafts.application.DraftService.DateChange;
import com.construction.contracts.drafts.application.DraftService.Fields;
import com.construction.contracts.drafts.domain.DraftContract.InvalidField;
import com.construction.contracts.identity.api.RequestIdentity;
import com.construction.contracts.web.VersionHeaders;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.math.BigDecimal;
import java.net.URI;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Currency;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/contracts")
class DraftController {
    record Input(String reference, String partnerId, String title, String scopeSummary, String currency,
                 JsonNode baseAmount, JsonNode startDate, JsonNode endDate) {
        Fields fields() {
            return new Fields(reference, parseId(partnerId), title, scopeSummary, currency, parseAmount(baseAmount),
                date("startDate", startDate), date("endDate", endDate));
        }
    }
    record Partner(String id, String referenceCode, String legalName, boolean active) {}
    record Summary(String id, String reference, String title, String currency, String baseAmount, String status) {}
    record Detail(String id, String projectId, String reference, String version, int revision, String status,
                  Partner partner, String title, String scopeSummary, String currency, String baseAmount,
                  LocalDate startDate, LocalDate endDate, boolean canEdit) {}
    record Page(List<Summary> items, int page, int size, long total, boolean canCreate) {}
    private record Scope(long organizationId, long actorId) {}

    private final DraftService service;

    DraftController(DraftService service) {
        this.service = service;
    }

    @GetMapping
    Page list(@PathVariable long projectId, @RequestParam(defaultValue = "0") @Min(0) @Max(100000) int page,
              @RequestParam(defaultValue = "25") @Min(1) @Max(100) int size, HttpServletRequest request) {
        Scope scope = scope(request);
        var result = service.list(scope.organizationId(), scope.actorId(), projectId, page * size, size);
        return new Page(result.items().stream().map(draft -> new Summary(Long.toString(draft.id()), draft.reference(),
            draft.title(), draft.currency(), amount(draft.currency(), draft.baseAmount()), "DRAFT")).toList(),
            page, size, result.total(), result.canCreate());
    }

    @PostMapping
    ResponseEntity<Detail> create(@PathVariable long projectId, @RequestBody Input input, HttpServletRequest request) {
        Scope scope = scope(request);
        Detail detail = detail(service.create(scope.organizationId(), scope.actorId(), projectId, input.fields()));
        return ResponseEntity.created(URI.create("/api/v1/projects/" + projectId + "/contracts/" + detail.id()))
            .eTag('"' + detail.version() + '"').body(detail);
    }

    @GetMapping("/{contractId}")
    ResponseEntity<Detail> get(@PathVariable long projectId, @PathVariable long contractId, HttpServletRequest request) {
        Scope scope = scope(request);
        return response(service.get(scope.organizationId(), scope.actorId(), projectId, contractId));
    }

    @PatchMapping("/{contractId}")
    ResponseEntity<Detail> update(@PathVariable long projectId, @PathVariable long contractId,
                                  @RequestHeader(value = "If-Match", required = false) String match,
                                  @RequestBody Input input, HttpServletRequest request) {
        Scope scope = scope(request);
        return response(service.update(scope.organizationId(), scope.actorId(), projectId, contractId,
            VersionHeaders.requireVersion(match), input.fields()));
    }

    private static Scope scope(HttpServletRequest request) {
        return new Scope(RequestIdentity.selectedOrganization(request), RequestIdentity.userId(request.getUserPrincipal()));
    }

    private static ResponseEntity<Detail> response(DraftService.Detail result) {
        return ResponseEntity.ok().eTag(VersionHeaders.etag(result.draft().version())).body(detail(result));
    }

    private static Detail detail(DraftService.Detail result) {
        var draft = result.draft();
        var terms = draft.terms();
        var partner = result.partner();
        return new Detail(Long.toString(draft.id()), Long.toString(draft.projectId()), draft.reference(),
            Long.toString(draft.version()), draft.revision(), "DRAFT",
            new Partner(Long.toString(partner.id()), partner.referenceCode(), partner.legalName(), partner.active()),
            terms.title(), terms.scopeSummary(), terms.currency(), amount(terms.currency(), terms.baseAmount()),
            terms.startDate(), terms.endDate(), result.canEdit());
    }

    private static String amount(String currency, BigDecimal value) {
        return value.setScale(Math.min(Currency.getInstance(currency).getDefaultFractionDigits(), 4)).toPlainString();
    }

    private static Long parseId(String id) {
        if (id == null) return null;
        if (id.matches("[1-9][0-9]{0,18}")) {
            try {
                return Long.parseLong(id);
            } catch (NumberFormatException ignored) {
                // Overlong identifiers are invalid.
            }
        }
        throw new InvalidField("partnerId", "Select a valid business partner");
    }

    private static BigDecimal parseAmount(JsonNode value) {
        if (value == null) return null;
        if (value.isTextual() && value.asString().matches("[0-9]{1,15}(\\.[0-9]{1,4})?")) {
            return new BigDecimal(value.asString());
        }
        throw new InvalidField("baseAmount", "Enter the amount as a nonnegative decimal string");
    }

    private static DateChange date(String field, JsonNode value) {
        if (value == null) return null;
        if (value.isNull()) return new DateChange(null);
        if (value.isTextual() && value.asString().matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) {
            try {
                return new DateChange(LocalDate.parse(value.asString()));
            } catch (DateTimeParseException ignored) {
                // Malformed calendar dates are reported as field validation errors.
            }
        }
        throw new InvalidField(field, "Enter a date in YYYY-MM-DD format");
    }
}
