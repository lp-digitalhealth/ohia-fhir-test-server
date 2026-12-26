-- What US Core has a place for and the practice's records did not hold. Every column may be empty, and an empty one
-- adds nothing to the message.

ALTER TABLE ehr.practice ADD COLUMN npi text;

ALTER TABLE ehr.clinician ADD COLUMN phone text;      -- the clinician's own number, if not the practice's

-- US Core's categories of the CDC's list, or asked and not answered (ASKU), or not known (UNK).
ALTER TABLE ehr.patient
    ADD COLUMN race_code text CHECK (race_code IN ('1002-5', '2028-9', '2054-5', '2076-8', '2106-3', 'ASKU', 'UNK')),
    ADD COLUMN race text,
    ADD COLUMN ethnicity_code text CHECK (ethnicity_code IN ('2135-2', '2186-5', 'ASKU', 'UNK')),
    ADD COLUMN ethnicity text,
    ADD COLUMN birth_sex text CHECK (birth_sex IN ('F', 'M', 'UNK')),
    -- A category has its words; "asked" and "not known" have none.
    ADD CHECK ((coalesce(race, '') = '') = (coalesce(race_code, 'UNK') IN ('ASKU', 'UNK'))),
    ADD CHECK ((coalesce(ethnicity, '') = '') = (coalesce(ethnicity_code, 'UNK') IN ('ASKU', 'UNK')));

COMMENT ON COLUMN ehr.coverage.relationship IS 'who the patient is to the insured person: self, spouse or child';
ALTER TABLE ehr.coverage
    ADD COLUMN group_number text,
    ADD COLUMN plan_number text,
    ADD COLUMN insured_given_name text,               -- the insured person, if that is not the patient
    ADD COLUMN insured_family_name text,
    ADD COLUMN insured_birth_date date,
    ADD CHECK (relationship IN ('self', 'spouse', 'child')),
    ADD CHECK (relationship <> 'self' OR num_nonnulls(insured_given_name, insured_family_name, insured_birth_date) = 0),
    ADD CHECK (insured_family_name IS NOT NULL OR num_nonnulls(insured_given_name, insured_birth_date) = 0);

ALTER TABLE ehr.problem
    ADD COLUMN status text CHECK (status IN ('active', 'inactive', 'resolved')),
    ADD COLUMN ended text CHECK (ended ~ '^\d{4}(-(0[1-9]|1[0-2])(-(0[1-9]|[12]\d|3[01]))?)?$'),
    ADD CHECK (ended IS NULL OR status IS NOT DISTINCT FROM 'resolved'),
    ADD CHECK (length(ended) < 10 OR make_date(left(ended, 4)::int, substr(ended, 6, 2)::int, substr(ended, 9, 2)::int) IS NOT NULL),   -- a real day
    -- Compared as exactly as both are known.
    ADD CHECK (left(ended, length(onset)) >= left(onset, length(ended)));

ALTER TABLE ehr.medication
    ADD COLUMN status text CHECK (status IN ('active', 'on-hold', 'stopped', 'completed')),
    ADD COLUMN dose numeric CHECK (dose > 0 AND dose < 'Infinity'),         -- for one time
    ADD COLUMN dose_unit text CHECK (dose_unit !~ '\s'),                        -- UCUM; empty for a count, such as one tablet
    ADD COLUMN directions text,
    ADD COLUMN started date,
    ADD COLUMN ended date,
    ADD COLUMN prescriber_id text REFERENCES ehr.clinician,   -- only if it is known; not whoever wrote the list
    ADD COLUMN prescribed_on date,
    ADD CHECK (ended >= started),
    ADD CHECK (dose_unit IS NULL OR dose IS NOT NULL),
    ADD CHECK (prescribed_on IS NULL OR prescriber_id IS NOT NULL);

ALTER TABLE ehr.allergy
    ADD COLUMN code text,
    ADD COLUMN code_system text CHECK (code_system IN ('RxNorm', 'SNOMED CT')),
    ADD COLUMN code_name text,
    ADD COLUMN reaction text,
    ADD COLUMN reaction_snomed text,
    ADD COLUMN reaction_snomed_name text,
    ADD COLUMN status text CHECK (status IN ('active', 'inactive', 'resolved')),
    ADD CHECK (num_nonnulls(code, code_system, code_name) IN (0, 3) AND code <> '' IS NOT FALSE AND code_name <> '' IS NOT FALSE),
    ADD CHECK (reaction IS NOT NULL OR reaction_snomed IS NULL),
    ADD CHECK (NOT none_known OR num_nonnulls(code, reaction) = 0),
    ADD CHECK (NOT none_known OR coalesce(status, 'active') = 'active');
