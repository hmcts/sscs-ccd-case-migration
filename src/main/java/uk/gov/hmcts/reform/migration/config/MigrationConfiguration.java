package uk.gov.hmcts.reform.migration.config;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import feign.Logger;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.openfeign.support.HttpMessageConverterCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@Slf4j
public class MigrationConfiguration {

    @Bean
    Logger.Level feignLoggerLevel() {
        return Logger.Level.FULL;
    }

    /**
     * Feign JSON handling: requests with the encoder mapper below, responses with the Boot {@code ObjectMapper}.
     */
    @Bean
    HttpMessageConverterCustomizer feignJsonConverters(ObjectMapper objectMapper) {
        return new FeignJsonConvertersCustomizer(feignRequestMapper(), objectMapper);
    }

    /**
     * Same mapper as the Boot 3 {@code @Primary} encoder: plain Jackson 2, explicit nulls written.
     */
    static ObjectMapper feignRequestMapper() {
        ObjectMapper objectMapper = new ObjectMapper();
        objectMapper.setSerializationInclusion(JsonInclude.Include.ALWAYS);
        return objectMapper;
    }
}
