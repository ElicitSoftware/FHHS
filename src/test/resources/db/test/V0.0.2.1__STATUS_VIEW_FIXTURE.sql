---
-- ***LICENSE_START***
-- Elicit FHHS
-- %%
-- Copyright (C) 2025 - 2026 Elicit Software LLC
-- %%
-- PolyForm Noncommercial License 1.0.0
-- <https://polyformproject.org/licenses/noncommercial/1.0.0>
-- ***LICENSE_END***
---

-- TEST FIXTURE (UC-004 BR-007, issue #113). survey.status is Admin's view (Admin V0.0.27), which
-- the test database does not have, and neither has it Admin's subjects and departments tables.
-- This stand-in has the view's columns, names and types, and gives every respondent the row the
-- real view gives one with no subject record: the id is the respondent's negated, and the name,
-- contact details, XID and department are null. Respondent 9113 is such a respondent, finished.
CREATE VIEW survey.status AS
SELECT -r.id::bigint AS id,
       r.id::bigint AS respondent_id,
       r.survey_id::bigint AS survey_id,
       NULL::varchar(255) AS firstname,
       NULL::varchar(255) AS lastname,
       NULL::date AS dob,
       NULL::varchar(255) AS email,
       NULL::varchar(255) AS middlename,
       NULL::varchar(255) AS phone,
       NULL::varchar(255) AS xid,
       r.created_dt,
       r.finalized_dt,
       NULL::varchar(255) AS department_name,
       NULL::bigint AS department_id,
       r.access_code,
       CASE
           WHEN r.first_access_dt IS NULL AND r.finalized_dt IS NULL THEN 'Not Started'::text
           WHEN r.first_access_dt IS NOT NULL AND r.finalized_dt IS NULL THEN 'In Progress'::text
           ELSE 'Finished'::text
       END AS status,
       NULL::varchar(255) AS department_code
FROM survey.respondents r;

INSERT INTO survey.respondents (id, first_access_dt, finalized_dt, active, logins, survey_id, access_code)
VALUES (9113, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, false, 1, 1, 'Fx113NoSubj');

-- As Admin V0.0.27 grants it.
GRANT SELECT ON survey.status TO survey_db_user;
