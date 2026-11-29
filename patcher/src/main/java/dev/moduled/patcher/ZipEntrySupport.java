package dev.moduled.patcher;

import dev.moduled.core.Result;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** ZIP operations used by the APK analyzer and repacker. */
final class ZipEntrySupport {
    // APKs may legitimately expand beyond their compressed file size. Bound both
    // inflation work and metadata retained by analysis/planning independently.
    static final long MAX_APK_UNPACKED_BYTES = 4 * dev.moduled.core.Limits.MAX_APK_FILE_BYTES;
    static final int MAX_APK_ENTRIES = 100_000;
    static final long MAX_ENTRY_NAME_CHARS = 8L * 1024 * 1024;
    private static final long MAX_TOLERANT_BUFFER = 96L * 1024 * 1024;
    private static final int BUFFER_SIZE = 64 * 1024;
    private static final OutputStream DISCARD = new OutputStream() {
        @Override
        public void write(int b) {
        }

        @Override
        public void write(byte[] b, int off, int len) {
        }
    };

    private ZipEntrySupport() {
    }

    static Result<byte[]> read(ZipFile zip, ZipEntry entry, long limit) {
        return read(zip, entry, limit, null);
    }

    static Result<byte[]> read(ZipFile zip, ZipEntry entry, long limit, ExpansionBudget budget) {
        if (!supported(entry)) {
            return unsupported(entry);
        }
        Result<Void> size = checkDeclaredSize(entry, limit);
        if (!size.isOk()) {
            return Result.fail(size.errorCode(), size.errorMessage());
        }
        long budgetSnapshot = budget == null ? 0L : budget.snapshot();
        ByteArrayOutputStream out = new ByteArrayOutputStream(initialCapacity(entry));
        try (InputStream in = zip.getInputStream(entry)) {
            Result<Long> copied = transfer(in, out, entry, limit, budget);
            if (copied.isOk()) {
                return Result.ok(out.toByteArray());
            }
            if (!"APK_ENTRY_UNREADABLE".equals(copied.errorCode())) {
                return Result.fail(copied.errorCode(), copied.errorMessage());
            }
            return recoveredBytes(zip, entry, out, limit, budgetSnapshot, budget, copied);
        } catch (IOException e) {
            Result<byte[]> recovered = recoveredBytes(zip, entry, out, limit, budgetSnapshot,
                    budget, unreadable(entry, e));
            return recovered.isOk() ? recovered : corrupt(zip, entry, e);
        }
    }

    static Result<Void> verify(ZipFile zip, ZipEntry entry, long limit) {
        return verify(zip, entry, limit, null);
    }

    static Result<Void> verify(ZipFile zip, ZipEntry entry, long limit, ExpansionBudget budget) {
        if (!supported(entry)) {
            return unsupported(entry);
        }
        Result<Void> size = checkDeclaredSize(entry, limit);
        if (!size.isOk()) {
            return size;
        }
        long budgetSnapshot = budget == null ? 0L : budget.snapshot();
        try (InputStream in = zip.getInputStream(entry)) {
            Result<Long> copied = transfer(in, DISCARD, entry, limit, budget);
            if (copied.isOk()) {
                return Result.ok(null);
            }
            if (!"APK_ENTRY_UNREADABLE".equals(copied.errorCode())) {
                return Result.fail(copied.errorCode(), copied.errorMessage());
            }
            if (budget != null) {
                budget.rewind(budgetSnapshot);
            }
            Result<Long> recovered = transferRecovered(zip, entry, DISCARD, limit, budget);
            if (recovered != null && recovered.isOk()) {
                return Result.ok(null);
            }
            if (budget != null) {
                budget.rewind(budgetSnapshot);
            }
            return corrupt(zip, entry, null);
        } catch (IOException e) {
            if (budget != null) {
                budget.rewind(budgetSnapshot);
            }
            Result<Long> recovered = transferRecovered(zip, entry, DISCARD, limit, budget);
            if (recovered != null && recovered.isOk()) {
                return Result.ok(null);
            }
            if (budget != null) {
                budget.rewind(budgetSnapshot);
            }
            return corrupt(zip, entry, e);
        }
    }

    static Result<Boolean> containsAscii(ZipFile zip, ZipEntry entry, String needle, long limit) {
        return containsAscii(zip, entry, needle, limit, null);
    }

