ALTER TABLE payout_status ADD COLUMN main_amount INT;
ALTER TABLE payout_status ADD COLUMN main_at TIMESTAMP;
ALTER TABLE payout_status ADD COLUMN main_by VARCHAR(255);
ALTER TABLE payout_status ADD COLUMN group_amount INT;
ALTER TABLE payout_status ADD COLUMN group_at TIMESTAMP;
ALTER TABLE payout_status ADD COLUMN group_by VARCHAR(255);
UPDATE payout_status SET main_amount = 36540, main_at = updated_at, main_by = updated_by WHERE paid_main = TRUE;
UPDATE payout_status SET group_amount = 3000, group_at = updated_at, group_by = updated_by WHERE paid_group = TRUE;
