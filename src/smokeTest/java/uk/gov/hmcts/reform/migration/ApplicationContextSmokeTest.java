package uk.gov.hmcts.reform.migration;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.wiremock.spring.ConfigureWireMock;
import org.wiremock.spring.EnableWireMock;
import org.wiremock.spring.InjectWireMock;
import uk.gov.hmcts.reform.migration.config.MigrationFlags;
import uk.gov.hmcts.reform.migration.service.DataMigrationService;
import uk.gov.hmcts.reform.migration.testsupport.NoRealEnvironmentGuard;
import uk.gov.hmcts.reform.sscs.service.AirLookupService;
import uk.gov.hmcts.reform.sscs.service.RegionalProcessingCenterService;
import uk.gov.hmcts.reform.sscs.service.VenueDataLoader;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Starts the whole application with every migration switched on and the runner switched off.
 *
 * <p>This proves each migration's beans can still be created (dependencies, {@code @Value} placeholders,
 * Feign clients, reference data) after a dependency upgrade, without running any migration. Three things stop a
 * migration from running here: {@code migration.runner.enabled=false}, every downstream URL is a WireMock server
 * with no stubs, and {@link NoRealEnvironmentGuard} fails the context before any bean is created if a URL is not
 * local. {@link #noRequestIsSentAnywhere()} checks the result.
 *
 * <p>The flags come from the code ({@link MigrationFlags}), so a new migration is covered without editing this
 * test.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Import(NoRealEnvironmentGuard.class)
@TestPropertySource(
    locations = "classpath:smoke-tests/all-migrations-context.properties",
    properties = MigrationFlags.RUNNER_FLAG + "=false")
@EnableWireMock(@ConfigureWireMock(
    name = "smoke",
    resetWireMockServer = false,
    baseUrlProperties = {
        "core_case_data.api.url",
        "idam.api.url",
        "idam.oidc.url",
        "idam.s2s-auth.url",
        "location_ref.api.url",
        "judicial-ref.api.url",
        "caseworker-ref.api.url",
        "common-ref.api.url",
        "hmc.url"
    }))
class ApplicationContextSmokeTest {

    @InjectWireMock("smoke")
    WireMockServer wireMock;

    @Autowired
    ApplicationContext context;

    @DynamicPropertySource
    static void enableEveryMigration(DynamicPropertyRegistry registry) {
        MigrationFlags.all().forEach(flag -> registry.add(flag, () -> "true"));
    }

    @Test
    void theRunnerIsNotCreated() {
        assertThat(context.getBeanNamesForType(MigrationJobsRunner.class)).isEmpty();
        assertThat(context.getBeansOfType(CommandLineRunner.class).values())
            .noneMatch(runner -> runner.getClass().getName().startsWith("uk.gov.hmcts.reform.migration"));
    }

    @Test
    void everyConditionalComponentIsCreated() throws ClassNotFoundException {
        assertThat(MigrationFlags.byComponent()).isNotEmpty();
        for (Map.Entry<String, String> component : MigrationFlags.byComponent().entrySet()) {
            assertThat(context.getBeanNamesForType(Class.forName(component.getKey())))
                .as(component.getKey() + " (" + component.getValue() + ")")
                .isNotEmpty();
        }
        assertThat(context.getBeansOfType(DataMigrationService.class)).isNotEmpty();
    }

    @Test
    void noRequestIsSentAnywhere() {
        assertThat(wireMock.getAllServeEvents()).isEmpty();
    }

    @Test
    void referenceDataIsLoadedAtStartup() {
        assertThat(context.getBean(RegionalProcessingCenterService.class).getRegionalProcessingCenterMap())
            .isNotEmpty();
        assertThat(context.getBean(VenueDataLoader.class).getVenueDetailsMap()).isNotEmpty();
        assertThat(context.getBean(AirLookupService.class).getLookupRegionalCentreByPostcode()).isNotEmpty();
    }
}
