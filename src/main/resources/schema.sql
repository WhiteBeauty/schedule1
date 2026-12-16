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
'TASK_CANCELLED','TASK_DECLINED','TASK_COMPLETED','QUALITY_REVIEW_REQUESTED','QUALITY_REVIEW_DECIDED','TASK_REMINDER','TASK_LINKED','SHIFT_RETURN', 'SHIFT_UNAVAILABLE'));

-- Состояние SKIPPED используется для личных напоминаний с отключённой доставкой.
ALTER TABLE IF EXISTS task_reminder DROP CONSTRAINT IF EXISTS task_reminder_state_check;
ALTER TABLE IF EXISTS task_reminder ADD CONSTRAINT task_reminder_state_check
CHECK (state IN ('PENDING','SENT','CANCELLED','SKIPPED'));

-- Hibernate не расширяет CHECK уже существующих enum-колонок.
ALTER TABLE IF EXISTS support_task DROP CONSTRAINT IF EXISTS support_task_status_check;
ALTER TABLE IF EXISTS support_task ADD CONSTRAINT support_task_status_check
CHECK (status IN ('PENDING_APPROVAL','UNASSIGNED','ASSIGNED','DONE','REJECTED','CANCELLED','DUPLICATE','PLACEMENT_PENDING'));
ALTER TABLE IF EXISTS task_history DROP CONSTRAINT IF EXISTS task_history_action_check;
ALTER TABLE IF EXISTS task_history ADD CONSTRAINT task_history_action_check
CHECK (action IN ('CREATED','APPROVED','REJECTED','CLAIMED','AUTO_ASSIGNED','COMPLETED','CANCELLED','DECLINED','UPDATED','DELETED','DUPLICATE_LINKED'));

ALTER TABLE IF EXISTS notification_preferences_disabled DROP CONSTRAINT IF EXISTS notification_preferences_disabled_notification_type_check;

ALTER TABLE IF EXISTS notification_preferences_disabled ADD CONSTRAINT notification_preferences_disabled_notification_type_check
CHECK (notification_type IN ('TASK_CLAIMED','TASK_ASSIGNED','ADMIN_MESSAGE','TASK_REJECTED','TASK_CANCELLED','TASK_DECLINED','TASK_COMPLETED','QUALITY_REVIEW_REQUESTED','QUALITY_REVIEW_DECIDED','TASK_REMINDER','TASK_LINKED','SHIFT_RETURN', 'SHIFT_UNAVAILABLE'));
