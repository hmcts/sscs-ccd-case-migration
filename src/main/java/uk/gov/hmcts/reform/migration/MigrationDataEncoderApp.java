package uk.gov.hmcts.reform.migration;

import com.fasterxml.jackson.databind.MappingIterator;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.csv.CsvMapper;
import com.fasterxml.jackson.dataformat.csv.CsvSchema;
import lombok.extern.slf4j.Slf4j;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.zip.DeflaterOutputStream;

/**
 * Turns {@value #MIGRATION_FILE} into the encoded data string a migration reads (via {@code EncodedStringCaseList}).
 *
 * <p>Format: the CSV rows as a JSON array of objects (column name to value), deflated, then Base64 encoded.
 */
@Slf4j
public class MigrationDataEncoderApp {

    public static final String MIGRATION_FILE = "testMigrationSourceFile.csv";
    public static final String ENCODED_STR_FILE = "ENCODED_" + MIGRATION_FILE.replace(".csv", ".txt");
    public static final String ENCODED_STR_DIR = "encodedStringOutput";

    private static final ObjectMapper JSON = new ObjectMapper();

    private MigrationDataEncoderApp() {
    }

    public static void main(String[] args) {
        try {
            log.info("Parsing migration file ({}) to generate encoded string of migration data json", MIGRATION_FILE);
            String encodedMigrationData = encode(Paths.get(MIGRATION_FILE));

            Path dir = Files.createDirectories(Paths.get(ENCODED_STR_DIR));
            Path path = dir.resolve(LocalDate.now().toString().replace("-", "")
                .concat("_" + ENCODED_STR_FILE));
            Files.write(path, encodedMigrationData.getBytes(StandardCharsets.US_ASCII));

            log.info("Generated encoded string and saved it under {}", path);

        } catch (IOException e) {
            log.error("There was a problem encoding the migration data, migration file ({}), encoded string file ({})",
                MIGRATION_FILE, ENCODED_STR_FILE);
            throw new RuntimeException(e);
        }
    }

    /**
     * Reads {@code csv} (first line is the header) and returns its encoded data string.
     */
    public static String encode(Path csv) throws IOException {
        CsvSchema bootstrap = CsvSchema.emptySchema().withHeader();
        try (MappingIterator<Map<String, String>> mappingIterator =
                 new CsvMapper().readerFor(Map.class).with(bootstrap).readValues(csv.toFile())) {
            List<Map<String, String>> migrationData = mappingIterator.readAll();
            log.info("encoding data for {} cases", migrationData.size());
            // UTF-8 JSON bytes; EncodedStringCaseList reads them back with a plain ObjectMapper
            return compressAndB64Encode(JSON.writeValueAsBytes(migrationData));
        }
    }

    private static String compressAndB64Encode(byte[] json) throws IOException {
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        try (DeflaterOutputStream deflaterOutputStream = new DeflaterOutputStream(outputStream)) {
            deflaterOutputStream.write(json);
        }
        return Base64.getEncoder().encodeToString(outputStream.toByteArray());
    }
}
