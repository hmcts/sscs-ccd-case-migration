package uk.gov.hmcts.reform.migration.testsupport;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.core.env.Environment;

import java.util.List;

/**
 * A {@link BeanFactoryPostProcessor} that fails the Spring context before any bean (and so before
 * {@code MigrationJobsRunner}) is created if a downstream URL does not point at localhost.
 *
 * <p>Add {@code @Import(NoRealEnvironmentGuard.class)} to every {@code @SpringBootTest} of this app, so a test
 * can never run a migration against AAT, demo or prod, even when the developer's shell has environment variables
 * from {@code bin/run-against-lower-env.sh}. It is deliberately not a {@code @Configuration}: the app's
 * component scan must not pick it up.
 */
public class NoRealEnvironmentGuard implements BeanFactoryPostProcessor {

    /** Every property that holds a base URL used by a Feign client in this app or sscs-common. */
    public static final List<String> URL_PROPERTIES = List.of(
        "core_case_data.api.url",
        "idam.api.url",
        "idam.oidc.url",
        "idam.s2s-auth.url",
        "location_ref.api.url",
        "judicial-ref.api.url",
        "caseworker-ref.api.url",
        "common-ref.api.url",
        "hmc.url"
    );

    @Override
    public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) {
        check(beanFactory);
    }

    static void check(ConfigurableListableBeanFactory beanFactory) {
        Environment env = beanFactory.getBean(Environment.class);
        for (String property : URL_PROPERTIES) {
            String value = env.getProperty(property);
            if (value == null || !(value.startsWith("http://localhost:") || value.startsWith("http://127.0.0.1:"))) {
                throw new IllegalStateException(
                    "Refusing to start: " + property + "=" + value + " is not a local WireMock URL");
            }
        }
    }
}
