package com.construction.contracts.drafts.api;

import com.construction.contracts.drafts.application.DraftProblem;
import com.construction.contracts.drafts.domain.DraftContract.InvalidField;
import com.construction.contracts.partners.application.PartnerProblem;
import com.construction.contracts.projects.application.ProjectProblem;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice(assignableTypes = DraftController.class)
class DraftErrors {
    @ExceptionHandler(DraftProblem.class)
    ProblemDetail draft(DraftProblem error) {
        return problem(error.status(), error.code(), error.getMessage());
    }

    @ExceptionHandler(ProjectProblem.class)
    ProblemDetail project(ProjectProblem error) {
        return problem(error.status(), error.code(), error.getMessage());
    }

    @ExceptionHandler(PartnerProblem.class)
    ProblemDetail partner(PartnerProblem error) {
        return problem(error.status(), error.code(), error.getMessage());
    }

    @ExceptionHandler(InvalidField.class)
    ProblemDetail field(InvalidField error) {
        var detail = problem(400, "validation_failed", error.getMessage());
        detail.setProperty("errors", List.of(Map.of("field", error.field(), "message", error.getMessage())));
        return detail;
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ProblemDetail malformed() {
        return problem(400, "validation_failed", "Check the submitted contract fields");
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    ProblemDetail query() {
        return problem(400, "validation_failed", "Check the pagination parameters");
    }

    @ExceptionHandler(ResponseStatusException.class)
    ProblemDetail version(ResponseStatusException error) {
        var detail = error.getBody();
        detail.setProperty("code", error.getStatusCode().value() == 428 ? "version_required" : "stale_version");
        return detail;
    }

    private ProblemDetail problem(int status, String code, String message) {
        var detail = ProblemDetail.forStatusAndDetail(HttpStatusCode.valueOf(status), message);
        detail.setProperty("code", code);
        return detail;
    }
}