    static Result<Boolean> containsAscii(ZipFile zip, ZipEntry entry, String needle,
                                         long limit, ExpansionBudget budget) {
        if (!supported(entry)) {
            return unsupported(entry);
        }
        Result<Void> size = checkDeclaredSize(entry, limit);
        if (!size.isOk()) {
            return Result.fail(size.errorCode(), size.errorMessage());
        }
        byte[] pattern = needle.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        if (pattern.length == 0) {
            return Result.ok(true);
        }
        int[] prefix = new int[pattern.length];
        for (int i = 1, matched = 0; i < pattern.length; i++) {
            while (matched > 0 && pattern[i] != pattern[matched]) {
                matched = prefix[matched - 1];
            }
            if (pattern[i] == pattern[matched]) {
                matched++;
            }
            prefix[i] = matched;
        }

        try (InputStream in = zip.getInputStream(entry)) {
            CRC32 crc = new CRC32();
            byte[] buffer = new byte[BUFFER_SIZE];
            long total = 0;
            int matched = 0;
            boolean found = false;
            int read;
            while (true) {
                try {
                    read = in.read(buffer);
                } catch (IOException e) {
                    return unreadable(entry, e);
                }
                if (read == -1) {
                    break;
                }
                if (read == 0) {
                    continue;
                }
                total += read;
                if (total > limit) {
                    return Result.fail("APK_ENTRY_TOO_LARGE",
                            "Запись " + entry.getName() + " больше " + limit + " байт");
                }
                Result<Void> withinBudget = budget == null
                        ? Result.ok(null) : budget.consume(read, entry);
                if (!withinBudget.isOk()) {
                    return Result.fail(withinBudget.errorCode(), withinBudget.errorMessage());
                }
                crc.update(buffer, 0, read);
                for (int i = 0; i < read; i++) {
                    byte value = buffer[i];
                    while (matched > 0 && value != pattern[matched]) {
                        matched = prefix[matched - 1];
                    }
                    if (value == pattern[matched]) {
                        matched++;
                        if (matched == pattern.length) {
                            found = true;
                            matched = prefix[matched - 1];
                        }
                    }
                }
            }
            Result<Void> valid = validateEntry(entry, total, crc.getValue());
            return valid.isOk()
                    ? Result.ok(found)
                    : Result.fail(valid.errorCode(), valid.errorMessage());
        } catch (IOException e) {
            return unreadable(entry, e);
        }
    }

    static Result<Void> copy(ZipFile zip, ZipEntry entry, OutputStream out, long limit) {
        return copy(zip, entry, out, limit, null);
    }

    static Result<Void> copy(ZipFile zip, ZipEntry entry, OutputStream out, long limit,
                             ExpansionBudget budget) {
        if (!supported(entry)) {
            return unsupported(entry);
        }
        Result<Void> size = checkDeclaredSize(entry, limit);
        if (!size.isOk()) {
            return size;
        }
        if (knownTolerant(zip, entry)) {
            // Запись уже помечена как «нестандартно упакованная» на этапе анализа:
            // читаем её в буфер целиком, чтобы в выходной APK не попала половина
            // данных при неудачном восстановлении.
            long declared = entry.getSize();
            if (declared > MAX_TOLERANT_BUFFER) {
                return Result.fail("APK_ENTRY_TOO_LARGE",
                        "Запись " + entry.getName() + " слишком велика для совместимого чтения: "
                                + declared + " байт");
            }
            ByteArrayOutputStream buffer = new ByteArrayOutputStream(initialCapacity(entry));
            Result<Long> recovered = transferRecovered(zip, entry, buffer, limit, budget);
            if (recovered == null || !recovered.isOk()) {
                return corrupt(zip, entry, null);
            }
            try {
                out.write(buffer.toByteArray());
            } catch (IOException e) {
                return Result.fail("REPACK_FAILED",
                        "Не удалось записать запись " + entry.getName() + ": " + e.getMessage());
            }
            return Result.ok(null);
        }
        long budgetSnapshot = budget == null ? 0L : budget.snapshot();
        try (InputStream in = zip.getInputStream(entry)) {
            Result<Long> copied = transfer(in, out, entry, limit, budget);
            if (copied.isOk()) {
                return Result.ok(null);
            }
            // Часть данных уже могла попасть в поток: восстановление здесь
            // недопустимо, честно сообщаем об ошибке.
            if (budget != null) {
                budget.rewind(budgetSnapshot);
            }
            return Result.fail(copied.errorCode(), copied.errorMessage());
        } catch (IOException e) {
            if (budget != null) {
                budget.rewind(budgetSnapshot);
            }
            return unreadable(entry, e);
        }
    }

