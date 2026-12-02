CREATE TABLE contracts (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    organization_id BIGINT NOT NULL,
    project_id BIGINT NOT NULL,
    reference VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    status VARCHAR(16) NOT NULL CHECK (status = 'DRAFT'),
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE KEY contract_organization_id (organization_id, id),
    UNIQUE KEY contract_project_reference (organization_id, project_id, reference),
    KEY contract_project_list (organization_id, project_id, id),
    FOREIGN KEY (organization_id, project_id) REFERENCES projects(organization_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE contract_revisions (
    organization_id BIGINT NOT NULL,
    contract_id BIGINT NOT NULL,
    revision_number INT NOT NULL CHECK (revision_number > 0),
    partner_id BIGINT NOT NULL,
    title VARCHAR(160) NOT NULL,
    scope_summary VARCHAR(4000) NOT NULL,
    currency CHAR(3) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    base_amount DECIMAL(19,4) NOT NULL CHECK (base_amount >= 0),
    start_date DATE,
    end_date DATE,
    created_by BIGINT NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (organization_id, contract_id, revision_number),
    FOREIGN KEY (organization_id, contract_id) REFERENCES contracts(organization_id, id),
    FOREIGN KEY (organization_id, partner_id) REFERENCES business_partners(organization_id, id),
    FOREIGN KEY (organization_id, created_by) REFERENCES organization_memberships(organization_id, user_id),
    CHECK (end_date IS NULL OR start_date IS NULL OR end_date >= start_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
