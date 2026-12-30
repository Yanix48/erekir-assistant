package erekirassistant.schematics;

import erekirassistant.schematics.SchematicCatalog.RemoteEntry;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SchematicCatalogSecurityTest {

    @Test
    void allowsPublicHttpsUrlsOnly() {
        assertTrue(SchematicCatalog.isAllowedUrl("https://raw.githubusercontent.com/org/repo/main/catalog.json"));
        assertFalse(SchematicCatalog.isAllowedUrl("http://raw.githubusercontent.com/org/repo/main/catalog.json"));
        assertFalse(SchematicCatalog.isAllowedUrl("file:///etc/passwd"));
        assertFalse(SchematicCatalog.isAllowedUrl("https://localhost/catalog.json"));
        assertFalse(SchematicCatalog.isAllowedUrl("https://127.0.0.1/catalog.json"));
        assertFalse(SchematicCatalog.isAllowedUrl("https://192.168.1.10/catalog.json"));
        assertFalse(SchematicCatalog.isAllowedUrl("https://10.0.0.5/catalog.json"));
        assertFalse(SchematicCatalog.isAllowedUrl("https://172.16.0.1/catalog.json"));
        assertFalse(SchematicCatalog.isAllowedUrl("https://169.254.169.254/latest/meta-data/"));
        assertFalse(SchematicCatalog.isAllowedUrl("https://user:pass@example.com/catalog.json"));
        assertFalse(SchematicCatalog.isAllowedUrl("https://example.com/bad url.json"));
        assertFalse(SchematicCatalog.isAllowedUrl(""));
    }

    @Test
    void filtersInvalidEntriesFromCatalog() {
        String json = """
            [
              {"name": "Valid", "category": "Power", "base64": "bXNjaAF4nGNg"},
              {"name": "BadPrefix", "category": "Power", "base64": "SGVsbG8="},
              {"name": "Empty", "category": "Power", "base64": "   "}
            ]
            """;
        List<RemoteEntry> entries = SchematicCatalog.parseCatalog(json);
        assertEquals(1, entries.size());
        assertEquals("Valid", entries.get(0).name());
        assertEquals("bXNjaAF4nGNg", entries.get(0).base64());
    }
}
