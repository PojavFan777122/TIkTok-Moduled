package dev.moduled.patcher;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import dev.moduled.core.Result;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class ZipEntrySupportTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void validatesDeflatedEntryAndStreamsCopy() throws Exception {
        byte[] expected = "deflated payload".getBytes(StandardCharsets.UTF_8);
        File zipFile = createZip("deflated.txt", ZipEntry.DEFLATED, expected);

        try (ZipFile zip = new ZipFile(zipFile)) {
            ZipEntry entry = zip.getEntry("deflated.txt");
            Result<Void> verified = ZipEntrySupport.verify(zip, entry, 1024);
            assertTrue(verified.errorMessage(), verified.isOk());
            ByteArrayOutputStream copiedBytes = new ByteArrayOutputStream();
            Result<Void> copied = ZipEntrySupport.copy(zip, entry, copiedBytes, 1024);
            assertTrue(copied.errorMessage(), copied.isOk());
            assertArrayEquals(expected, copiedBytes.toByteArray());
        }
    }

    @Test
    public void validatesStoredEntry() throws Exception {
        byte[] expected = new byte[] {0, 1, 2, 3, 4, 5};
        File zipFile = createZip("stored.bin", ZipEntry.STORED, expected);

        try (ZipFile zip = new ZipFile(zipFile)) {
            ZipEntry entry = zip.getEntry("stored.bin");
            Result<byte[]> read = ZipEntrySupport.read(zip, entry, expected.length);
            assertTrue(read.errorMessage(), read.isOk());
            assertArrayEquals(expected, read.value());
        }
    }

    @Test
    public void diagnosesTruncatedEntryWithEntryName() throws Exception {
        byte[] content = new byte[32 * 1024];
        for (int i = 0; i < content.length; i++) {
            content[i] = (byte) (i * 31 + 7);
        }
        File valid = createZip("truncated-entry.bin", ZipEntry.DEFLATED, content);
        File truncated = folder.newFile("truncated.zip");
        Files.write(truncated.toPath(), truncateCompressedData(Files.readAllBytes(valid.toPath())));

        try (ZipFile zip = new ZipFile(truncated)) {
            ZipEntry entry = zip.getEntry("truncated-entry.bin");
            Result<Void> result = ZipEntrySupport.verify(zip, entry, content.length + 1L);
            assertFalse(result.isOk());
            // После попыток восстановления (локальный заголовок + последовательный
            // проход) ошибка становится явной: файл действительно повреждён.
            assertTrue(result.errorCode(),
                    "APK_ENTRY_CORRUPT".equals(result.errorCode())
                            || "APK_ENTRY_UNREADABLE".equals(result.errorCode()));
            assertTrue(result.errorMessage(), result.errorMessage().contains("truncated-entry.bin"));
        }
    }

    @Test
    public void recoversEntryWhenCentralDirectoryCompressedSizeIsShort() throws Exception {
        byte[] content = patterned(48 * 1024);
        File zipFile = createZip("native.so", "native.zip", ZipEntry.DEFLATED, content);
        shortCentralDirectoryCompressedSize(zipFile, 2);

        try (ZipFile zip = new ZipFile(zipFile)) {
            ZipEntry entry = zip.getEntry("native.so");
            // ZipFile обрывает поток на объявленном размере, поэтому нужен обход.
            Result<Void> verified = ZipEntrySupport.verify(zip, entry, content.length + 1L);
            assertTrue(verified.errorMessage(), verified.isOk());
            Result<byte[]> read = ZipEntrySupport.read(zip, entry, content.length + 1L);
            assertTrue(read.errorMessage(), read.isOk());
            assertArrayEquals(content, read.value());

            ByteArrayOutputStream copiedBytes = new ByteArrayOutputStream();
            Result<Void> copied = ZipEntrySupport.copy(zip, entry, copiedBytes,
                    content.length + 1L);
            assertTrue(copied.errorMessage(), copied.isOk());
            assertArrayEquals(content, copiedBytes.toByteArray());
        }
    }

    @Test
    public void recoversEntryWhenLocalHeaderSizeIsShortToo() throws Exception {
        byte[] content = patterned(40 * 1024);
        File zipFile = createZip("lib/arm64-v8a/libfdk.so", "libfdk.zip", ZipEntry.DEFLATED, content);
        shortCentralDirectoryCompressedSize(zipFile, 3);
        shortLocalHeaderCompressedSize(zipFile, 3);

        try (ZipFile zip = new ZipFile(zipFile)) {
            ZipEntry entry = zip.getEntry("lib/arm64-v8a/libfdk.so");
            Result<byte[]> read = ZipEntrySupport.read(zip, entry, content.length + 1L);
            assertTrue(read.errorMessage(), read.isOk());
            assertArrayEquals(content, read.value());
        }
    }

    private byte[] patterned(int size) {
        byte[] content = new byte[size];
        for (int i = 0; i < size; i++) {
            content[i] = (byte) (i * 17 + 3);
        }
        return content;
    }

    /** Уменьшает compressedSize записи в центральном каталоге, данные не меняются. */
    private void shortCentralDirectoryCompressedSize(File archive, int delta) throws IOException {
        byte[] data = Files.readAllBytes(archive.toPath());
        int eocd = lastSignature(data, 0x06054b50);
        int centralOffset = littleEndianInt(data, eocd + 16);
        int current = littleEndianInt(data, centralOffset + 20);
        putLittleEndianInt(data, centralOffset + 20, Math.max(1, current - delta));
        Files.write(archive.toPath(), data);
    }

    /** Уменьшает compressedSize в локальном заголовке первой записи. */
    private void shortLocalHeaderCompressedSize(File archive, int delta) throws IOException {
        byte[] data = Files.readAllBytes(archive.toPath());
        int current = littleEndianInt(data, 18);
        putLittleEndianInt(data, 18, Math.max(1, current - delta));
        Files.write(archive.toPath(), data);
    }

    @Test
    public void expansionBudgetStopsAggregateInflation() throws Exception {
        byte[] first = new byte[8];
        byte[] second = new byte[8];
        File zipFile = folder.newFile("budget.zip");
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(zipFile))) {
            addStored(out, "first.bin", first);
            addStored(out, "second.bin", second);
        }

        ZipEntrySupport.ExpansionBudget budget = new ZipEntrySupport.ExpansionBudget(10);
        try (ZipFile zip = new ZipFile(zipFile)) {
            Result<Void> firstResult = ZipEntrySupport.verify(zip, zip.getEntry("first.bin"),
                    1024, budget);
            assertTrue(firstResult.errorMessage(), firstResult.isOk());
            Result<Void> secondResult = ZipEntrySupport.verify(zip, zip.getEntry("second.bin"),
                    1024, budget);
            assertFalse(secondResult.isOk());
            assertEquals("APK_TOTAL_UNPACKED_TOO_LARGE", secondResult.errorCode());
            assertTrue(secondResult.errorMessage(), secondResult.errorMessage().contains("second.bin"));
        }
    }

    @Test
    public void destinationFailureIsNotReportedAsInputFailure() throws Exception {
        byte[] content = "copy me".getBytes(StandardCharsets.UTF_8);
        File zipFile = createZip("copy.txt", ZipEntry.DEFLATED, content);
        try (ZipFile zip = new ZipFile(zipFile)) {
            OutputStream failing = new OutputStream() {
                @Override
                public void write(int b) throws IOException {
                    throw new IOException("destination full");
                }
            };
            Result<Void> result = ZipEntrySupport.copy(zip, zip.getEntry("copy.txt"),
                    failing, 1024);
            assertFalse(result.isOk());
            assertEquals("REPACK_FAILED", result.errorCode());
            assertFalse(result.errorMessage().contains("не удалось прочитать"));
        }
    }

    private File createZip(String name, int method, byte[] content) throws Exception {
        return createZip(name, name + ".zip", method, content);
    }

    private File createZip(String entryName, String fileName, int method, byte[] content)
            throws Exception {
        File file = folder.newFile(fileName);
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(file))) {
            if (method == ZipEntry.STORED) {
                addStored(out, entryName, content);
            } else {
                ZipEntry entry = new ZipEntry(entryName);
                entry.setMethod(method);
                out.putNextEntry(entry);
                out.write(content);
                out.closeEntry();
            }
        }
        return file;
    }

    private void addStored(ZipOutputStream out, String name, byte[] content) throws Exception {
        ZipEntry entry = new ZipEntry(name);
        entry.setMethod(ZipEntry.STORED);
        entry.setSize(content.length);
        entry.setCompressedSize(content.length);
        CRC32 crc = new CRC32();
        crc.update(content);
        entry.setCrc(crc.getValue());
        out.putNextEntry(entry);
        out.write(content);
        out.closeEntry();
    }

    private byte[] truncateCompressedData(byte[] archive) {
        int eocd = lastSignature(archive, 0x06054b50);
        int centralOffset = littleEndianInt(archive, eocd + 16);
        int centralCompressedSize = littleEndianInt(archive, centralOffset + 20);
        int nameLength = littleEndianShort(archive, 26);
        int extraLength = littleEndianShort(archive, 28);
        int dataStart = 30 + nameLength + extraLength;
        int removeAt = dataStart + Math.max(1, centralCompressedSize / 2);
        byte[] result = new byte[archive.length - 1];
        System.arraycopy(archive, 0, result, 0, removeAt);
        System.arraycopy(archive, removeAt + 1, result, removeAt, archive.length - removeAt - 1);
        putLittleEndianInt(result, eocd - 1 + 16, centralOffset - 1);
        return result;
    }

    private int lastSignature(byte[] data, int signature) {
        for (int i = data.length - 22; i >= 0; i--) {
            if (littleEndianInt(data, i) == signature) {
                return i;
            }
        }
        throw new AssertionError("EOCD not found");
    }

    private int littleEndianShort(byte[] data, int offset) {
        return (data[offset] & 0xff) | ((data[offset + 1] & 0xff) << 8);
    }

    private int littleEndianInt(byte[] data, int offset) {
        return (data[offset] & 0xff) | ((data[offset + 1] & 0xff) << 8)
                | ((data[offset + 2] & 0xff) << 16) | ((data[offset + 3] & 0xff) << 24);
    }

    private void putLittleEndianInt(byte[] data, int offset, int value) {
        data[offset] = (byte) value;
        data[offset + 1] = (byte) (value >>> 8);
        data[offset + 2] = (byte) (value >>> 16);
        data[offset + 3] = (byte) (value >>> 24);
    }
}
