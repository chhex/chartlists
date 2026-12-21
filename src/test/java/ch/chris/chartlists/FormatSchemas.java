package ch.chris.chartlists;

import com.fasterxml.jackson.databind.JsonNode;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** The documented JSON formats in docs/formats – tests check that what the app reads and writes matches them. */
public final class FormatSchemas {

    public static final String INPUT_1 = "chartlists.input-1.schema.json";

    private FormatSchemas() {
    }

    /** Validation messages; empty = valid. */
    public static List<String> validate(String schemaFile, JsonNode document) {
        try (InputStream in = Files.newInputStream(Path.of("docs", "formats", schemaFile))) {
            JsonSchema schema = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(in);
            return schema.validate(document).stream().map(ValidationMessage::getMessage).sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
