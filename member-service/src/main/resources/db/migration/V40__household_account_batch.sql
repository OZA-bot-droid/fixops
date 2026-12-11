CREATE TABLE household_account_batch_jobs (
 id UUID PRIMARY KEY,
 organization_id BIGINT NOT NULL REFERENCES organizations(id),
 complex_id BIGINT NOT NULL REFERENCES apartment_complexes(id),
 requested_by BIGINT NOT NULL REFERENCES members(id),
 request_key UUID NOT NULL,
 status VARCHAR(24) NOT NULL CHECK(status IN ('PENDING','RUNNING','COMPLETED','PARTIALLY_COMPLETED','FAILED','CANCELLED')),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 completed_at TIMESTAMPTZ,
 UNIQUE(organization_id,complex_id,requested_by,request_key)
);
CREATE UNIQUE INDEX uq_household_batch_active ON household_account_batch_jobs(organization_id,complex_id) WHERE status IN ('PENDING','RUNNING');
CREATE INDEX idx_household_batch_queue ON household_account_batch_jobs(created_at) WHERE status IN ('PENDING','RUNNING');
CREATE TABLE household_account_batch_items (
 job_id UUID NOT NULL REFERENCES household_account_batch_jobs(id) ON DELETE CASCADE,
 location_id BIGINT NOT NULL CHECK(location_id>0),
 building_no VARCHAR(40) NOT NULL,
 unit_no VARCHAR(40) NOT NULL,
 status VARCHAR(16) NOT NULL DEFAULT 'PENDING' CHECK(status IN ('PENDING','CREATED','SKIPPED','FAILED','CANCELLED')),
 attempt_count INTEGER NOT NULL DEFAULT 0 CHECK(attempt_count>=0),
 error_code VARCHAR(64),
 next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 PRIMARY KEY(job_id,location_id)
);
CREATE INDEX idx_household_batch_items_pending ON household_account_batch_items(job_id,next_attempt_at,location_id) WHERE status='PENDING';
