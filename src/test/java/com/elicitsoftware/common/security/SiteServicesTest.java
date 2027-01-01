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

import io.smallrye.config.EnvConfigSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.URI;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * UC-006 BR-010, A9 (umbrella UC-020 BR-010): resolving a report address that names a site
 * service - the reference's form and name, the mapping's rules, and how the two are joined.
 * Plain Java; the configuration is a map.
 */
class SiteServicesTest {

    private static SiteServices mapping(Map<String, String> config) {
        return new SiteServices(key -> Optional.ofNullable(config.get(key)));
    }

    private static SiteServices fhhsAt(String url) {
        return mapping(Map.of("survey.services.fhhs.url", url));
    }

    /** BR-010: only an address beginning {service: is a site-service reference. */
    @Test
    void namesSiteService_onlyAtTheStart() {
        assertTrue(SiteServices.namesSiteService("{service:fhhs}/proband/report"));
        assertTrue(SiteServices.namesSiteService("{service:"));
        assertFalse(SiteServices.namesSiteService("http://fhhs:8080/proband/report"));
        assertFalse(SiteServices.namesSiteService("http://x/{service:fhhs}/proband/report"));
        assertFalse(SiteServices.namesSiteService("/builtin"));
        assertFalse(SiteServices.namesSiteService(null));
    }

    /** BR-010: the setting and its environment variable, upper-cased with each hyphen as _. */
    @Test
    void settingAndVariableNames() {
        assertEquals("survey.services.fhhs.url", SiteServices.settingFor("fhhs"));
        assertEquals("SURVEY_SERVICES_FHHS_URL", SiteServices.variableFor("fhhs"));
        assertEquals("SURVEY_SERVICES_RISK_MODEL_2_URL", SiteServices.variableFor("risk-model-2"));
    }

    /** UC-006 BR-010: the environment variable maps the setting as MicroProfile Config reads it. */
    @Test
    void settingIsReadFromTheEnvironmentVariable() {
        EnvConfigSource environment = new EnvConfigSource(
                Map.of(SiteServices.variableFor("risk-model-2"), "http://risk:9000"), 300);
        assertEquals("http://risk:9000", environment.getValue(SiteServices.settingFor("risk-model-2")));
        SiteServices fromEnvironment = new SiteServices(key -> Optional.ofNullable(environment.getValue(key)));
        assertEquals(URI.create("http://risk:9000/score"), fromEnvironment.resolve("{service:risk-model-2}/score"));
    }

    /** BR-010: the mapped address without its trailing / followed by the rest as written. */
    @Test
    void resolve_joinsMappedAddressAndPath() {
        assertEquals(URI.create("http://fhhs:8080/proband/report"),
                fhhsAt("http://fhhs:8080").resolve("{service:fhhs}/proband/report"));
        assertEquals(URI.create("http://fhhs:8080/proband/report"),
                fhhsAt("http://fhhs:8080//").resolve("{service:fhhs}/proband/report"));
        assertEquals(URI.create("https://reports.example.org/fhhs/proband/report"),
                fhhsAt("https://reports.example.org/fhhs/").resolve("{service:fhhs}/proband/report"));
        assertEquals(URI.create("http://fhhs:8080"), fhhsAt(" http://fhhs:8080/ ").resolve("{service:fhhs}"));
        assertEquals(URI.create("http://fhhs:8080/a/report?x=1"),
                fhhsAt("http://fhhs:8080").resolve("{service:fhhs}/a/report?x=1"));
    }

    /** BR-010: names of up to 63 lower-case letters, digits and hyphens, beginning with a letter. */
    @ParameterizedTest
    @ValueSource(strings = {"a", "risk-model", "r2", "a23456789012345678901234567890123456789012345678901234567890123"})
    void resolve_acceptsValidNames(String name) {
        SiteServices services = mapping(Map.of(SiteServices.settingFor(name), "http://svc:9000"));
        assertEquals(URI.create("http://svc:9000/r"), services.resolve("{service:" + name + "}/r"));
    }

    /** A9: a reference that is not of the form is malformed, and nothing is looked up. */
    @ParameterizedTest
    @ValueSource(strings = {"{service:}/r", "{service:FHHS}/r", "{service:1fhhs}/r", "{service:-x}/r",
            "{service:fh_hs}/r", "{service:fhhs", "{service:fhhs}proband", "{service:fhhs}?x=1",
            "{service: fhhs}/r",
            "{service:a234567890123456789012345678901234567890123456789012345678901234}/r"})
    void resolve_malformedReference(String address) {
        SiteServices services = new SiteServices(key -> {
            throw new AssertionError("looked up " + key);
        });
        SiteServices.UnresolvedSiteService e =
                assertThrows(SiteServices.UnresolvedSiteService.class, () -> services.resolve(address));
        assertTrue(e.getMessage().startsWith("malformed site service reference"), e.getMessage());
    }

    /** A9: an unmapped name is reported with the setting and the variable that map it. */
    @Test
    void resolve_unmappedNamesTheSetting() {
        SiteServices.UnresolvedSiteService e = assertThrows(SiteServices.UnresolvedSiteService.class,
                () -> mapping(Map.of()).resolve("{service:fhhs}/proband/report"));
        assertEquals("site service 'fhhs' is not mapped: set survey.services.fhhs.url (SURVEY_SERVICES_FHHS_URL)",
                e.getMessage());
        assertThrows(SiteServices.UnresolvedSiteService.class, () -> fhhsAt("  ").resolve("{service:fhhs}/r"));
    }

    /** A9, BR-010: a mapped value that is not an absolute http(s) address with a host, or carries more, is refused. */
    @ParameterizedTest
    @ValueSource(strings = {"fhhs:8080", "/proband", "ftp://fhhs/", "http:///path", "http://user:secret@fhhs:8080",
            "http://fhhs:8080/?a=b", "http://fhhs:8080/#top", "http://fh hs:8080", "mailto:x@y"})
    void resolve_wronglyMapped(String mapped) {
        SiteServices.UnresolvedSiteService e = assertThrows(SiteServices.UnresolvedSiteService.class,
                () -> fhhsAt(mapped).resolve("{service:fhhs}/proband/report"));
        assertTrue(e.getMessage().startsWith("site service 'fhhs' is not mapped to a usable address: set "
                + "survey.services.fhhs.url (SURVEY_SERVICES_FHHS_URL)"), e.getMessage());
        assertFalse(e.getMessage().contains("secret"), "the mapped value is not repeated");
    }

    /** A full address is not a site-service reference and is not resolved here. */
    @Test
    void resolve_fullAddressIsRefused() {
        assertThrows(SiteServices.UnresolvedSiteService.class,
                () -> fhhsAt("http://fhhs:8080").resolve("http://fhhs:8080/proband/report"));
    }
}
