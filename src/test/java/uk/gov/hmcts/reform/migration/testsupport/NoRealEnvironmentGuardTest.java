package uk.gov.hmcts.reform.migration.testsupport;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NoRealEnvironmentGuardTest {

    private static DefaultListableBeanFactory factoryWith(MockEnvironment env) {
        DefaultListableBeanFactory factory = new DefaultListableBeanFactory();
        factory.registerSingleton("environment", env);
        return factory;
    }

    private static MockEnvironment allLocal() {
        MockEnvironment env = new MockEnvironment();
        NoRealEnvironmentGuard.URL_PROPERTIES.forEach(p -> env.setProperty(p, "http://localhost:12345"));
        return env;
    }

    @Test
    void acceptsLocalUrls() {
        assertThatCode(() -> NoRealEnvironmentGuard.check(factoryWith(allLocal()))).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "http://ccd-data-store-api-aat.service.core-compute-aat.internal",
        "https://idam-web-public.aat.platform.hmcts.net",
        "http://localhost.evil.example:80",
        ""
    })
    void rejectsNonLocalUrls(String url) {
        MockEnvironment env = allLocal();
        env.setProperty("core_case_data.api.url", url);

        assertThatThrownBy(() -> NoRealEnvironmentGuard.check(factoryWith(env)))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("core_case_data.api.url");
    }

    @Test
    void rejectsMissingUrl() {
        MockEnvironment env = new MockEnvironment();

        assertThatThrownBy(() -> NoRealEnvironmentGuard.check(factoryWith(env)))
            .isInstanceOf(IllegalStateException.class);
    }
}
