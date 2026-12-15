package uk.gov.hmcts.reform.migration.snapshots;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static uk.gov.hmcts.reform.migration.snapshots.PayloadSnapshots.assertMatchesSnapshot;
import static uk.gov.hmcts.reform.migration.snapshots.PayloadSnapshots.canonical;

/**
 * Jackson 2 baseline: which Jackson modules {@code findAndRegisterModules()} picks up on this classpath,
 * and the resulting mapper settings. A Boot 4 dependency change that adds or drops a module (for example
 * jackson-module-parameter-names) fails here instead of silently changing (de)serialisation in
 * AddHearingMigration, MultipleHearingsOutcomeMigration and SentToDwpMigration.
 */
class JacksonModuleBaselineTest {

    @Test
    void discoverableModulesMatchBaseline() {
        assertMatchesSnapshot("jackson/discoverable-modules.json",
                            canonical(MapperFingerprint.discoverableModules()));
    }

    @Test
    void findAndRegisterModulesMapperMatchesBaseline() {
        // Same construction as the three migrations that call findAndRegisterModules().
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

        assertMatchesSnapshot("jackson/find-and-register-modules-mapper.json",
                            canonical(MapperFingerprint.of(mapper)));
    }
}
