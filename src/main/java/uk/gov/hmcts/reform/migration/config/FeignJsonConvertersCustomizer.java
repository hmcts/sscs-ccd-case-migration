package uk.gov.hmcts.reform.migration.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.cloud.openfeign.support.HttpMessageConverterCustomizer;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;

import java.lang.reflect.Type;
import java.util.List;
import java.util.ListIterator;

/**
 * Makes Feign (OpenFeign 5, Boot 4) read and write JSON exactly as it did on Boot 3.
 *
 * <p>On Boot 3 the app had a {@code @Primary} encoder whose only JSON converter used a plain Jackson 2 mapper with
 * {@code Include.ALWAYS}, sitting after {@code StringHttpMessageConverter}. Decoding used the Boot
 * {@code ObjectMapper}. OpenFeign 5 shares one converter list between encoder and decoder, and on Boot 4 it can
 * contain an unconfigured Jackson 3 converter and the app's converter bean in front of the String converter.
 *
 * <p>This customizer removes every JSON converter and puts two Jackson 2 converters where the last one was, after
 * the String converter:
 * <ol>
 *   <li>a write-only converter with the encoder mapper: request bodies keep explicit nulls, which four migrations
 *       rely on to clear CCD fields;</li>
 *   <li>a converter with the Boot {@code ObjectMapper} for responses (unknown properties ignored, java.time).</li>
 * </ol>
 * String bodies, such as the Elasticsearch query sent to {@code /searchCases}, are still written as-is by the
 * String converter, not as a quoted JSON string.
 */
@SuppressWarnings("removal") // MappingJackson2HttpMessageConverter: Jackson 2 is kept
public class FeignJsonConvertersCustomizer implements HttpMessageConverterCustomizer {

    private final HttpMessageConverter<?> requestWriter;
    private final HttpMessageConverter<?> responseReader;

    public FeignJsonConvertersCustomizer(ObjectMapper requestMapper, ObjectMapper responseMapper) {
        this.requestWriter = new WriteOnlyJackson2Converter(requestMapper);
        this.responseReader = new MappingJackson2HttpMessageConverter(responseMapper);
    }

    @Override
    public void accept(List<HttpMessageConverter<?>> converters) {
        int slot = converters.size();
        for (ListIterator<HttpMessageConverter<?>> it = converters.listIterator(); it.hasNext(); ) {
            int index = it.nextIndex();
            if (isJsonConverter(it.next())) {
                it.remove();
                slot = index;
            }
        }
        converters.addAll(Math.min(slot, converters.size()), List.of(requestWriter, responseReader));
    }

    /**
     * True for converters that declare {@code application/json} itself (Jackson 2 or 3), not wildcards.
     */
    static boolean isJsonConverter(HttpMessageConverter<?> converter) {
        return converter.getSupportedMediaTypes().stream()
            .anyMatch(MediaType.APPLICATION_JSON::equalsTypeAndSubtype);
    }

    /** Never used for responses, so decoding always goes to the Boot-configured mapper. */
    static final class WriteOnlyJackson2Converter extends MappingJackson2HttpMessageConverter {

        WriteOnlyJackson2Converter(ObjectMapper objectMapper) {
            super(objectMapper);
        }

        @Override
        public boolean canRead(Class<?> clazz, MediaType mediaType) {
            return false;
        }

        @Override
        public boolean canRead(Type type, Class<?> contextClass, MediaType mediaType) {
            return false;
        }
    }
}
