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

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.Config;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * UC-006 BR-010 (umbrella UC-020 BR-010): a report address may name a <em>site service</em>,
 * {@code {service:<name>}/<path>}, in place of a scheme and host. The site maps the name once in
 * configuration, {@code elicit.services.<name>.url} (environment
 * {@code ELICIT_SERVICES_<NAME>_URL}), and this bean turns such an address into the one to call.
 *
 * <p>The mapping is read when the address is resolved, not at startup, because the names come
 * from the survey definition. A name that is not mapped, a mapped value that is not a usable
 * address, and a reference that is not of the form are each reported as an
 * {@link UnresolvedSiteService} whose message names the setting to correct; nothing is guessed.</p>
 */
@ApplicationScoped
public class SiteServices {

    /** How a site-service reference begins. */
    public static final String PREFIX = "{service:";

    /** A service name: lower-case letters, digits and hyphens, beginning with a letter, at most 63. */
    private static final Pattern NAME = Pattern.compile("[a-z][a-z0-9-]{0,62}");

    private final Function<String, Optional<String>> lookup;

    /** The bean: looks each mapping up in the application's configuration when it is needed. */
    @Inject
    public SiteServices(Config config) {
        this(key -> config.getOptionalValue(key, String.class));
    }

    /**
     * For tests and callers without CDI.
     *
     * @param lookup the configuration lookup, from a key such as {@code elicit.services.fhhs.url}
     *               to its value; an empty or blank value means not mapped
     */
    public SiteServices(Function<String, Optional<String>> lookup) {
        this.lookup = lookup;
    }

    /** Whether the address begins as a site-service reference (well formed or not). */
    public static boolean namesSiteService(String address) {
        return address != null && address.startsWith(PREFIX);
    }

    /** The configuration key that maps the name: {@code elicit.services.<name>.url}. */
    public static String settingFor(String name) {
        return "elicit.services." + name + ".url";
    }

    /** The environment variable that maps the name: upper-cased, each hyphen as {@code _}. */
    public static String variableFor(String name) {
        return "ELICIT_SERVICES_" + name.toUpperCase(Locale.ROOT).replace('-', '_') + "_URL";
    }

    /**
     * Resolves a site-service address to the address to call: the mapped value without its
     * trailing {@code /}, followed by the rest of the address as written.
     *
     * @param address a report address for which {@link #namesSiteService} holds
     * @return the address to call
     * @throws UnresolvedSiteService when the reference is malformed, the name is not mapped, or
     *                               the mapped value is not an absolute {@code http}/{@code https}
     *                               address with a host and no user information, query or fragment
     */
    public URI resolve(String address) {
        if (!namesSiteService(address)) {
            throw new UnresolvedSiteService("the address does not name a site service");
        }
        int close = address.indexOf('}');
        String name = close < 0 ? "" : address.substring(PREFIX.length(), close);
        String rest = close < 0 ? "" : address.substring(close + 1);
        if (close < 0 || !NAME.matcher(name).matches() || !(rest.isEmpty() || rest.startsWith("/"))) {
            throw new UnresolvedSiteService("malformed site service reference: write {service:<name>} followed by "
                    + "nothing or a path beginning with /, the name lower-case letters, digits and hyphens, "
                    + "beginning with a letter, at most 63 characters");
        }
        String setting = settingFor(name) + " (" + variableFor(name) + ")";
        String mapped = lookup.apply(settingFor(name)).map(String::strip).orElse("");
        if (mapped.isEmpty()) {
            throw new UnresolvedSiteService("site service '" + name + "' is not mapped: set " + setting);
        }
        if (!usable(mapped)) {
            // The value is not repeated: a wrong one may carry user information.
            throw new UnresolvedSiteService("site service '" + name + "' is not mapped to a usable address: set "
                    + setting + " to an absolute http or https address with a host and no user information, "
                    + "query or fragment");
        }
        String base = mapped;
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        try {
            return new URI(base + rest);
        } catch (URISyntaxException e) {
            throw new UnresolvedSiteService("the path after site service '" + name + "' is not a valid address path");
        }
    }

    /** Whether a mapped value is an absolute http(s) address with a host and nothing a site address may not carry. */
    private static boolean usable(String mapped) {
        URI uri;
        try {
            uri = new URI(mapped);
        } catch (URISyntaxException e) {
            return false;
        }
        return ServiceToken.originOf(uri).isPresent() && uri.getRawQuery() == null && uri.getRawFragment() == null;
    }

    /**
     * A site-service address that cannot be called. The message is for the operator and the
     * report's error section: it names the service and the setting, never the mapped value.
     */
    public static final class UnresolvedSiteService extends RuntimeException {
        UnresolvedSiteService(String message) {
            super(message, null, false, false);
        }
    }
}
