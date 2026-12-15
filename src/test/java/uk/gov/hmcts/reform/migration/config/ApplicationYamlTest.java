package uk.gov.hmcts.reform.migration.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.source.ConfigurationPropertyName;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks {@code application.yaml} itself, without starting the app or running any migration.
 */
class ApplicationYamlTest {

    private static final List<PropertySource<?>> yaml = loadYaml();

    private static List<PropertySource<?>> loadYaml() {
        try {
            return new YamlPropertySourceLoader().load("application.yaml", new ClassPathResource("application.yaml"));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Set<String> yamlKeys() {
        Set<String> keys = new TreeSet<>();
        yaml.forEach(source -> keys.addAll(Arrays.asList(((EnumerablePropertySource<?>) source).getPropertyNames())));
        return keys;
    }

    private static Object rawValue(String key) {
        return yaml.stream().map(source -> source.getProperty(key)).filter(Objects::nonNull).findFirst().orElse(null);
    }

    private static Set<String> migrationFlagsInCode() {
        return MigrationFlags.all();
    }

    /**
     * The YAML key Spring would bind to {@code flag}, using Boot's relaxed names (so code
     * {@code migration.readytolist.enabled} matches YAML {@code migration.readyToList.enabled}).
     */
    private static Optional<String> yamlKeyFor(String flag) {
        ConfigurationPropertyName name = ConfigurationPropertyName.adapt(flag, '.');
        return yamlKeys().stream().filter(key -> ConfigurationPropertyName.adapt(key, '.').equals(name)).findFirst();
    }

    @Test
    void everyMigrationFlagInCodeIsDefinedInYaml() {
        // Caught the case-management-location flag, whose missing space made the key unbindable.
        assertThat(migrationFlagsInCode()).isNotEmpty()
            .allSatisfy(flag -> assertThat(yamlKeyFor(flag)).as(flag).isPresent());
    }

    @Test
    void everyMigrationFlagDefaultsToFalse() {
        assertThat(migrationFlagsInCode()).allSatisfy(flag ->
            assertThat(String.valueOf(yamlKeyFor(flag).map(ApplicationYamlTest::rawValue).orElse(null)))
                .as(flag).matches("\\$\\{[A-Z0-9_]+:false}"));
    }

    @Test
    void referenceDataFailFastIsOn() {
        assertThat(rawValue("sscs.reference-data.fail-fast")).isEqualTo(true);
    }

    /**
     * The yaml-only environment the app would see with just {@code environmentVariables} set.
     */
    private static StandardEnvironment environmentWith(Map<String, Object> environmentVariables) {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().addFirst(new MapPropertySource("env", environmentVariables));
        yaml.forEach(environment.getPropertySources()::addLast);
        // Relaxed names, as @ConditionalOnProperty resolves them in the running app.
        ConfigurationPropertySources.attach(environment);
        return environment;
    }

    @Test
    void jackson2IsThePreferredJsonMapper() {
        assertThat(rawValue("spring.http.converters.preferred-json-mapper")).isEqualTo("jackson2");
    }

    @Test
    void everyMigrationFlagIsSwitchedOnByTheEnvironmentVariableInItsPlaceholder() {
        for (String flag : migrationFlagsInCode()) {
            String placeholder = String.valueOf(rawValue(yamlKeyFor(flag).orElseThrow()));
            String variable = placeholder.substring(2, placeholder.indexOf(':'));

            assertThat(environmentWith(Map.of(variable, "true")).getProperty(flag)).as(flag).isEqualTo("true");
            assertThat(environmentWith(Map.of()).getProperty(flag)).as(flag).isEqualTo("false");
        }
    }
}