    static Result<FileMetadata> metadata(File file, long limit) {
        if (file == null || !file.isFile()) {
            return Result.fail("PAYLOAD_MISSING", "Файл полезной нагрузки отсутствует: " + file);
        }
        try (InputStream in = new FileInputStream(file)) {
            CRC32 crc = new CRC32();
            byte[] buffer = new byte[BUFFER_SIZE];
            long total = 0;
            int read;
            while ((read = in.read(buffer)) != -1) {
                if (read == 0) {
                    continue;
                }
                total += read;
                if (total > limit) {
                    return Result.fail("PAYLOAD_TOO_LARGE",
                            "Полезная нагрузка больше " + limit + " байт: " + file);
                }
                crc.update(buffer, 0, read);
            }
            return Result.ok(new FileMetadata(total, crc.getValue()));
        } catch (IOException e) {
            return Result.fail("PAYLOAD_UNREADABLE",
                    "Не удалось прочитать полезную нагрузку " + file + ": " + e.getMessage());
        }
    }

    static Result<Void> copyFile(File file, OutputStream out, FileMetadata expected, long limit) {
        try (InputStream in = new FileInputStream(file)) {
            CRC32 crc = new CRC32();
            byte[] buffer = new byte[BUFFER_SIZE];
            long total = 0;
            int read;
            while (true) {
                try {
                    read = in.read(buffer);
                } catch (IOException e) {
                    return Result.fail("PAYLOAD_UNREADABLE",
                            "Не удалось прочитать полезную нагрузку " + file + ": " + e.getMessage());
                }
                if (read == -1) {
                    break;
                }
                if (read == 0) {
                    continue;
                }
                total += read;
                if (total > limit) {
                    return Result.fail("PAYLOAD_TOO_LARGE",
                            "Полезная нагрузка больше " + limit + " байт: " + file);
                }
                crc.update(buffer, 0, read);
                try {
                    out.write(buffer, 0, read);
                } catch (IOException e) {
                    return Result.fail("REPACK_FAILED",
                            "Не удалось записать полезную нагрузку " + file + ": " + e.getMessage());
                }
            }
            if (total != expected.size || crc.getValue() != expected.crc) {
                return Result.fail("PAYLOAD_CHANGED",
                        "Полезная нагрузка изменилась во время упаковки: " + file);
            }
            return Result.ok(null);
        } catch (IOException e) {
            return Result.fail("PAYLOAD_UNREADABLE",
                    "Не удалось прочитать полезную нагрузку " + file + ": " + e.getMessage());
        }
    }

    static ZipEntry entryForBytes(String name, int method, byte[] bytes) {
        ZipEntry entry = new ZipEntry(name);
        entry.setMethod(method);
        if (method == ZipEntry.STORED) {
            CRC32 crc = new CRC32();
            crc.update(bytes);
            entry.setSize(bytes.length);
            entry.setCompressedSize(bytes.length);
            entry.setCrc(crc.getValue());
        }
        return entry;
    }

    static ZipEntry entryForFile(String name, int method, FileMetadata metadata) {
        ZipEntry entry = new ZipEntry(name);
        entry.setMethod(method);
        if (method == ZipEntry.STORED) {
            entry.setSize(metadata.size);
            entry.setCompressedSize(metadata.size);
            entry.setCrc(metadata.crc);
        }
        return entry;
    }

    /** Copy safe source metadata, but never copy stale size/CRC fields. */
    static ZipEntry copyMetadata(ZipEntry source) {
        ZipEntry target = new ZipEntry(source.getName());
        target.setMethod(source.getMethod());
        if (source.getTime() != -1) {
            target.setTime(source.getTime());
        }
        if (source.getLastModifiedTime() != null) {
            target.setLastModifiedTime(source.getLastModifiedTime());
        }
        if (source.getLastAccessTime() != null) {
            target.setLastAccessTime(source.getLastAccessTime());
        }
        if (source.getCreationTime() != null) {
            target.setCreationTime(source.getCreationTime());
        }
        if (source.getComment() != null) {
            target.setComment(source.getComment());
        }
        if (source.getExtra() != null) {
            target.setExtra(Arrays.copyOf(source.getExtra(), source.getExtra().length));
        }
        return target;
    }

