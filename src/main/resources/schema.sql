CREATE TABLE IF NOT EXISTS persistent_logins (
    username VARCHAR(255) NOT NULL,
    series VARCHAR(64) PRIMARY KEY,
    token VARCHAR(64) NOT NULL,
    last_used TIMESTAMP NOT NULL
);
CREATE SEQUENCE IF NOT EXISTS task_public_number_seq START WITH 1;
-- Hibernate update не расширяет существующий CHECK при добавлении значений enum.
ALTER TABLE IF EXISTS notification DROP CONSTRAINT IF EXISTS notification_type_check;
ALTER TABLE IF EXISTS notification ADD CONSTRAINT notification_type_check
CHECK (type IN ('TASK_CLAIMED','TASK_ASSIGNED','ADMIN_MESSAGE','TASK_REJECTED',
'TASK_CANCELLED','TASK_DECLINED','TASK_COMPLETED','QUALITY_REVIEW_REQUESTED','QUALITY_REVIEW_DECIDED','TASK_REMINDER'));

-- Состояние SKIPPED используется для личных напоминаний с отключённой доставкой.
ALTER TABLE IF EXISTS task_reminder DROP CONSTRAINT IF EXISTS task_reminder_state_check;
ALTER TABLE IF EXISTS task_reminder ADD CONSTRAINT task_reminder_state_check
CHECK (state IN ('PENDING','SENT','CANCELLED','SKIPPED'));
