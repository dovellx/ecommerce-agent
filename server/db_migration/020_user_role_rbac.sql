-- Upgrade adi_user with RBAC role column (ADMIN / OPERATOR / AGENT / USER)
-- Migrate historical admins (is_admin = true) to ADMIN while keeping is_admin for backward compatibility.

ALTER TABLE adi_user
    ADD COLUMN IF NOT EXISTS role character varying(32) DEFAULT 'USER' NOT NULL;

UPDATE adi_user
SET role = 'ADMIN'
WHERE is_admin = true
  AND role = 'USER';

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conname = 'chk_adi_user_role'
    ) THEN
        ALTER TABLE adi_user
            ADD CONSTRAINT chk_adi_user_role
                CHECK (role IN ('ADMIN', 'OPERATOR', 'AGENT', 'USER'));
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_adi_user_role ON adi_user (role);

COMMENT ON COLUMN adi_user.role IS 'User RBAC role: ADMIN, OPERATOR, AGENT, USER';