    static ZipEntry sourceEntry(ZipEntry source) {
        ZipEntry target = copyMetadata(source);
        if (source.getMethod() == ZipEntry.STORED) {
            target.setSize(source.getSize());
            target.setCompressedSize(source.getCompressedSize());
            target.setCrc(source.getCrc());
        }
        return target;
    }

    static boolean supported(ZipEntry entry) {
        return entry.getMethod() == ZipEntry.STORED || entry.getMethod() == ZipEntry.DEFLATED;
    }

    private static Result<Void> checkDeclaredSize(ZipEntry entry, long limit) {
        if (entry.getSize() > limit) {
            return Result.fail("APK_ENTRY_TOO_LARGE",
                    "Запись " + entry.getName() + " больше " + limit + " байт");
        }
        return Result.ok(null);
    }

    private static Result<Long> transfer(InputStream in, OutputStream out,
                                         ZipEntry entry, long limit, ExpansionBudget budget) {
        CRC32 crc = new CRC32();
        byte[] buffer = new byte[BUFFER_SIZE];
        long total = 0;
        int read;
        while (true) {
            try {
                read = in.read(buffer);
            } catch (IOException e) {
                Result<Void> error = unreadable(entry, e);
                return Result.fail(error.errorCode(), error.errorMessage());
            }
            if (read == -1) {
                break;
            }
            if (read == 0) {
                continue;
            }
            total += read;
            long declaredSize = entry.getSize();
            if (declaredSize >= 0 && total > declaredSize) {
                // Поток отдал больше, чем объявлено в каталоге: размеры записи
                // недостоверны (типичная поломка «пересобранных» APK). Это не
                // «слишком большая запись», а повод для совместимого чтения.
                return Result.fail("APK_ENTRY_UNREADABLE",
                        details(entry) + ": прочитано " + total
                                + " байт, объявлено " + declaredSize);
            }
            if (total > limit) {
                return Result.fail("APK_ENTRY_TOO_LARGE",
                        "Запись " + entry.getName() + " больше " + limit + " байт");
            }
            Result<Void> withinBudget = budget == null
                    ? Result.ok(null) : budget.consume(read, entry);
            if (!withinBudget.isOk()) {
                return Result.fail(withinBudget.errorCode(), withinBudget.errorMessage());
            }
            crc.update(buffer, 0, read);
            try {
                out.write(buffer, 0, read);
            } catch (IOException e) {
                return Result.fail("REPACK_FAILED",
                        "Не удалось записать запись " + entry.getName() + ": " + e.getMessage());
            }
        }
        Result<Void> valid = validateEntry(entry, total, crc.getValue());
        return valid.isOk()
                ? Result.ok(total)
                : Result.fail(valid.errorCode(), valid.errorMessage());
    }

    private static Result<Void> validateEntry(ZipEntry entry, long total, long crc) {
        if (entry.getSize() >= 0 && entry.getSize() != total) {
            return Result.fail("APK_ENTRY_UNREADABLE",
                    details(entry) + ": объявлен размер " + entry.getSize()
                            + ", фактически прочитано " + total);
        }
        if (entry.getCrc() >= 0 && entry.getCrc() != crc) {
            return Result.fail("APK_ENTRY_UNREADABLE",
                    details(entry) + ": CRC не совпадает (ожидался 0x"
                            + Long.toHexString(entry.getCrc()) + ", получен 0x"
                            + Long.toHexString(crc) + ')');
        }
        return Result.ok(null);
    }

    private static int initialCapacity(ZipEntry entry) {
        long size = entry.getSize();
        return size > 0 && size <= 1024 * 1024 ? (int) size : 0;
    }

    private static <T> Result<T> unsupported(ZipEntry entry) {
        return Result.fail("APK_UNSUPPORTED_COMPRESSION",
                details(entry) + ": неподдерживаемый метод сжатия " + entry.getMethod());
    }

    private static <T> Result<T> unreadable(ZipEntry entry, IOException error) {
        return Result.fail("APK_ENTRY_UNREADABLE", details(entry) + ": " + error.getMessage());
    }

