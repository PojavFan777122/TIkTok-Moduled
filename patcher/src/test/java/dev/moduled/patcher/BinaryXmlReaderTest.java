package dev.moduled.patcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import dev.moduled.core.Result;
import dev.moduled.patcher.xml.BinaryXmlReader;
import dev.moduled.patcher.xml.XmlDocument;
import org.junit.Test;

public class BinaryXmlReaderTest {

    @Test
    public void readsLongUtf16StringPoolLength() {
        String applicationName = "A".repeat(507);
        byte[] manifest = TestAxml.manifestUtf16("com.example.host", 1, "1.0",
                applicationName, "com.example.host.provider",
                "com.example.host.MainActivity", 28, 35);

        Result<XmlDocument> parsed = BinaryXmlReader.parse(manifest);

        assertTrue(parsed.errorMessage(), parsed.isOk());
        assertEquals(applicationName,
                parsed.value().root.firstChild("application").stringAttribute("name"));
    }

    @Test
    public void manifestEditorPreservesUtf16StringPool() {
        byte[] manifest = TestAxml.manifestUtf16("com.example.host", 1, "1.0",
                "A".repeat(507), "com.example.host.provider",
                "com.example.host.MainActivity", 28, 35);

        Result<ManifestEditor.EditResult> edited = ManifestEditor.apply(manifest,
                ManifestEditor.RUNTIME_APPLICATION, ManifestEditor.SAFE_MODE_ACTIVITY);

        assertTrue(edited.errorMessage(), edited.isOk());
        Result<XmlDocument> parsed = BinaryXmlReader.parse(edited.value().manifestBytes);
        assertTrue(parsed.errorMessage(), parsed.isOk());
        assertEquals(ManifestEditor.RUNTIME_APPLICATION,
                parsed.value().root.firstChild("application").stringAttribute("name"));
    }
}
