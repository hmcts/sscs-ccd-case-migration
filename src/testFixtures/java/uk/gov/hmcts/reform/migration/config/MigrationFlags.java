package uk.gov.hmcts.reform.migration.config;

import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotationAttributes;
import org.springframework.core.type.classreading.MetadataReader;

import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Reads the migration on/off flags straight from the {@code @ConditionalOnProperty} annotations in the code, so
 * tests never keep their own list of migrations that could drift.
 */
public final class MigrationFlags {

    /**
     * The runner switch is also a {@code @ConditionalOnProperty}, but it is not a migration flag.
     */
    public static final String RUNNER_FLAG = "migration.runner.enabled";

    private MigrationFlags() {
    }

    /**
     * Component class name to the property it is conditional on, for every conditional component except the runner.
     */
    public static Map<String, String> byComponent() {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false) {
            @Override
            protected boolean isCandidateComponent(MetadataReader reader) {
                // The default implementation also evaluates @Conditional, and with every flag off that drops
                // every migration. Only the annotation's presence matters here.
                return reader.getAnnotationMetadata().hasAnnotation(ConditionalOnProperty.class.getName());
            }
        };
        Map<String, String> flags = new TreeMap<>();
        for (BeanDefinition candidate : scanner.findCandidateComponents("uk.gov.hmcts.reform.migration")) {
            AnnotationAttributes attributes = AnnotationAttributes.fromMap(((AnnotatedBeanDefinition) candidate)
                .getMetadata().getAnnotationAttributes(ConditionalOnProperty.class.getName()));
            String prefix = attributes.getString("prefix");
            String[] names = attributes.getStringArray("name").length > 0
                ? attributes.getStringArray("name") : attributes.getStringArray("value");
            if (names.length != 1) {
                throw new IllegalStateException(candidate.getBeanClassName() + " must be conditional on one property");
            }
            String flag = prefix.isEmpty() ? names[0] : prefix + "." + names[0];
            if (!RUNNER_FLAG.equals(flag)) {
                flags.put(candidate.getBeanClassName(), flag);
            }
        }
        return flags;
    }

    /**
     * Every migration flag named in the code.
     */
    public static Set<String> all() {
        return new TreeSet<>(byComponent().values());
    }
}
