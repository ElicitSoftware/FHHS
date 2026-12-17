package com.elicitsoftware.model;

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
import io.agroal.api.AgroalDataSource;
import io.quarkus.agroal.DataSource;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * UC-003 BR-004: relatives reach the pedigree in the order the respondent entered them (#116).
 * The order is the query's, so the rows are real ones, stored in another order than they were
 * entered in, with more than nine in a step so that an order by text would show.
 */
@QuarkusTest
@QuarkusTestResource(PostgresTestResource.class)
class RelativeOrderTest {

    private static final long RESPONDENT = 881161;
    private static final int RELATIVES = 12;
    private static final List<String> STEPS = List.of("Child", "Sibling", "Mother's Sibling", "Father's Sibling");

    @Inject
    CancerHistoryRepository repository;

    @Inject
    @DataSource("owner")
    AgroalDataSource ownerDataSource;

    @BeforeEach
    void seed() throws SQLException {
        long id = 8811610000L;
        List<String> rows = new ArrayList<>();
        // Each relative has a row of demographics and every other one a row of cancers, which
        // carries no relationship. The last relative entered is stored first.
        for (int i = RELATIVES; i >= 1; i--) {
            for (String step : STEPS) {
                String name = step.replace("'", "''");
                int degree = step.contains("'") ? 2 : 1;
                rows.add("(%d, %d, '%s', %d, '%d', %d, 'female')"
                        .formatted(id++, RESPONDENT, name, i, degree, ageOf(i)));
                if (i % 2 == 0) {
                    rows.add("(%d, %d, '%s', %d, NULL, NULL, NULL)".formatted(id++, RESPONDENT, name, i));
                }
            }
        }
        rows.add("(%d, %d, 'Proband', 0, '0', 45, 'female')".formatted(id, RESPONDENT));
        execute("INSERT INTO report_family_history_survey.fact_sections_view"
                + "(id, respondent_id, step, step_instance, relationship, age, gender) VALUES "
                + String.join(", ", rows));
    }

    @AfterEach
    void remove() throws SQLException {
        execute("DELETE FROM report_family_history_survey.fact_sections_view WHERE respondent_id = " + RESPONDENT);
    }

    /** The age that tells the relative entered {@code i}-th from the others. */
    private static int ageOf(int i) {
        return 80 - i;
    }

    private void execute(String sql) throws SQLException {
        try (Connection connection = ownerDataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    @Test
    @Transactional
    void given_relativesStoredOutOfOrder_when_theFamilyIsAssembled_then_eachGroupIsInTheOrderEntered() {
        FamilyManager manager = new FamilyManager();
        manager.cancerHistoryRepository = repository;

        // Children, siblings, the mother's siblings and the father's, in the order they are sent.
        List<FamilyMember> relatives = manager.getFamily(RESPONDENT).family.stream().filter(m -> m.ID >= 8).toList();

        assertEquals(STEPS.size() * RELATIVES, relatives.size());
        List<String> entered = IntStream.rangeClosed(1, RELATIVES).mapToObj(i -> String.valueOf(ageOf(i))).toList();
        for (int group = 0; group < STEPS.size(); group++) {
            List<FamilyMember> step = relatives.subList(group * RELATIVES, (group + 1) * RELATIVES);
            assertEquals(entered, step.stream().map(m -> m.Age).toList(), STEPS.get(group));
        }
        assertEquals("Child_1", relatives.get(0).name);
        assertEquals("Child_12", relatives.get(11).name);
    }
}
