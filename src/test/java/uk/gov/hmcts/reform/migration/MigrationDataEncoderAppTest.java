package uk.gov.hmcts.reform.migration;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import uk.gov.hmcts.reform.domain.common.CaseLoaderHearingDetails;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.zip.InflaterOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static uk.gov.hmcts.reform.migration.repository.EncodedStringCaseList.findCases;
import static uk.gov.hmcts.reform.migration.repository.EncodedStringCaseList.mapCaseRefToCaseLoaderHearingDetails;

class MigrationDataEncoderAppTest {

    /**
     * Made by the previous org.json implementation (it is also used in EncodedStringCaseListTest). Decodes to
     * {@code [{"reference":"1729631427870175","adjourned":"No","hearingdate":"2026-04-07","venueid":"1269",
     * "hearingtime":"11:00:00","hearingid":"12332445","status":" readyToList"}]}.
     */
    private static final String ORG_JSON_ENCODED = "eJxFjUsKAjEQRK8ivXag04mJM2cQV+7ERTCtRjCBf"
        + "IRh8O4mIgz0qt6r6vMCiW+cOFwZJhCGRi2FIrM3KMwOtmDdM9YU2DV8jC14sE0+3J0tvUFIekA1oGnozaGy76YgPa5u8a/fupgQ263g70pJS"
        + "vVnudhSc8s2ia2bT/Hgc4HP5QucrzBA";

    private static final String SAME_ROWS_AS_CSV = """
        reference,hearingid,venueid,hearingdate,hearingtime,adjourned,status
        1729631427870175,12332445,1269,2026-04-07,11:00:00,No, readyToList
        """;

    @TempDir
    Path dir;

    private Path csv(String content) throws IOException {
        return Files.writeString(dir.resolve("migration.csv"), content, StandardCharsets.UTF_8);
    }

    /** Decodes exactly as EncodedStringCaseList does, but keeps the rows for comparison. */
    private static List<Map<String, String>> rows(String encoded) throws IOException {
        ByteArrayOutputStream json = new ByteArrayOutputStream();
        try (OutputStream inflater = new InflaterOutputStream(json)) {
            inflater.write(Base64.getDecoder().decode(encoded));
        }
        return new ObjectMapper().readValue(json.toByteArray(), new TypeReference<>() {});
    }

    @Test
    void encodedCsvDecodesToTheCsvRows() throws IOException {
        String encoded = MigrationDataEncoderApp.encode(csv("""
            reference,hearingid
            1000000000000001,111
            1000000000000002,222
            """));

        assertThat(rows(encoded)).containsExactly(
            Map.of("reference", "1000000000000001", "hearingid", "111"),
            Map.of("reference", "1000000000000002", "hearingid", "222"));
        assertThat(findCases(encoded)).extracting("id").containsExactly(1000000000000001L, 1000000000000002L);
    }

    @Test
    void decodesToTheSameRowsAsAStringMadeByTheOrgJsonImplementation() throws IOException {
        String encoded = MigrationDataEncoderApp.encode(csv(SAME_ROWS_AS_CSV));

        // Same rows (key order is not significant: the decoder reads into a Map)
        assertThat(rows(encoded)).isEqualTo(rows(ORG_JSON_ENCODED));
        Map<String, CaseLoaderHearingDetails> details = mapCaseRefToCaseLoaderHearingDetails(encoded);
        assertThat(details).isEqualTo(mapCaseRefToCaseLoaderHearingDetails(ORG_JSON_ENCODED));
        assertThat(details.get("1729631427870175").getVenueId()).isEqualTo("1269");
    }

    @Test
    void nonAsciiAndHtmlLikeValuesRoundTrip() throws IOException {
        // CSV quoting: the value is "Siân Llŷr </b> ""quoted""" (doubled quotes inside a quoted field)
        String encoded = MigrationDataEncoderApp.encode(csv(
            "reference,name\n1000000000000001,\"Siân Llŷr </b> \"\"quoted\"\"\"\n"));

        assertThat(rows(encoded)).containsExactly(
            Map.of("reference", "1000000000000001", "name", "Siân Llŷr </b> \"quoted\""));
    }
}
