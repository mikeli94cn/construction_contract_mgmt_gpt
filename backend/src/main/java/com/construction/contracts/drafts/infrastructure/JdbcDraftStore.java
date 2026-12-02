package com.construction.contracts.drafts.infrastructure;

import com.construction.contracts.drafts.application.DraftStore;
import com.construction.contracts.drafts.domain.DraftContract;
import com.construction.contracts.drafts.domain.DraftContract.Terms;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
class JdbcDraftStore implements DraftStore {
    private static final String DRAFTS = """
        FROM contracts c JOIN contract_revisions r
          ON r.organization_id = c.organization_id AND r.contract_id = c.id AND r.revision_number = 1
        WHERE c.organization_id = ? AND c.project_id = ? AND c.status = 'DRAFT'
        """;

    private final JdbcClient jdbc;

    JdbcDraftStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<Summary> list(long orgId, long projectId, int offset, int size) {
        return jdbc.sql("SELECT c.id, c.reference, r.title, r.currency, r.base_amount " + DRAFTS
            + " ORDER BY c.id LIMIT ? OFFSET ?").params(orgId, projectId, size, offset)
            .query((row, index) -> new Summary(row.getLong("id"), row.getString("reference"), row.getString("title"),
                row.getString("currency"), row.getBigDecimal("base_amount"))).list();
    }

    @Override
    public long count(long orgId, long projectId) {
        return jdbc.sql("SELECT COUNT(*) " + DRAFTS).params(orgId, projectId).query(Long.class).single();
    }

    @Override
    public Optional<DraftContract> find(long orgId, long projectId, long contractId) {
        return jdbc.sql("""
            SELECT c.id, c.project_id, c.reference, c.version, r.revision_number, r.partner_id,
                r.title, r.scope_summary, r.currency, r.base_amount, r.start_date, r.end_date
            """ + DRAFTS + " AND c.id = ?").params(orgId, projectId, contractId).query(this::draft).optional();
    }

    @Override
    public DraftContract create(long orgId, long projectId, long actorId, String reference, Terms terms) {
        var key = new GeneratedKeyHolder();
        jdbc.sql("INSERT INTO contracts (organization_id, project_id, reference, status) VALUES (?, ?, ?, 'DRAFT')")
            .params(orgId, projectId, reference).update(key);
        long id = Objects.requireNonNull(key.getKey()).longValue();
        jdbc.sql("""
            INSERT INTO contract_revisions (organization_id, contract_id, revision_number, partner_id,
                title, scope_summary, currency, base_amount, start_date, end_date, created_by)
            VALUES (?, ?, 1, ?, ?, ?, ?, ?, ?, ?, ?)
            """).params(orgId, id, terms.partnerId(), terms.title(), terms.scopeSummary(), terms.currency(),
                terms.baseAmount(), terms.startDate(), terms.endDate(), actorId).update();
        return new DraftContract(id, projectId, reference, 0, 1, terms);
    }

    @Override
    public boolean update(long orgId, DraftContract draft) {
        int updated = jdbc.sql("""
            UPDATE contracts SET reference = ?, version = version + 1
            WHERE organization_id = ? AND project_id = ? AND id = ? AND status = 'DRAFT' AND version = ?
            """).params(draft.reference(), orgId, draft.projectId(), draft.id(), draft.version()).update();
        if (updated == 0) return false;
        Terms terms = draft.terms();
        jdbc.sql("""
            UPDATE contract_revisions SET partner_id = ?, title = ?, scope_summary = ?, currency = ?,
                base_amount = ?, start_date = ?, end_date = ?, updated_at = CURRENT_TIMESTAMP(6)
            WHERE organization_id = ? AND contract_id = ? AND revision_number = ?
            """).params(terms.partnerId(), terms.title(), terms.scopeSummary(), terms.currency(), terms.baseAmount(),
                terms.startDate(), terms.endDate(), orgId, draft.id(), draft.revision()).update();
        return true;
    }

    private DraftContract draft(ResultSet row, int index) throws SQLException {
        var terms = new Terms(row.getLong("partner_id"), row.getString("title"), row.getString("scope_summary"),
            row.getString("currency"), row.getBigDecimal("base_amount").stripTrailingZeros(),
            row.getObject("start_date", LocalDate.class), row.getObject("end_date", LocalDate.class));
        return new DraftContract(row.getLong("id"), row.getLong("project_id"), row.getString("reference"),
            row.getLong("version"), row.getInt("revision_number"), terms);
    }
}
