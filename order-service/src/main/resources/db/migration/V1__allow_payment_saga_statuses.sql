-- Order Service: allow payment-aware Saga states.
--
-- Existing databases are baselined by Flyway at version 0, so this migration
-- upgrades their existing CHECK constraint. A fresh database is still created
-- by Hibernate in this learning-stage setup; in that case this migration is a
-- no-op because the table does not exist yet.

DO $$
BEGIN
    IF to_regclass('public.idempotency_records') IS NULL THEN
        RETURN;
    END IF;

    ALTER TABLE idempotency_records
        DROP CONSTRAINT IF EXISTS idempotency_records_status_check;

    ALTER TABLE idempotency_records
        ADD CONSTRAINT idempotency_records_status_check
        CHECK (
            status IN (
                'PROCESSING',
                'RESERVATION_PENDING',
                'INVENTORY_RESERVED',
                'PAYMENT_PENDING',
                'PAYMENT_AUTHORIZED',
                'COMPENSATION_PENDING',
                'COMPENSATED',
                'COMPLETED',
                'FAILED'
            )
        );
END
$$;
