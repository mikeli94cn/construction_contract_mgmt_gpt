package com.construction.contracts.drafts.application;

import com.construction.contracts.drafts.domain.DraftContract;
import com.construction.contracts.drafts.domain.DraftContract.Terms;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

public interface DraftStore {
    record Summary(long id, String reference, String title, String currency, BigDecimal baseAmount) {}

    List<Summary> list(long orgId, long projectId, int offset, int size);
    long count(long orgId, long projectId);
    Optional<DraftContract> find(long orgId, long projectId, long contractId);
    DraftContract create(long orgId, long projectId, long actorId, String reference, Terms terms);
    boolean update(long orgId, DraftContract draft);
}
