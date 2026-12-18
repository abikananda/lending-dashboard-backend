-- Hibernate maps the Java String tokenHash field to VARCHAR(64).
-- V12 is already applied, so correct the column with a new migration.
ALTER TABLE password_reset_tokens
    MODIFY COLUMN token_hash VARCHAR(64) NOT NULL;
