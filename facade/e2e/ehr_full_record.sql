-- A value in every column that Angela's story leaves empty. Invented, for the throwaway database of ehr_e2e.sh only.
INSERT INTO ehr.clinician (id, practice_id, npi, given_name, family_name, suffix, specialty_nucc, specialty)
    VALUES ('wren', 'kidney', '2100000233', 'Tobias', 'Wren', 'MD', '207Q00000X', 'Family Medicine');
UPDATE ehr.clinician SET phone = '513-555-0177' WHERE id = 'voss';
UPDATE ehr.patient SET race_code = '2106-3', race = 'White', ethnicity_code = '2186-5', ethnicity = 'Not Hispanic or Latino', birth_sex = 'F';
UPDATE ehr.coverage SET relationship = 'spouse', group_number = 'GRP-77', plan_number = 'PLN-9', insured_given_name = 'Paul',
    insured_family_name = 'Brooks', insured_birth_date = '1966-03-04' WHERE id = 'coverage-1';
UPDATE ehr.coverage SET relationship = 'child', insured_given_name = 'Ruth', insured_family_name = 'Allen',
    insured_birth_date = '1941-05-06' WHERE id = 'coverage-2';
UPDATE ehr.problem SET status = 'resolved', ended = '2026-11-05' WHERE id = 'problem-1';
UPDATE ehr.problem SET status = 'inactive' WHERE id = 'problem-2';
UPDATE ehr.problem SET status = 'resolved' WHERE id = 'problem-4';
UPDATE ehr.medication SET dose = 5, dose_unit = 'mg', directions = 'One tablet every morning', started = '2025-03-01',
    prescriber_id = 'wren', prescribed_on = '2025-02-27' WHERE id = 'medication-2';
UPDATE ehr.medication SET status = 'stopped', ended = '2026-10-01' WHERE id = 'medication-3';
UPDATE ehr.medication SET status = 'on-hold' WHERE id = 'medication-6';
UPDATE ehr.medication SET status = 'completed', ended = '2026-08-01' WHERE id = 'medication-7';
UPDATE ehr.medication SET dose = 1 WHERE id = 'medication-8';
UPDATE ehr.allergy SET none_known = false, name = 'Penicillin', code = '764146007', code_system = 'SNOMED CT', code_name = 'Penicillin',
    reaction = 'Hives', reaction_snomed = '126485001', reaction_snomed_name = 'Urticaria', status = 'active' WHERE id = 'allergy-1';
INSERT INTO ehr.allergy (id, patient_id, position, name, none_known, reaction, status)
    VALUES ('allergy-2', 'angela-brooks', 2, 'Adhesive tape', false, 'Itching', 'inactive');
INSERT INTO ehr.allergy (id, patient_id, position, name, none_known, code, code_system, code_name, status)
    VALUES ('allergy-3', 'angela-brooks', 3, 'Amoxicillin', false, '723', 'RxNorm', 'amoxicillin', 'resolved');
