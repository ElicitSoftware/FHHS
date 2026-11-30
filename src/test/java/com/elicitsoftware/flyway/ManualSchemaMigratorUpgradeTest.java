package com.elicitsoftware.flyway;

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

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.exception.FlywayValidateException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Exercises {@link ManualSchemaMigrator}'s upgrade branch — the one path no
 * {@code @QuarkusTest} in this suite touches, since {@code PostgresTestResource} always boots
 * a genuinely fresh Testcontainers Postgres, so {@code ManualSchemaMigrator} always takes the
 * greenfield {@code db/migration} branch before any test method runs. {@code db/migration-v3}
 * (the frozen, pre-Kimball-column-name track) has had zero automated coverage.
 * <p>
 * This is a plain JUnit test, not {@code @QuarkusTest} — {@code ManualSchemaMigrator} calls the
 * Flyway Java API directly, so its exact branching logic can be replicated here against a
 * throwaway container without needing CDI at all.
 * <p>
 * Seeds a "v2.x" pre-Kimball, already-fully-migrated FHHS database by running
 * {@code db/migration-v3}'s complete V0.0.1-V0.0.8 (the frozen, old-column-name copy) against a
 * matching old-shape bootstrap ({@code db/test-legacy}, a copy of {@code db/test} taken before
 * this fix — kept separate because the real {@code db/test} bootstrap now reflects the *new*
 * column names, which the old {@code db/migration-v3} migrations don't know about). Then drives
 * {@code ManualSchemaMigrator}'s exact sequence: validate against {@code db/migration} (must
 * fail, since the fixed V0.0.1 has a different checksum than what's recorded), migrate via
 * {@code db/migration-v3} (a full no-op — nothing new to apply), repair against
 * {@code db/migration}, then validate again (must now succeed) — proving an existing,
 * already-migrated FHHS deployment converges cleanly once this fix ships, without re-running or
 * rewriting any of its data.
 */
class ManualSchemaMigratorUpgradeTest {

    private static final String PASSWORD = "SURVEYPW";
    private static final String OWNER_USER = "elicit_owner";

    private PostgreSQLContainer container;

    @BeforeEach
    void startContainer() {
        container = new PostgreSQLContainer("postgres:17")
                .withDatabaseName("survey")
                .withInitScript("db/testcontainers-init.sql");
        container.start();
    }

    @AfterEach
    void stopContainer() {
        if (container != null) {
            container.stop();
        }
    }

    @Test
    void upgradeTrack_appliedToExistingV2xHistory_convergesOnGreenfieldSchema() throws SQLException {
        // Seed a "v2.x", already-fully-migrated FHHS database: apply the frozen db/migration-v3
        // track (plus its matching old-shape bootstrap) in full, matching how a real existing
        // production FHHS database's Flyway history looks today.
        flywayFor("classpath:db/test-legacy,classpath:db/migration-v3").migrate();

        // ManualSchemaMigrator.validatesCleanly(): db/migration's V0.0.3, V0.0.5 and V0.0.8 are
        // empty on the greenfield track, so their checksums no longer match this "v2.x"
        // history's -- this must fail validation, exactly like a real un-upgraded database
        // would. (V0.0.1 and V0.0.2 no longer exist on the greenfield track at all -- the survey
        // is imported, not seeded (UC-005) -- and a missing migration is deliberately not a
        // signal, so the checksum mismatch is what carries the routing decision.) Validated
        // against db/migration alone, as production does: db/test is the test fixture location
        // and now carries the survey seed.
        assertThrows(FlywayValidateException.class,
                () -> flywayFor("classpath:db/migration").validate(),
                "A pre-fix history must NOT validate cleanly against db/migration -- the emptied "
                        + "greenfield copies of V0.0.3/V0.0.5/V0.0.8 have different checksums");

        // ManualSchemaMigrator's upgrade branch: migrate via db/migration-v3 (a full no-op here
        // -- there is no new version beyond what the seed step already applied), then repair
        // against db/migration so every future boot's validate() succeeds there directly.
        flywayFor("classpath:db/test-legacy,classpath:db/migration-v3").migrate();
        flywayFor("classpath:db/migration").repair();

        // This is the whole point of repair(): the NEXT boot must validate cleanly against
        // db/migration with no further routing through db/migration-v3 -- even though the
        // history still records V0.0.1 and V0.0.2, which db/migration no longer carries
        // (UC-005): the converged database must not be misread as v2.x history again.
        assertDoesNotThrow(() -> flywayFor("classpath:db/migration").validate(),
                "After repair(), db/migration must validate cleanly so every future boot uses it directly");
        assertEquals(2, countHistoryRows("0.0.1", "0.0.2"),
                "the seed rows stay in the history; they are tolerated, not deleted");

        // repair() only rewrites checksums in the history table -- it never touches actual
        // table data or schema. The pre-existing rows this "v2.x" database seeded must still be
        // present, and its metadata/relationships tables must still be shaped the way
        // db/migration-v3's (old-column-name) migrations left them -- proving this fix doesn't
        // require, or silently trigger, any rewrite of an existing deployment's live data.
        assertPreExistingLegacyDataUntouched();
    }

    /**
     * The V2-to-V3 upgrade (DeploymentScript.md) on a database whose history was recorded before
     * 3.0.0 rewrote the copyright header of every migration. The header is part of a migration's
     * checksum, so a real V2 database disagrees with db/migration-v3's files although their SQL is
     * unchanged. {@link ManualSchemaMigrator} repairs against db/migration-v3 before it migrates
     * there; without that repair the upgrade stops at validation.
     */
    @Test
    void upgradeTrack_historyRecordedBeforeTheHeaderChange_isRepairedThenUpgrades() throws SQLException {
        String upgradeTrack = "classpath:db/test-legacy,classpath:db/migration-v3";
        flywayFor(upgradeTrack).migrate();
        try (Connection conn = DriverManager.getConnection(container.getJdbcUrl(), OWNER_USER, PASSWORD);
             PreparedStatement ps = conn.prepareStatement(
                     "UPDATE survey.flyway_fhhs_history SET checksum = checksum + 1 WHERE checksum IS NOT NULL")) {
            assertEquals(true, ps.executeUpdate() > 0, "the seeded history must hold applied migrations");
        }

        assertThrows(FlywayValidateException.class,
                () -> flywayFor(upgradeTrack).migrate(),
                "A history with the old headers' checksums must not pass validation unrepaired -- "
                        + "otherwise this test proves nothing about the repair");

        // ManualSchemaMigrator's upgrade branch, in its order.
        flywayFor(upgradeTrack).repair();
        flywayFor(upgradeTrack).migrate();
        flywayFor("classpath:db/migration").repair();

        assertDoesNotThrow(() -> flywayFor("classpath:db/migration").validate(),
                "The repaired and upgraded database must converge on db/migration");
        assertPreExistingLegacyDataUntouched();
    }

    /**
     * UC-005 BR-007 (FHHS #107): a database a 3.0.0 pre-release installed fresh, started on an
     * image whose migrations carry the rewritten header. Its history holds V0.0.3 to V0.0.9 and
     * never V0.0.1 or V0.0.2, with checksums that no longer match. Read as v2.x history it was
     * sent to db/migration-v3, where repair() marked V0.0.9 deleted and migrate() stopped on the
     * two seeds; it must be corrected in place on the greenfield track instead.
     */
    @Test
    void greenfieldInstallRecordedBeforeTheHeaderChange_isRepairedOnTheGreenfieldTrack() throws SQLException {
        flywayFor("classpath:db/test,classpath:db/migration").migrate();
        // A fresh install never applied the seeds; the fixture applies them only to build the survey.
        execute("DELETE FROM survey.flyway_fhhs_history WHERE version IN ('0.0.1', '0.0.2')");
        makeRecordedChecksumsStale();
        assertThrows(FlywayValidateException.class, () -> flywayFor("classpath:db/migration").validate(),
                "stale checksums must fail validation, or this test proves nothing");

        migratorFor("classpath:db/migration").migrate(null);

        assertConvergedWithNothingDeleted();
    }

    /**
     * UC-005 BR-007 (FHHS #107): the same on a database that reached the greenfield track by the
     * upgrade, or by an install from when the track still seeded: V0.0.1 and V0.0.2 are recorded,
     * and V0.0.9, which only the greenfield track carries, is what shows where it stands.
     */
    @Test
    void convergedHistoryRecordedBeforeTheHeaderChange_isRepairedOnTheGreenfieldTrack() throws SQLException {
        flywayFor("classpath:db/test,classpath:db/migration").migrate();
        makeRecordedChecksumsStale();

        migratorFor("classpath:db/migration").migrate(null);

        assertConvergedWithNothingDeleted();
        assertEquals(2, countHistoryRows("0.0.1", "0.0.2"), "the seed rows stay in the history");
    }

    /**
     * UC-005 BR-007: a v2.x history recorded before the header change still goes to the upgrade
     * track. It records db/migration-v3's versions with none skipped and none beyond them, so
     * nothing marks it as the greenfield track's.
     */
    @Test
    void v2HistoryRecordedBeforeTheHeaderChange_stillTakesTheUpgradeTrack() throws SQLException {
        flywayFor("classpath:db/test-legacy,classpath:db/migration-v3").migrate();
        makeRecordedChecksumsStale();

        migratorFor("classpath:db/test-legacy,classpath:db/migration").migrate(null);

        assertDoesNotThrow(() -> flywayFor("classpath:db/test-legacy,classpath:db/migration").validate(),
                "The repaired and upgraded database must converge on db/migration");
        assertEquals(0, countHistoryRows("0.0.9"),
                "V0.0.9 is applied on the next start, by the greenfield track; the upgrade start does not reach it");
        assertPreExistingLegacyDataUntouched();
    }

    private void assertConvergedWithNothingDeleted() throws SQLException {
        assertDoesNotThrow(() -> flywayFor("classpath:db/migration").validate(),
                "the corrected history must validate against db/migration");
        assertEquals(1, countHistoryRows("0.0.9"), "V0.0.9 stays applied, with no DELETE row beside it");
        try (Connection conn = DriverManager.getConnection(container.getJdbcUrl(), OWNER_USER, PASSWORD);
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT COUNT(*) FROM survey.flyway_fhhs_history WHERE type = 'DELETE'");
             ResultSet rs = ps.executeQuery()) {
            rs.next();
            assertEquals(0, rs.getInt(1), "no applied migration may be marked deleted");
        }
    }

    private void makeRecordedChecksumsStale() throws SQLException {
        execute("UPDATE survey.flyway_fhhs_history SET checksum = checksum + 1 WHERE checksum IS NOT NULL");
    }

    private void execute(String sql) throws SQLException {
        try (Connection conn = DriverManager.getConnection(container.getJdbcUrl(), OWNER_USER, PASSWORD);
             PreparedStatement ps = conn.prepareStatement(sql)) {
            assertEquals(true, ps.executeUpdate() > 0, "the statement must change the seeded history: " + sql);
        }
    }

    /** The real migrator, configured as application.properties configures it, on this container. */
    private ManualSchemaMigrator migratorFor(String locations) {
        PGSimpleDataSource dataSource = new PGSimpleDataSource();
        dataSource.setUrl(container.getJdbcUrl());
        dataSource.setUser(OWNER_USER);
        dataSource.setPassword(PASSWORD);

        ManualSchemaMigrator migrator = new ManualSchemaMigrator();
        migrator.ownerDataSource = dataSource;
        migrator.schemas = "survey";
        migrator.table = "flyway_fhhs_history";
        migrator.configuredLocations = locations;
        migrator.baselineOnMigrate = true;
        migrator.baselineVersion = "0";
        migrator.baselineDescription = "Empty Database";
        migrator.validateOnMigrate = true;
        migrator.connectRetries = 10;
        migrator.surveyUser = "survey_user";
        migrator.surveyAdminUser = "surveyadmin_user";
        migrator.surveyReportUser = "surveyreport_user";
        return migrator;
    }

    private Flyway flywayFor(String locations) {
        Map<String, String> placeholders = Map.of(
                "survey_user", "survey_user",
                "surveyadmin_user", "surveyadmin_user",
                "surveyreport_user", "surveyreport_user");

        return Flyway.configure()
                .dataSource(container.getJdbcUrl(), OWNER_USER, PASSWORD)
                .schemas("survey")
                .table("flyway_fhhs_history")
                .locations(locations.split(","))
                .baselineOnMigrate(true)
                .baselineVersion("0")
                .baselineDescription("Empty Database")
                .validateOnMigrate(true)
                .connectRetries(10)
                // Mirrors ManualSchemaMigrator: a greenfield-only version that the upgrade
                // track has not applied yet (V0.0.9) is pending, not a validation failure; and
                // a recorded version the greenfield track no longer carries (V0.0.1, V0.0.2 --
                // the survey is imported, not seeded, UC-005) is missing, not a failure either.
                .ignoreMigrationPatterns("*:pending", "*:missing")
                .placeholders(placeholders)
                .load();
    }

    /**
     * UC-005: a database initialized on the greenfield track while it still seeded the survey
     * (or the test fixture, which applies the same versions) records V0.0.1 and V0.0.2. Once
     * those files are gone from db/migration, that history must still validate cleanly there,
     * or every such install would be routed back through the upgrade track and fail.
     */
    @Test
    void greenfieldHistoryWithRemovedSeeds_stillValidatesCleanly() throws SQLException {
        flywayFor("classpath:db/test,classpath:db/migration").migrate();
        assertEquals(2, countHistoryRows("0.0.1", "0.0.2"), "the seed versions were applied");

        assertDoesNotThrow(() -> flywayFor("classpath:db/migration").validate(),
                "recorded versions that db/migration no longer carries must be tolerated, not fatal");
    }

    private int countHistoryRows(String... versions) throws SQLException {
        int count = 0;
        try (Connection conn = DriverManager.getConnection(container.getJdbcUrl(), OWNER_USER, PASSWORD)) {
            for (String version : versions) {
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT COUNT(*) FROM survey.flyway_fhhs_history WHERE version = ?")) {
                    ps.setString(1, version);
                    try (ResultSet rs = ps.executeQuery()) {
                        rs.next();
                        count += rs.getInt(1);
                    }
                }
            }
        }
        return count;
    }

    private void assertPreExistingLegacyDataUntouched() throws SQLException {
        try (Connection conn = DriverManager.getConnection(container.getJdbcUrl(), OWNER_USER, PASSWORD)) {
            assertEquals(1, countColumn(conn, "metadata", "step_section_id"),
                    "the seeded v2.x database's metadata table must still carry the old column "
                            + "name -- repair() must not rewrite live schema/data");
            assertEquals(1, countColumn(conn, "relationships", "downstream_s_id"),
                    "the seeded v2.x database's relationships table must still carry the old "
                            + "column name -- repair() must not rewrite live schema/data");
            assertEquals(0, countColumn(conn, "steps", "step_id"),
                    "the seeded v2.x database's steps table predates the durable step_id column "
                            + "entirely -- confirms this really is an old-shape database, not one "
                            + "that accidentally picked up the new fixture");
        }
    }

    private long countColumn(Connection conn, String table, String column) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = 'survey' "
                        + "AND table_name = ? AND column_name = ?")) {
            ps.setString(1, table);
            ps.setString(2, column);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }
}
