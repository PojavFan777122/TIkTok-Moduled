package dev.moduled.manager.ui;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** Bounded document-stream copying with optional provider-size verification. */
final class DocumentCopySupport {

    private static final int BUFFER_SIZE = 64 * 1024;

    private DocumentCopySupport() {
    }

    /**
     * Copies the stream, rejecting empty, oversized, or prematurely ended documents.
     * An expected size below zero means the provider did not supply one.
     */
    static long copy(InputStream in, OutputStream out, long expectedSize, long maxBytes)
            throws IOException {
        if (maxBytes < 0 || expectedSize > maxBytes) {
            throw new IOException("Файл больше допустимого размера " + maxBytes + " байт");
        }
        byte[] buffer = new byte[BUFFER_SIZE];
        long copied = 0;
        int read;
        while ((read = in.read(buffer)) != -1) {
            if (read == 0) {
                continue;
            }
            if (copied > maxBytes - read) {
                throw new IOException("Файл превышает допустимый размер "
                        + maxBytes + " байт");
            }
            copied += read;
            if (expectedSize >= 0 && copied > expectedSize) {
                throw new IOException("Источник передал больше данных, чем сообщил: ожидалось "
                        + expectedSize + ", получено не менее " + copied + " байт");
            }
            out.write(buffer, 0, read);
        }
        if (copied == 0) {
            throw new IOException("Выбранный файл пуст");
        }
        if (expectedSize >= 0 && copied != expectedSize) {
            throw new IOException("Копирование файла завершилось раньше времени: ожидалось "
                    + expectedSize + " байт, получено " + copied);
        }
        return copied;
    }
}
