package dev.moduled.manager.ui;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.junit.Test;

public class DocumentCopySupportTest {

    @Test
    public void copiesDocumentWhenProviderSizeMatches() throws Exception {
        byte[] source = "complete APK stream".getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        long copied = DocumentCopySupport.copy(
                new ByteArrayInputStream(source), out, source.length, 1024);

        assertEquals(source.length, copied);
        assertArrayEquals(source, out.toByteArray());
    }

    @Test
    public void rejectsProviderStreamThatEndsEarly() throws Exception {
        byte[] source = "truncated".getBytes(StandardCharsets.UTF_8);
        try {
            DocumentCopySupport.copy(new ByteArrayInputStream(source),
                    new ByteArrayOutputStream(), source.length + 1L, 1024);
            fail("Expected a truncated stream to be rejected");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("завершилось раньше"));
        }
    }

    @Test
    public void rejectsProviderStreamLargerThanAdvertisedSize() throws Exception {
        byte[] source = "too long".getBytes(StandardCharsets.UTF_8);
        try {
            DocumentCopySupport.copy(new ByteArrayInputStream(source),
                    new ByteArrayOutputStream(), 1, 1024);
            fail("Expected provider size mismatch to be rejected");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("больше данных"));
        }
    }

    @Test
    public void rejectsStreamAboveLimitAndEmptyInput() throws Exception {
        try {
            DocumentCopySupport.copy(new ByteArrayInputStream(new byte[9]),
                    new ByteArrayOutputStream(), -1, 8);
            fail("Expected oversized input to be rejected");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("превышает"));
        }
        try {
            DocumentCopySupport.copy(new ByteArrayInputStream(new byte[0]),
                    new ByteArrayOutputStream(), 0, 8);
            fail("Expected empty input to be rejected");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("пуст"));
        }
    }
}
