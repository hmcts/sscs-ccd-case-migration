package uk.gov.hmcts.reform.migration.golden;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.stubbing.ServeEvent;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.wiremock.spring.ConfigureWireMock;
import org.wiremock.spring.EnableWireMock;
import org.wiremock.spring.InjectWireMock;
import uk.gov.hmcts.reform.migration.service.DataMigrationService;
import uk.gov.hmcts.reform.sscs.service.AirLookupService;
import uk.gov.hmcts.reform.sscs.service.RegionalProcessingCenterService;
import uk.gov.hmcts.reform.sscs.service.VenueDataLoader;

import java.io.IOException;
import java.io.InputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;
import static uk.gov.hmcts.reform.migration.golden.GoldenFiles.assertMatchesGolden;
import static uk.gov.hmcts.reform.migration.golden.GoldenFiles.canonical;
import static uk.gov.hmcts.reform.migration.golden.GoldenFiles.readTree;

/**
 * Phase 0 golden-payload baseline for the only scheduled migration, {@code OldDraftAppealsArchiveService}.
 *
 * <p>The whole app starts with only {@code migration.autoArchiveOldDrafts.enabled=true}, and every downstream
 * (CCD data store, IDAM, S2S, ref data, HMC) is one local WireMock server loaded from
 * {@code src/test/resources/wiremock/old-draft-archive}. {@link NoRealEnvironmentGuard} stops the context
 * before the runner starts if any URL is not local. No real environment is ever called.
 *
 * <p>{@code CaseMigrationRunner} runs the migration while the context starts, so all requests have been
 * made by the time the test methods run. That is why the stubs are file based and WireMock reset is off.
 *
 * <p>Fixture: the search returns 4 cases; only 1000000000000001 and 1000000000000004 are drafts created
 * more than 6 months ago. 1000000000000002 is a draft created in 2999, 1000000000000003 is not a draft.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Import(NoRealEnvironmentGuard.class)
@TestPropertySource(locations = "classpath:golden-tests/old-draft-archive.properties")
@EnableWireMock(@ConfigureWireMock(
    name = "downstream",
    filesUnderClasspath = "wiremock/old-draft-archive",
    resetWireMockServer = false,
    baseUrlProperties = {
        "core_case_data.api.url",
        "idam.api.url",
        "idam.oidc.url",
        "idam.s2s-auth.url",
        "location_ref.api.url",
        "judicial-ref.api.url",
        "caseworker-ref.api.url",
        "common-ref.api.url",
        "hmc.url"
    }))
class OldDraftArchiveGoldenPayloadTest {

    static final String EVENT_ID = "adminSendToDraftArchived";
    static final String EVENT_TEXT = "Auto archive draft appeals over 6 months old";
    static final List<String> ARCHIVED = List.of("1000000000000001", "1000000000000004");
    static final String CASE_PATH = "/caseworkers/golden-user-id/jurisdictions/SSCS/case-types/Benefit/cases/";
    static final List<String> CAPTURED_HEADERS = List.of("Authorization", "ServiceAuthorization", "Content-Type");

    @InjectWireMock("downstream")
    WireMockServer wireMock;

    @Autowired
    ApplicationContext context;

    @Autowired
    ObjectMapper springObjectMapper;

    @Test
    void onlyTheArchiveMigrationIsEnabled() {
        assertThat(context.getBeansOfType(DataMigrationService.class).keySet())
            .containsExactly("oldDraftAppealsArchiveService");
    }

    @Test
    void everyRequestMatchedAStub() {
        assertThat(wireMock.findAllUnmatchedRequests()).isEmpty();
    }

    @Test
    void searchesOnceThenPagesWithSearchAfterTheLastCaseId() {
        List<LoggedRequest> searches = requests(r -> r.getUrl().startsWith("/searchCases"));

        assertThat(searches).hasSize(2);
        assertThat(searches).allSatisfy(r -> assertThat(r.getUrl()).isEqualTo("/searchCases?ctid=Benefit"));
        JsonNode initial = searchQuery(searches.get(0));
        JsonNode next = searchQuery(searches.get(1));
        assertThat(initial.has("search_after")).isFalse();
        assertThat(initial.get("size").asInt()).isEqualTo(10);
        assertThat(next.get("search_after").get(0).asLong()).isEqualTo(1000000000000004L);
    }

    @Test
    void startsAndSubmitsTheArchiveEventOnlyForOldDrafts() {
        List<String> started = requests(r -> r.getUrl().endsWith("/event-triggers/" + EVENT_ID + "/token"))
            .stream().map(r -> caseIdOf(r.getUrl())).sorted().toList();
        List<String> submitted = requests(r -> r.getUrl().contains("/events?"))
            .stream().map(r -> caseIdOf(r.getUrl())).sorted().toList();

        assertThat(started).isEqualTo(ARCHIVED);
        assertThat(submitted).isEqualTo(ARCHIVED);
    }

    @Test
    void submitSendsTheStartEventDataBackUnchangedIncludingExplicitNulls() {
        for (String caseId : ARCHIVED) {
            LoggedRequest submit = first(r -> r.getUrl().startsWith(CASE_PATH + caseId + "/events?"));
            assertThat(submit.getUrl()).endsWith("?ignore-warning=true");

            JsonNode body = readTree(submit.getBodyAsString());
            assertThat(body.at("/event/id").asText()).isEqualTo(EVENT_ID);
            assertThat(body.at("/event/summary").asText()).isEqualTo(EVENT_TEXT);
            assertThat(body.at("/event/description").asText()).isEqualTo(EVENT_TEXT);
            assertThat(body.get("event_token").asText()).isEqualTo("event-token-" + caseId);

            // JsonNode equality is deep and distinguishes an explicit null from a missing key.
            JsonNode startEventData = fixture("start-event-" + caseId + ".json").at("/case_details/case_data");
            assertThat(body.get("data")).isEqualTo(startEventData);
        }
    }

    @Test
    void ccdIdamAndS2sRequestsMatchGolden() {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("ccdRequests", requests(r -> isCcd(r.getUrl())).stream()
            .map(OldDraftArchiveGoldenPayloadTest::describe)
            .sorted(Comparator.comparing(GoldenFiles::canonical))
            .toList());
        // IDAM and S2S call counts depend on token caching across the 10 worker threads, so only the
        // shape of the first request is part of the baseline.
        snapshot.put("idamTokenRequest", describe(first(r -> r.getUrl().equals("/o/token"))));
        snapshot.put("idamUserInfoRequest", describe(first(r -> r.getUrl().equals("/o/userinfo"))));
        snapshot.put("s2sLeaseRequest", describe(first(r -> r.getUrl().equals("/lease"))));

        assertMatchesGolden("old-draft-archive/requests.json", canonical(snapshot));
    }

    @Test
    void springObjectMapperMatchesGolden() {
        // The Boot-managed mapper decodes every CCD response (ccd-client's JacksonDecoder) and is changed
        // to NON_NULL by HttpMessageConverterConfiguration.
        assertMatchesGolden("jackson/spring-object-mapper.json", canonical(MapperFingerprint.of(springObjectMapper)));
    }

    @Test
    void referenceDataIsLoadedAtStartup() {
        // Loaded by javax.annotation.PostConstruct today; Spring Framework 7 ignores javax, so these would be
        // silently empty after the upgrade unless switched to jakarta.annotation.PostConstruct.
        assertThat(context.getBean(RegionalProcessingCenterService.class).getRegionalProcessingCenterMap())
            .isNotEmpty();
        assertThat(context.getBean(VenueDataLoader.class).getVenueDetailsMap()).isNotEmpty();
        assertThat(context.getBean(AirLookupService.class).getLookupRegionalCentreByPostcode()).isNotEmpty();
    }

    // ---- helpers ------------------------------------------------------------------------------------

    private List<LoggedRequest> requests(Predicate<LoggedRequest> filter) {
        return wireMock.getAllServeEvents().stream()
            .map(ServeEvent::getRequest)
            .filter(filter)
            .sorted(Comparator.comparing(LoggedRequest::getLoggedDate)
                        .thenComparing(r -> r.getBodyAsString().length()))
            .toList();
    }

    private LoggedRequest first(Predicate<LoggedRequest> filter) {
        List<LoggedRequest> matches = requests(filter);
        assertThat(matches).as("expected at least one matching request").isNotEmpty();
        return matches.get(0);
    }

    private static boolean isCcd(String url) {
        return url.startsWith("/searchCases") || url.startsWith("/caseworkers/");
    }

    private static String caseIdOf(String url) {
        String rest = url.substring(CASE_PATH.length());
        return rest.substring(0, rest.indexOf('/'));
    }

    private static JsonNode searchQuery(LoggedRequest search) {
        @SuppressWarnings("unchecked")
        Map<String, Object> body = (Map<String, Object>) describe(search).get("body");
        return GoldenFiles.mapper().valueToTree(body.get("json"));
    }

    private static JsonNode fixture(String file) {
        String path = "/wiremock/old-draft-archive/__files/" + file;
        try (InputStream in = OldDraftArchiveGoldenPayloadTest.class.getResourceAsStream(path)) {
            assertThat(in).as(path).isNotNull();
            return GoldenFiles.mapper().readTree(in);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Method, URL, the headers that carry meaning, and the body in a form that ignores whitespace and key order. */
    static Map<String, Object> describe(LoggedRequest request) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("method", request.getMethod().getName());
        d.put("url", request.getUrl());
        Map<String, String> headers = new TreeMap<>();
        for (String name : CAPTURED_HEADERS) {
            if (request.containsHeader(name)) {
                headers.put(name, request.getHeader(name));
            }
        }
        d.put("headers", headers);
        String body = request.getBodyAsString();
        if (body != null && !body.isEmpty()) {
            d.put("body", describeBody(request.getUrl(), request.getHeader("Content-Type"), body));
        }
        return d;
    }

    private static Map<String, Object> describeBody(String url, String contentType, String body) {
        Map<String, Object> b = new LinkedHashMap<>();
        if (contentType != null && contentType.startsWith("application/x-www-form-urlencoded")) {
            Map<String, String> form = new TreeMap<>();
            for (String pair : body.split("&")) {
                String[] kv = pair.split("=", 2);
                form.put(URLDecoder.decode(kv[0], StandardCharsets.UTF_8),
                         kv.length > 1 ? URLDecoder.decode(kv[1], StandardCharsets.UTF_8) : "");
            }
            b.put("encoding", "form");
            b.put("form", form);
            return b;
        }
        JsonNode json;
        try {
            json = GoldenFiles.mapper().readTree(body);
        } catch (IOException e) {
            b.put("encoding", "text");
            b.put("text", body);
            return b;
        }
        if (json.isTextual()) {
            // A JSON document sent as a quoted JSON string: recorded explicitly so a change either way shows up.
            b.put("encoding", "json-string-literal");
            json = readTree(json.asText());
        } else {
            b.put("encoding", "json");
        }
        if (url.equals("/lease") && json instanceof ObjectNode lease && lease.has("oneTimePassword")) {
            assertThat(lease.get("oneTimePassword").asText()).matches("\\d{6}");
            lease.put("oneTimePassword", "<6-digit TOTP>");
        }
        b.put("json", json);
        return b;
    }
}