    private static String details(ZipEntry entry) {
        return "Не удалось прочитать запись '" + entry.getName() + "' (method="
                + entry.getMethod() + ", declaredSize=" + entry.getSize()
                + ", compressedSize=" + entry.getCompressedSize() + ')';
    }

    // --- Совместимое чтение «нестандартных» APK -----------------------------
    //
    // Некоторые сборщики и редакторы APK записывают в центральный каталог
    // неверный compressedSize (обычно меньше фактического). ZipFile в этом
    // случае обрывает поток, и пользователь видит «Unexpected end of ZLIB input
    // stream», хотя данные записи целы и CRC сходится. Такие записи читаются по
    // локальному заголовку; повреждённый файл по-прежнему не пройдёт проверку,
    // потому что CRC и размер сверяются с данными.

    private static final java.util.Map<String, java.util.Set<String>> TOLERANT_ENTRIES =
            new java.util.concurrent.ConcurrentHashMap<>();

    private static void markTolerant(ZipFile zip, ZipEntry entry) {
        TOLERANT_ENTRIES
                .computeIfAbsent(zip.getName(), key -> java.util.concurrent.ConcurrentHashMap.newKeySet())
                .add(entry.getName());
    }

    private static boolean knownTolerant(ZipFile zip, ZipEntry entry) {
        java.util.Set<String> names = TOLERANT_ENTRIES.get(zip.getName());
        return names != null && names.contains(entry.getName());
    }

    /** Смещение данных, фактический размер сжатых данных и метод сжатия. */
    private static long[] locate(File file, String wanted) {
        try (java.io.RandomAccessFile raf = new java.io.RandomAccessFile(file, "r")) {
            long length = raf.length();
            long pos = 0;
            byte[] nameBuffer = new byte[4096];
            while (pos + 30 <= length) {
                raf.seek(pos);
                if (readIntLe(raf) != 0x04034b50) {
                    return null;
                }
                raf.seek(pos + 8);
                int method = readShortLe(raf);
                raf.seek(pos + 18);
                long compressed = readIntLe(raf) & 0xffffffffL;
                int nameLength = readShortLe(raf);
                int extraLength = readShortLe(raf);
                long dataStart = pos + 30L + nameLength + extraLength;
                if (nameLength <= 0 || nameLength > nameBuffer.length || dataStart > length
                        || compressed <= 0 || dataStart + compressed > length) {
                    return null;
                }
                raf.seek(pos + 30);
                raf.readFully(nameBuffer, 0, nameLength);
                String name = new String(nameBuffer, 0, nameLength,
                        java.nio.charset.StandardCharsets.UTF_8);
                if (name.equals(wanted)) {
                    return new long[] {dataStart, compressed, method};
                }
                long next = dataStart + compressed;
                long found = -1;
                for (int i = 0; i < 24 && next + 4 <= length; i++, next++) {
                    raf.seek(next);
                    if (readIntLe(raf) == 0x04034b50) {
                        found = next;
                        break;
                    }
                }
                if (found < 0) {
                    return null;
                }
                pos = found;
            }
        } catch (IOException e) {
            return null;
        }
        return null;
    }

    private static int readIntLe(java.io.RandomAccessFile raf) throws IOException {
        int b0 = raf.read();
        int b1 = raf.read();
        int b2 = raf.read();
        int b3 = raf.read();
        if ((b0 | b1 | b2 | b3) < 0) {
            return -1;
        }
        return b0 | (b1 << 8) | (b2 << 16) | (b3 << 24);
    }

    private static int readShortLe(java.io.RandomAccessFile raf) throws IOException {
        int b0 = raf.read();
        int b1 = raf.read();
        if ((b0 | b1) < 0) {
            return -1;
        }
        return b0 | (b1 << 8);
    }

    /** Байтовый диапазон файла: чтение строго внутри записи. */
    private static final class RangeStream extends InputStream {
        private final java.io.RandomAccessFile raf;
        private long remaining;

        RangeStream(File file, long offset, long size) throws IOException {
            raf = new java.io.RandomAccessFile(file, "r");
            raf.seek(offset);
            remaining = size;
        }

