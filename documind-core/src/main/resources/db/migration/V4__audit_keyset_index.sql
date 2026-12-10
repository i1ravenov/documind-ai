-- DM-008: the audit log is paged newest-first by id (UUIDv7, time-ordered) per tenant.
CREATE INDEX ix_audit_tenant_id ON audit_event (tenant_id, id DESC);
