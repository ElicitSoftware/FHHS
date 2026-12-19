package com.elicitsoftware.common.security;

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

import com.elicitsoftware.test.PostgresTestResource;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.net.URI;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * UC-006 BR-010: the bean reads elicit.services.&lt;name&gt;.url from the application's
 * configuration when it resolves an address (the %test profile maps fhhs and risk-model).
 */
@QuarkusTest
@QuarkusTestResource(PostgresTestResource.class)
class SiteServicesConfigTest {

    @Inject
    SiteServices siteServices;

    @Test
    void mappedNamesResolveFromConfiguration() {
        assertEquals(URI.create("http://localhost:8091/proband/report"),
                siteServices.resolve("{service:fhhs}/proband/report"));
        assertEquals(URI.create("https://reports.example.org/risk/score"),
                siteServices.resolve("{service:risk-model}/score"));
    }

    @Test
    void unmappedNameIsReported() {
        assertThrows(SiteServices.UnresolvedSiteService.class, () -> siteServices.resolve("{service:other}/r"));
    }
}
