package uk.gov.hmcts.reform.migration.config;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.source.ConfigurationPropertyName;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotationAttributes;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.type.classreading.MetadataReader;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks {@code application.yaml} itself, without starting the app or running any migration.
 */
class ApplicationYamlTest {

    private static List<PropertySource<?>> yaml;

    @BeforeAll
    static void loadYaml() throws IOException {
        yaml = new YamlPropertySourceLoader().load("application.yaml", new ClassPathResource("application.yaml"));
    }

    private static Set<String> yamlKeys() {
        Set<String> keys = new TreeSet<>();
        yaml.forEach(source -> keys.addAll(Arrays.asList(((EnumerablePropertySource<?>) source).getPropertyNames())));
        return keys;
    }

    private static Object rawValue(String key) {
        return yaml.stream().map(source -> source.getProperty(key)).filter(Objects::nonNull).findFirst().orElse(null);
    }

    /**
     * Every property named in a migration's {@code @ConditionalOnProperty}.
     */
    private static Set<String> migrationFlagsInCode() {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false) {
            @Override
            protected boolean isCandidateComponent(MetadataReader reader) {
                // The default implementation also evaluates @Conditional, and with every flag off that drops
                // every migration. Only the annotation's presence matters here.
                return reader.getAnnotationMetadata().hasAnnotation(ConditionalOnProperty.class.getName());
            }
        };
        Set<String> flags = new TreeSet<>();
        for (BeanDefinition candidate : scanner.findCandidateComponents("uk.gov.hmcts.reform.migration")) {
            AnnotationAttributes attributes = AnnotationAttributes.fromMap(((AnnotatedBeanDefinition) candidate)
                .getMetadata().getAnnotationAttributes(ConditionalOnProperty.class.getName()));
            String prefix = attributes.getString("prefix");
            String[] names = attributes.getStringArray("name").length > 0
                ? attributes.getStringArray("name") : attributes.getStringArray("value");
            for (String name : names) {
                flags.add(prefix.isEmpty() ? name : prefix + "." + name);
            }
        }
        return flags;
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
}