        @Override
        public int read() throws IOException {
            if (remaining <= 0) {
                return -1;
            }
            int value = raf.read();
            if (value >= 0) {
                remaining--;
            }
            return value;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            if (remaining <= 0) {
                return -1;
            }
            int read = raf.read(buffer, offset, (int) Math.min(length, remaining));
            if (read > 0) {
                remaining -= read;
            }
            return read;
        }

        @Override
        public void close() throws IOException {
            raf.close();
        }
    }

    /**
     * Пробует прочитать запись в обход центрального каталога: сначала по
     * локальному заголовку, затем последовательным проходом {@link ZipInputStream}
     * (он не доверяет размерам из каталога и доходит до естественного конца
     * deflate-потока). Возвращает {@code null}, если данные действительно
     * повреждены.
     */
    private static Result<Long> transferRecovered(ZipFile zip, ZipEntry entry, OutputStream out,
                                                  long limit, ExpansionBudget budget) {
        File file = new File(zip.getName());
        long[] location = locate(file, entry.getName());
        long budgetSnapshot = budget == null ? 0L : budget.snapshot();
        if (location != null) {
            Result<Long> local = transferByLocalHeader(file, entry, location, out, limit, budget);
            if (local != null && local.isOk()) {
                markTolerant(zip, entry);
                return local;
            }
            if (local != null && "APK_ENTRY_TOO_LARGE".equals(local.errorCode())) {
                return local;
            }
            if (budget != null) {
                budget.rewind(budgetSnapshot);
            }
        }
        Result<Long> sequential = transferSequential(file, entry, out, limit, budget);
        if (sequential != null && sequential.isOk()) {
            markTolerant(zip, entry);
            return sequential;
        }
        if (budget != null) {
            budget.rewind(budgetSnapshot);
        }
        return null;
    }

    private static Result<Long> transferByLocalHeader(File file, ZipEntry entry, long[] location,
                                                      OutputStream out, long limit,
                                                      ExpansionBudget budget) {
        long declared = entry.getSize();
        if (declared > limit) {
            return Result.fail("APK_ENTRY_TOO_LARGE",
                    "Запись " + entry.getName() + " больше " + limit + " байт");
        }
        CRC32 crc = new CRC32();
        byte[] buffer = new byte[BUFFER_SIZE];
        long total = 0;
        try (InputStream raw = new RangeStream(file, location[0], location[1]);
             InputStream in = location[2] == ZipEntry.DEFLATED
                     ? new java.util.zip.InflaterInputStream(raw) : raw) {
            while (true) {
                int read = in.read(buffer);
                if (read == -1) {
                    break;
                }
                if (read == 0) {
                    continue;
                }
                total += read;
                if (declared >= 0 && total > declared) {
                    // Данные не совпадают с объявленным размером: значит, смещение
                    // локального заголовка (или сам размер) определено неверно —
                    // пробуем иначе, а не рапортуем о слишком большой записи.
                    return null;
                }
                if (total > limit) {
                    return Result.fail("APK_ENTRY_TOO_LARGE",
                            "Запись " + entry.getName() + " больше " + limit + " байт");
                }
                Result<Void> withinBudget = budget == null
                        ? Result.ok(null) : budget.consume(read, entry);
                if (!withinBudget.isOk()) {
                    return Result.fail(withinBudget.errorCode(), withinBudget.errorMessage());
                }
                crc.update(buffer, 0, read);
                try {
                    out.write(buffer, 0, read);
                } catch (IOException e) {
                    return Result.fail("REPACK_FAILED",
                            "Не удалось записать запись " + entry.getName() + ": " + e.getMessage());
                }
            }
        } catch (IOException e) {
            return null;
        }
        if (entry.getCrc() >= 0) {
            if (entry.getCrc() != crc.getValue()) {
                return null;
            }
        } else if (declared >= 0 && declared != total) {
            return null;
        }
        return Result.ok(total);
    }

