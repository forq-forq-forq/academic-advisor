-- v2.0 schema extensions: plan sharing, advisor approval workflow, language exemptions & Telegram preferences

ALTER TABLE plan_drafts ADD COLUMN IF NOT EXISTS share_token VARCHAR(64);
ALTER TABLE plan_drafts ADD COLUMN IF NOT EXISTS approval_status VARCHAR(24) NOT NULL DEFAULT 'DRAFT';
ALTER TABLE plan_drafts ADD COLUMN IF NOT EXISTS advisor_comment VARCHAR(500);
ALTER TABLE plan_drafts ADD COLUMN IF NOT EXISTS reviewed_by VARCHAR(64);
ALTER TABLE plan_drafts ADD COLUMN IF NOT EXISTS submitted_at TIMESTAMP;
ALTER TABLE plan_drafts ADD COLUMN IF NOT EXISTS reviewed_at TIMESTAMP;
CREATE UNIQUE INDEX IF NOT EXISTS idx_plan_drafts_share_token ON plan_drafts(share_token);

ALTER TABLE students ADD COLUMN IF NOT EXISTS telegram_handle VARCHAR(64);
ALTER TABLE students ADD COLUMN IF NOT EXISTS telegram_notifications_enabled BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE students ADD COLUMN IF NOT EXISTS language_certificate VARCHAR(120);
