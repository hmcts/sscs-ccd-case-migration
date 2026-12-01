package uk.gov.hmcts.reform.migration.golden;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;

import java.util.List;

/**
 * Fails the Spring context before any bean (and so before {@code CaseMigrationRunner}) is created
 * if a downstream URL does not point at localhost. Import it into every {@code @SpringBootTest}
 * of this app, so a test can never run a migration against AAT, demo or prod, even when the
 * developer's shell has environment variables from {@code bin/run-against-lower-env.sh}.
 */
@TestConfiguration(proxyBeanMethods = false)
public class NoRealEnvironmentGuard {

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

    @Bean
    static BeanFactoryPostProcessor noRealEnvironmentCheck() {
        return NoRealEnvironmentGuard::check;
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