    /**
     * Последовательное чтение записи через {@link ZipInputStream}: размеры из
     * центрального каталога игнорируются, поэтому такой проход спасает APK,
     * пересобранные «редакторами», которые пишут неверный compressedSize.
     */
    private static Result<Long> transferSequential(File file, ZipEntry entry, OutputStream out,
                                                   long limit, ExpansionBudget budget) {
        long declared = entry.getSize();
        if (declared > limit) {
            return Result.fail("APK_ENTRY_TOO_LARGE",
                    "Запись " + entry.getName() + " больше " + limit + " байт");
        }
        CRC32 crc = new CRC32();
        byte[] buffer = new byte[BUFFER_SIZE];
        long total = 0;
        try (java.util.zip.ZipInputStream in = new java.util.zip.ZipInputStream(
                new java.io.BufferedInputStream(new java.io.FileInputStream(file), BUFFER_SIZE))) {
            java.util.zip.ZipEntry current;
            while ((current = in.getNextEntry()) != null) {
                if (!current.getName().equals(entry.getName())) {
                    continue;
                }
                while (true) {
                    int read;
                    try {
                        read = in.read(buffer);
                    } catch (IOException e) {
                        return null;
                    }
                    if (read == -1) {
                        break;
                    }
                    if (read == 0) {
                        continue;
                    }
                    total += read;
                    if (declared >= 0 && total > declared) {
                        return null;
                    }
                    if (total > limit) {
                        return Result.fail("APK_ENTRY_TOO_LARGE",
                                "Запись " + entry.getName() + " больше " + limit + " байт");
                    }
                    Result<Void> withinBudget = budget == null
                            ? Result.ok(null) : budget.consume(read, entry);
                    if (!withinBudget.isOk()) {
                        return Result.fail(withinBudget.errorCode(),
                                withinBudget.errorMessage());
                    }
                    crc.update(buffer, 0, read);
                    try {
                        out.write(buffer, 0, read);
                    } catch (IOException e) {
                        return Result.fail("REPACK_FAILED",
                                "Не удалось записать запись " + entry.getName()
                                        + ": " + e.getMessage());
                    }
                }
                if (entry.getCrc() >= 0) {
                    if (entry.getCrc() != crc.getValue()) {
                        return null;
                    }
                } else if (declared >= 0 && declared != total) {
                    return null;
                }
                return Result.ok(total);
            }
        } catch (IOException e) {
            return null;
        }
        return null;
    }

    private static <T> Result<T> corrupt(ZipFile zip, ZipEntry entry, IOException error) {
        String reason = error == null || error.getMessage() == null
                ? "" : " (" + error.getMessage() + ")";
        // Диагностика для отчёта: совпадают ли размеры в каталоге и в локальном
        // заголовке. Это позволяет отличить «нестандартную упаковку» от
        // реального повреждения файла.
        long[] location = locate(new File(zip.getName()), entry.getName());
        String local = location == null
                ? "локальный заголовок не найден"
                : "локальный заголовок: сжато " + location[1] + " байт";
        return Result.fail("APK_ENTRY_CORRUPT", details(entry)
                + ": запись не читается ни по центральному каталогу, ни последовательным"
                + " проходом — файл повреждён; " + local + ", каталог: сжато "
                + entry.getCompressedSize() + " байт" + reason);
    }

    private static Result<byte[]> recoveredBytes(ZipFile zip, ZipEntry entry,
                                                 ByteArrayOutputStream out, long limit,
                                                 long budgetSnapshot, ExpansionBudget budget,
                                                 Result<?> original) {
        if (budget != null) {
            budget.rewind(budgetSnapshot);
        }
        out.reset();
        Result<Long> recovered = transferRecovered(zip, entry, out, limit, budget);
        if (recovered == null || !recovered.isOk()) {
            if (budget != null) {
                budget.rewind(budgetSnapshot);
            }
            return Result.fail(original.errorCode(), original.errorMessage());
        }
        return Result.ok(out.toByteArray());
    }

    static final class ExpansionBudget {
        private final long limit;
        private long consumed;

        ExpansionBudget(long limit) {
            this.limit = limit;
        }

        long snapshot() {
            return consumed;
        }

        /** Откат после неудачной попытки прочитать запись: бюджет не тратится дважды. */
        void rewind(long value) {
            consumed = Math.max(0, Math.min(consumed, value));
        }

        private Result<Void> consume(long bytes, ZipEntry entry) {
            if (bytes < 0 || consumed > limit - bytes) {
                return Result.fail("APK_TOTAL_UNPACKED_TOO_LARGE",
                        "Распакованный объём APK превышает " + limit
                                + " байт (на записи " + entry.getName() + ')');
            }
            consumed += bytes;
            return Result.ok(null);
        }
    }

    static final class FileMetadata {
        final long size;
        final long crc;

        FileMetadata(long size, long crc) {
            this.size = size;
            this.crc = crc;
        }
    }
}
