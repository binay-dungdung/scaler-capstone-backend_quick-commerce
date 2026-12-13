-- The email outbox now belongs to the notification module. Its V1 has already copied every row of this table into
-- notification.email_outbox, because the notification schema is migrated before identity.
DROP TABLE email_outbox;
