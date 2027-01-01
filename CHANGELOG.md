# ElicitSurvey FHHS 3.0.0-rc.6

**Release date:** 2026-12-31

FHHS is released with the ElicitSurvey platform, at the platform's version. The platform's release
notes (`docs/release-notes/3.0.0-rc.6.md` in the umbrella repository, ElicitSoftware/ElicitSurvey)
cover the upgrade from 2.x and the changes FHHS shares with Survey and Admin; what concerns FHHS
in particular:

## Breaking changes

- **The Family History Survey arrives by import.** FHHS no longer installs it. Apply
  `family-history-survey.esurvey` in Admin > Apply Survey Definition. Until then FHHS starts,
  reports not ready on `/q/health/ready` and answers report requests with 503; it becomes ready
  on its next health check after the import, without a restart (UC-005).
- **The service token is required.** Every path outside `/q` needs `SURVEY_SERVICE_TOKEN` as a
  bearer token; without a configured token FHHS reports not ready and answers 503.
- **SFTP delivery is off by default** (`family.history.sftp.enabled=true` turns it on), and the
  server's host key is verified against `family.history.sftp.knownHosts` (UC-004 BR-006).
- **The SFTP XML template's `{Token}` is `{AccessCode}`** (UC-004 BR-005).
- **No default database passwords.**
- **Removed:** `GET /familyhistory/health` (use `/q/health/ready`) and the endpoints under
  `/familyhistory/debug`.
- **The definition names FHHS as the site service `fhhs`.** `family-history-survey.esurvey`
  names its three reports and its post-survey action as `{service:fhhs}/...` instead of a host.
  A site maps the name once, with `SURVEY_SERVICES_FHHS_URL` (`survey.services.fhhs.url`) on
  Survey, Admin and FHHS; an unmapped service is not called (umbrella UC-020 BR-010, UC-006
  BR-010). New in 3.0.0-rc.4.
- **Relatives are numbered in the order they were entered** (#116). `Child_1`, `Aunt_2` and so
  on follow the entry order, so a regenerated report can number relatives differently from an
  older one. New in 3.0.0-rc.4.

## Changes

- FHHS reads the survey's own reporting schema, whatever it is named.
- Report output is encoded and report requests are validated; a failing report service's answer
  stays out of the report and the log (UC-004 BR-004).
- SVG rendering refuses external resources and scripts; Apache Batik 1.20.
- SFTP moves to `com.github.mwiede:jsch`, and the values placed in the SFTP metadata file are
  XML-escaped (UC-004 BR-005).
- Elicit Software LLC is the copyright holder; `LICENSE.MD` states that portions were contributed
  by The Regents of the University of Michigan. The new file headers change every migration's
  checksum, and FHHS corrects the recorded ones on its first start, so no `flyway repair` is
  needed.
- Survey definition fixes: every placeholder is delimited, `{S1}` on the Mother and Father steps
  is filled from an answer, and defaultless placeholders get an empty default.
- A respondent with no subject record, which is what one auto-registered by access code is,
  can be read, and with SFTP delivery enabled its delivery is skipped with one warning naming
  the respondent ID (#113, UC-004 BR-010). New in 3.0.0-rc.3.
- Relatives are drawn in the order they were entered; the relatives of one step came back in
  any order (#116). New in 3.0.0-rc.4.
- A half-sibling with cancer stays linked to the shared parent only; they were drawn as a full
  sibling (#124). A pedigree generated before this fix is correct once regenerated. New in
  3.0.0-rc.4.
- The definition's revision is raised, so a site holding the earlier file takes this one as an
  update, and when FHHS builds the filed document it resolves its own report addresses as a
  site service too (#126). New in 3.0.0-rc.4.
- Quarkus 3.40.2.1 and jsch 2.28.9. New in 3.0.0-rc.4.

# Elicit FHHS 0.8.0 (2025-04-30)

## Initial Release
Initial Release of Elicit Software's Family Health History Survey (FHHS)
