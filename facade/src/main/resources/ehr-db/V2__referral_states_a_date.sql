-- 360X states how soon a patient should be seen as a date (seen_by), never as a word.
ALTER TABLE ehr.referral_order DROP COLUMN priority;
