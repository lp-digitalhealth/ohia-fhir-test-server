-- The medical practice's own records, as a practice system keeps them: plain tables, no FHIR and no HL7.
-- One table for each JSON file of 2026-CMS-Connectathon/360x/uc08-kidney-records in ohia-test-data, with the same
-- column names. The loader refuses a file whose columns differ from the table.
-- Never change this file after a release: add V2__....sql.

CREATE TABLE ehr.practice (
    id                   text PRIMARY KEY,
    name                 text NOT NULL,
    oid                  text NOT NULL,
    patient_number_oid   text,
    referral_number_oid  text,
    street               text NOT NULL,
    city                 text NOT NULL,
    state                text NOT NULL,
    zip                  text NOT NULL,
    phone                text NOT NULL,
    direct_address       text NOT NULL,
    practice_type_snomed text NOT NULL,
    practice_type        text NOT NULL
);

CREATE TABLE ehr.clinician (
    id             text PRIMARY KEY,
    practice_id    text NOT NULL REFERENCES ehr.practice,
    npi            text NOT NULL,
    prefix         text,
    given_name     text NOT NULL,
    family_name    text NOT NULL,
    suffix         text,
    specialty_nucc text NOT NULL,
    specialty      text NOT NULL
);

CREATE TABLE ehr.patient (
    id             text PRIMARY KEY,
    practice_id    text NOT NULL REFERENCES ehr.practice,
    patient_number text NOT NULL,
    given_name     text NOT NULL,
    family_name    text NOT NULL,
    birth_date     date NOT NULL,
    sex            text NOT NULL CHECK (sex IN ('F', 'M', 'O', 'U')),
    street         text NOT NULL,
    city           text NOT NULL,
    state          text NOT NULL,
    zip            text NOT NULL,
    phone          text NOT NULL,
    language       text,
    UNIQUE (practice_id, patient_number)
);

CREATE TABLE ehr.coverage (
    id                text PRIMARY KEY,
    patient_id        text NOT NULL REFERENCES ehr.patient,
    position          integer NOT NULL,
    kind              text NOT NULL,
    payer             text NOT NULL,
    plan              text,
    member_id         text NOT NULL,
    relationship      text NOT NULL,
    payer_number      text NOT NULL,
    payer_number_type text NOT NULL,
    payer_number_oid  text NOT NULL,
    valid_from        date,
    valid_to          date
);

-- A problem, medication or allergy always has the clinician's words. Codes are optional.
CREATE TABLE ehr.problem (
    id          text PRIMARY KEY,
    patient_id  text NOT NULL REFERENCES ehr.patient,
    position    integer NOT NULL,
    name        text NOT NULL,
    icd10       text,
    snomed      text,
    snomed_name text,
    onset       text CHECK (onset ~ '^\d{4}(-\d{2}(-\d{2})?)?$')   -- as exact as it is known: year, month or day
);

CREATE TABLE ehr.medication (
    id          text PRIMARY KEY,
    patient_id  text NOT NULL REFERENCES ehr.patient,
    position    integer NOT NULL,
    name        text NOT NULL,
    rxnorm      text,
    rxnorm_name text,
    note        text
);

CREATE TABLE ehr.allergy (
    id         text PRIMARY KEY,
    patient_id text NOT NULL REFERENCES ehr.patient,
    position   integer NOT NULL,
    name       text NOT NULL,
    none_known boolean NOT NULL      -- true: the entry says that there is no known drug allergy
);

CREATE TABLE ehr.visit (
    id           text PRIMARY KEY,
    patient_id   text NOT NULL REFERENCES ehr.patient,
    clinician_id text NOT NULL REFERENCES ehr.clinician,
    started_at   timestamptz NOT NULL
);

CREATE TABLE ehr.document (
    id           text PRIMARY KEY,
    visit_id     text NOT NULL REFERENCES ehr.visit,
    clinician_id text NOT NULL REFERENCES ehr.clinician,
    kind         text NOT NULL,
    written_at   timestamptz NOT NULL,
    history      text,
    assessment   text
);

CREATE TABLE ehr.referral_order (
    id            text PRIMARY KEY,
    patient_id    text NOT NULL REFERENCES ehr.patient,
    visit_id      text NOT NULL REFERENCES ehr.visit,
    document_id   text NOT NULL REFERENCES ehr.document,
    ordered_by_id text NOT NULL REFERENCES ehr.clinician,
    refer_to_id   text NOT NULL REFERENCES ehr.clinician,
    ordered_at    timestamptz NOT NULL,
    priority      text NOT NULL,
    seen_by       date,
    title         text NOT NULL,
    reason        text NOT NULL
);

-- What was built from the tables, where it was sent and what came back. Never a token.
CREATE TABLE ehr.outbound_message (
    id                uuid PRIMARY KEY,
    referral_order_id text NOT NULL REFERENCES ehr.referral_order,
    control_id        text NOT NULL UNIQUE,
    created_at        timestamptz NOT NULL,
    client_id         text NOT NULL,
    target_url        text NOT NULL,
    hl7v2             text NOT NULL,
    document          text NOT NULL,
    package           bytea NOT NULL,
    outcome           text NOT NULL CHECK (outcome IN ('sending', 'delivered', 'rejected-by-target', 'unreachable')),
    http_status       integer,
    answer            text,
    error             text,
    millis            bigint
);
CREATE INDEX ON ehr.outbound_message (referral_order_id, created_at DESC);
