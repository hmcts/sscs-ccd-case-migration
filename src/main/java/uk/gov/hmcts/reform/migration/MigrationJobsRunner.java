package uk.gov.hmcts.reform.migration;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.reform.migration.service.DataMigrationService;

import java.util.Map;

/**
 * Runs every enabled migration once the application has started (moved unchanged from
 * {@link CaseMigrationRunner}).
 *
 * <p>Active unless {@code migration.runner.enabled=false}. Deployed environments never set the property, so the
 * job behaves exactly as before; tests set it to {@code false} to start the whole application without running
 * any migration (see {@code ApplicationContextSmokeTest}).
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "migration.runner.enabled", havingValue = "true", matchIfMissing = true)
public class MigrationJobsRunner implements CommandLineRunner {

    private final ApplicationContext applicationContext;

    public MigrationJobsRunner(ApplicationContext applicationContext) {
        this.applicationContext = applicationContext;
    }

    @Override
    public void run(String... args) {
        try {
            getMigrationJobs().forEach((name, job) -> {
                log.info("Running Migration job: {}", name);
                job.migrateCases();
            });
        } catch (Exception e) {
            log.error("Migration failed with the following reason: {}", e.getMessage(), e);
        }
    }

    public Map<String, DataMigrationService> getMigrationJobs() {
        return applicationContext.getBeansOfType(DataMigrationService.class);
    }
}
