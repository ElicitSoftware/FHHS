package com.elicitsoftware.familyhistory;

/*-
 * ***LICENSE_START***
 * Elicit FHHS
 * %%
 * Copyright (C) 2025 - 2026 Elicit Software LLC
 * %%
 * PolyForm Noncommercial License 1.0.0
 * <https://polyformproject.org/licenses/noncommercial/1.0.0>
 * ***LICENSE_END***
 */

import com.elicitsoftware.model.Status;
import com.elicitsoftware.test.PostgresTestResource;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * UC-004 BR-007 (issue #113): the status row of a respondent with no subject record, which is
 * what one auto-registered by access code is, has no department, name or XID. It is read from the
 * database like any other row, and its delivery fails by the XID rule rather than on the read.
 */
@QuarkusTest
@QuarkusTestResource(PostgresTestResource.class)
class StatusWithoutSubjectTest {

    /** The fixture's respondent without a subject (V0.0.2.1__STATUS_VIEW_FIXTURE.sql). */
    private static final long RESPONDENT_ID = 9113L;

    private Status load() {
        return QuarkusTransaction.requiringNew()
                .call(() -> Status.<Status>find("respondentId", RESPONDENT_ID).firstResult());
    }

    /** UC-004 BR-007: the row loads, with its absent department absent. */
    @Test
    void rowOfARespondentWithoutSubjectIsRead() {
        Status status = load();

        assertNotNull(status);
        assertEquals(RESPONDENT_ID, status.getRespondentId());
        assertEquals(-RESPONDENT_ID, status.getId());
        assertEquals(1L, status.getSurveyId());
        assertEquals("Finished", status.getStatus());
        assertNull(status.getDepartmentId());
        assertNull(status.getDepartmentName());
        assertNull(status.getXid());
        assertNull(status.getFirstName());
    }

    /** UC-004 BR-007, A1: with no XID nothing is generated; the delivery fails by the XID rule. */
    @Test
    void deliveryOfARespondentWithoutSubjectFailsByTheXidRule() {
        Status status = load();
        FamilyHistoryReportService service = new FamilyHistoryReportService();

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> service.doGenerateAndUploadFamilyHistoryReport(status));
        assertEquals(FamilyHistoryReportService.INVALID_XID_MESSAGE, failure.getMessage());
    }
}
