package uk.gov.hmcts.reform.migration.config;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import feign.Request;
import feign.RequestTemplate;
import feign.Response;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.boot.http.converter.autoconfigure.ClientHttpMessageConvertersCustomizer;
import org.springframework.cloud.openfeign.support.FeignHttpMessageConverters;
import org.springframework.cloud.openfeign.support.HttpMessageConverterCustomizer;
import org.springframework.cloud.openfeign.support.SpringDecoder;
import org.springframework.cloud.openfeign.support.SpringEncoder;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs the real OpenFeign 5 encoder/decoder over the converter list Boot 4 builds, with
 * {@link FeignJsonConvertersCustomizer} applied, and checks the Boot 3 behaviour the snapshot payloads depend on.
 */
@SuppressWarnings("removal")
class FeignJsonConvertersCustomizerTest {

    /** Like the Boot ObjectMapper: unknown properties ignored, java.time supported. */
    private static final ObjectMapper RESPONSE_MAPPER = new ObjectMapper()
        .registerModule(new JavaTimeModule())
        .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    record Sample(String name, LocalDate date) {
    }

    private static FeignHttpMessageConverters feignConverters() {
        DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
        // What Boot 4's DefaultClientHttpMessageConvertersCustomizer does with the app's converter bean
        // (HttpMessageConverterConfiguration): adds it as a custom converter, ahead of the String converter.
        ClientHttpMessageConvertersCustomizer bootCustomizer =
            builder -> builder.addCustomConverter(new MappingJackson2HttpMessageConverter(RESPONSE_MAPPER));
        beans.registerSingleton("bootCustomizer", bootCustomizer);
        beans.registerSingleton("feignJsonConverters",
                                new FeignJsonConvertersCustomizer(MigrationConfiguration.feignRequestMapper(),
                                                                  RESPONSE_MAPPER));
        return new FeignHttpMessageConverters(beans.getBeanProvider(ClientHttpMessageConvertersCustomizer.class),
                                              beans.getBeanProvider(HttpMessageConverterCustomizer.class));
    }

    private static DefaultListableBeanFactory holding(FeignHttpMessageConverters converters) {
        DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
        beans.registerSingleton("feignHttpMessageConverters", converters);
        return beans;
    }

    private static String encode(Object body, Class<?> type) {
        SpringEncoder encoder = new SpringEncoder(
            holding(feignConverters()).getBeanProvider(FeignHttpMessageConverters.class));
        RequestTemplate template = new RequestTemplate();
        template.header("Content-Type", "application/json");
        encoder.encode(body, type, template);
        return new String(template.body(), StandardCharsets.UTF_8);
    }

    @Test
    void leavesTwoJsonConvertersAfterTheStringConverter() {
        List<HttpMessageConverter<?>> converters = feignConverters().getConverters();

        List<HttpMessageConverter<?>> json = converters.stream()
            .filter(FeignJsonConvertersCustomizer::isJsonConverter)
            .toList();
        assertThat(json).hasSize(2);
        assertThat(json.getFirst()).isInstanceOf(FeignJsonConvertersCustomizer.WriteOnlyJackson2Converter.class);

        int stringIndex = converters.indexOf(converters.stream()
            .filter(StringHttpMessageConverter.class::isInstance).findFirst().orElseThrow());
        assertThat(converters.indexOf(json.get(0))).isGreaterThan(stringIndex);
        assertThat(converters.indexOf(json.get(1))).isEqualTo(converters.indexOf(json.get(0)) + 1);
    }

    @Test
    void stringBodyIsSentAsIsNotAsAQuotedJsonString() {
        String query = "{\"query\":{\"match\":{\"state\":\"draft\"}},\"size\":10}";

        assertThat(encode(query, String.class)).isEqualTo(query);
    }

    @Test
    void explicitNullsAreKeptInRequestBodies() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("cleared", null);
        data.put("kept", "value");

        assertThat(encode(data, Map.class)).isEqualTo("{\"cleared\":null,\"kept\":\"value\"}");
    }

    @Test
    void responsesAreReadWithTheBootMapperNotTheRequestMapper() throws Exception {
        // The request mapper would fail on both the unknown property and LocalDate.
        String json = "{\"name\":\"snapshot\",\"date\":\"2020-01-15\",\"unknownField\":true}";
        Map<String, Collection<String>> headers = Map.of("Content-Type", List.of("application/json"));
        Response response = Response.builder()
            .status(200)
            .reason("OK")
            .headers(headers)
            .request(Request.create(Request.HttpMethod.GET, "/sample", Map.of(), null, StandardCharsets.UTF_8, null))
            .body(json, StandardCharsets.UTF_8)
            .build();
        SpringDecoder decoder = new SpringDecoder(
            holding(feignConverters()).getBeanProvider(FeignHttpMessageConverters.class));

        Object decoded = decoder.decode(response, Sample.class);

        assertThat(decoded).isEqualTo(new Sample("snapshot", LocalDate.of(2020, 1, 15)));
    }
}
