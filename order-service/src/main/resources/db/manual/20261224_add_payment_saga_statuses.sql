-- Order Service: allow payment-aware Saga states.
--
-- Hibernate's ddl-auto=update does not alter an existing PostgreSQL CHECK
-- constraint, so this must be run once against an existing order_db.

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
