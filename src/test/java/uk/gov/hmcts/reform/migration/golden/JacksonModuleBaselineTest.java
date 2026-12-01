package uk.gov.hmcts.reform.migration.golden;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static uk.gov.hmcts.reform.migration.golden.GoldenFiles.assertMatchesGolden;
import static uk.gov.hmcts.reform.migration.golden.GoldenFiles.canonical;

/**
 * Phase 0 baseline: which Jackson modules {@code findAndRegisterModules()} picks up on this classpath,
 * and the resulting mapper settings. A Boot 4 dependency change that adds or drops a module (for example
 * jackson-module-parameter-names) fails here instead of silently changing (de)serialisation in
 * AddHearingMigration, MultipleHearingsOutcomeMigration and SentToDwpMigration.
 */
class JacksonModuleBaselineTest {

    @Test
    void discoverableModulesMatchBaseline() {
        assertMatchesGolden("jackson/discoverable-modules.json",
                            canonical(MapperFingerprint.discoverableModules()));
    }

    @Test
    void findAndRegisterModulesMapperMatchesBaseline() {
        // Same construction as the three migrations that call findAndRegisterModules().
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

        assertMatchesGolden("jackson/find-and-register-modules-mapper.json",
                            canonical(MapperFingerprint.of(mapper)));
    }
}
