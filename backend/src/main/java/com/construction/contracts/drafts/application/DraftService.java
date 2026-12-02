package com.construction.contracts.drafts.application;

import com.construction.contracts.audit.application.AuditWriter;
import com.construction.contracts.drafts.domain.DraftContract;
import com.construction.contracts.drafts.domain.DraftContract.Terms;
import com.construction.contracts.partners.application.PartnerService;
import com.construction.contracts.partners.application.PartnerService.ContractPartner;
import com.construction.contracts.projects.application.ProjectService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DraftService {
    public record Page(List<DraftStore.Summary> items, long total, boolean canCreate) {}
    public record Detail(DraftContract draft, ContractPartner partner, boolean canEdit) {}
    public record Fields(String reference, Long partnerId, String title, String scopeSummary, String currency,
                         BigDecimal baseAmount, DateChange startDate, DateChange endDate) {}
    public record DateChange(LocalDate value) {}

    private final DraftStore drafts;
    private final ProjectService projects;
    private final PartnerService partners;
    private final AuditWriter audit;

    public DraftService(DraftStore drafts, ProjectService projects, PartnerService partners, AuditWriter audit) {
        this.drafts = drafts;
        this.projects = projects;
        this.partners = partners;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public Page list(long orgId, long actorId, long projectId, int offset, int size) {
        var access = projects.contractAccess(orgId, actorId, projectId);
        return new Page(drafts.list(orgId, projectId, offset, size), drafts.count(orgId, projectId),
            access.active() && access.canAuthor());
    }

    @Transactional(readOnly = true)
    public Detail get(long orgId, long actorId, long projectId, long contractId) {
        var access = projects.contractAccess(orgId, actorId, projectId);
        DraftContract draft = find(orgId, projectId, contractId);
        return new Detail(draft, partners.contractPartner(orgId, draft.terms().partnerId()),
            access.active() && access.canAuthor());
    }

    @Transactional
    public Detail create(long orgId, long actorId, long projectId, Fields input) {
        projects.lockContractAuthor(orgId, actorId, projectId);
        String reference = DraftContract.normalizeReference(input.reference());
        var terms = new Terms(or(input.partnerId(), 0L), input.title(), input.scopeSummary(), input.currency(),
            input.baseAmount(), date(input.startDate(), null), date(input.endDate(), null));
        var partner = activePartner(orgId, terms.partnerId());
        DraftContract draft;
        try {
            draft = drafts.create(orgId, projectId, actorId, reference, terms);
        } catch (DuplicateKeyException duplicate) {
            throw duplicateReference();
        }
        audit.record(orgId, actorId, "DRAFT_CONTRACT_CREATED", "CONTRACT", draft.id(), "Draft revision 1 created");
        return new Detail(draft, partner, true);
    }

    @Transactional
    public Detail update(long orgId, long actorId, long projectId, long contractId, long version, Fields input) {
        projects.lockContractAuthor(orgId, actorId, projectId);
        DraftContract current = find(orgId, projectId, contractId);
        if (current.version() != version) throw stale();
        Terms old = current.terms();
        var terms = new Terms(or(input.partnerId(), old.partnerId()), or(input.title(), old.title()),
            or(input.scopeSummary(), old.scopeSummary()), or(input.currency(), old.currency()),
            or(input.baseAmount(), old.baseAmount()), date(input.startDate(), old.startDate()),
            date(input.endDate(), old.endDate()));
        var partner = activePartner(orgId, terms.partnerId());
        var updated = new DraftContract(contractId, projectId,
            DraftContract.normalizeReference(or(input.reference(), current.reference())), version, current.revision(), terms);
        try {
            if (!drafts.update(orgId, updated)) throw stale();
        } catch (DuplicateKeyException duplicate) {
            throw duplicateReference();
        }
        audit.record(orgId, actorId, "DRAFT_CONTRACT_UPDATED", "CONTRACT", contractId, "Draft terms updated");
        return new Detail(new DraftContract(contractId, projectId, updated.reference(), version + 1,
            updated.revision(), terms), partner, true);
    }

    private DraftContract find(long orgId, long projectId, long id) {
        return drafts.find(orgId, projectId, id)
            .orElseThrow(() -> new DraftProblem(404, "contract_unavailable", "Contract unavailable"));
    }

    private ContractPartner activePartner(long orgId, long partnerId) {
        var partner = partners.contractPartner(orgId, partnerId);
        if (!partner.active()) {
            throw new DraftProblem(409, "partner_inactive", "Select an active business partner");
        }
        return partner;
    }

    private static LocalDate date(DateChange change, LocalDate current) {
        return change == null ? current : change.value();
    }

    private static <T> T or(T value, T fallback) {
        return value == null ? fallback : value;
    }

    private static DraftProblem duplicateReference() {
        return new DraftProblem(409, "contract_reference_exists", "This contract reference is already in use in the project");
    }

    private static DraftProblem stale() {
        return new DraftProblem(412, "stale_version", "Reload the contract before saving");
    }
}
