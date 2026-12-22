-- An inpatient whose deposit is more than the final bill gets the difference back, recorded with its own receipt.
ALTER TABLE ipd_payments DROP CONSTRAINT IF EXISTS ipd_payments_kind_check;
ALTER TABLE ipd_payments ADD CONSTRAINT ipd_payments_kind_check CHECK (kind IN ('DEPOSIT', 'PAYMENT', 'REFUND'));
