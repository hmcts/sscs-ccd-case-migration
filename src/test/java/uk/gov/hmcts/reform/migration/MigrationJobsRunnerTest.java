package uk.gov.hmcts.reform.migration;

import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationContext;
import uk.gov.hmcts.reform.migration.service.DataMigrationService;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MigrationJobsRunnerTest {

    private final DataMigrationService first = mock(DataMigrationService.class);
    private final DataMigrationService second = mock(DataMigrationService.class);

    private MigrationJobsRunner runnerWith(Map<String, DataMigrationService> jobs) {
        ApplicationContext context = mock(ApplicationContext.class);
        when(context.getBeansOfType(DataMigrationService.class)).thenReturn(jobs);
        return new MigrationJobsRunner(context);
    }

    private Map<String, DataMigrationService> bothJobs() {
        Map<String, DataMigrationService> jobs = new LinkedHashMap<>();
        jobs.put("first", first);
        jobs.put("second", second);
        return jobs;
    }

    @Test
    void runsEveryEnabledMigration() {
        runnerWith(bothJobs()).run();

        verify(first).migrateCases();
        verify(second).migrateCases();
    }

    @Test
    void runsNothingWhenNoMigrationIsEnabled() {
        assertThatCode(() -> runnerWith(Map.of()).run()).doesNotThrowAnyException();
    }

    @Test
    void anExceptionIsLoggedNotThrownAndStopsTheRemainingJobs() {
        // Unchanged behaviour from CaseMigrationRunner: one try/catch around the whole loop.
        doThrow(new IllegalStateException("boom")).when(first).migrateCases();

        assertThatCode(() -> runnerWith(bothJobs()).run()).doesNotThrowAnyException();
        verify(second, never()).migrateCases();
    }
}
