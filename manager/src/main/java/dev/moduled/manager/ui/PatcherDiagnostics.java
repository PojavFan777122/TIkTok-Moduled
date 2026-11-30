package dev.moduled.manager.ui;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Patcher-only diagnostics; neither passwords nor private keys leave the signing flow. */
final class PatcherDiagnostics {

    private PatcherDiagnostics() {
    }

    static String stageKey(String stage) {
        return stage.replaceAll("[0-9/]", "").trim();
    }

    static String redactSensitiveDetail(String detail) {
        if (detail == null) {
            return "";
        }
        StringBuilder safe = new StringBuilder(detail.length());
        boolean privateKey = false;
        for (String line : detail.split("\\r?\\n", -1)) {
            String lower = line.toLowerCase(Locale.ROOT);
            if (lower.contains("-----begin") && lower.contains("private key")) {
                privateKey = true;
                safe.append("[private key hidden]\n");
                continue;
            }
            if (privateKey) {
                if (lower.contains("-----end") && lower.contains("private key")) {
                    privateKey = false;
                }
                continue;
            }
            if (lower.contains("fingerprint") || lower.contains("alias")
                    || lower.contains("certificate") || lower.contains("sha-256")
                    || lower.contains("sha256") || lower.contains("signature")
                    || lower.contains("подпись") || lower.contains("private key")
                    || lower.contains("password") || lower.contains("passwd")
                    || lower.contains("passphrase") || lower.contains("secret")
                    || lower.contains("пароль")) {
                safe.append("[sensitive signing detail hidden]\n");
            } else {
                safe.append(line).append('\n');
            }
        }
        return safe.toString().trim();
    }

    /** Both line and character limits apply, including to a single multiline error. */
    static final class BoundedLog {
        private final int maxLines;
        private final int maxCharacters;
        private final ArrayDeque<String> lines = new ArrayDeque<>();
        private int characters;

        BoundedLog() {
            this(4000, 512 * 1024);
        }

        BoundedLog(int maxLines, int maxCharacters) {
            if (maxLines < 1 || maxCharacters < 2) {
                throw new IllegalArgumentException("Log limits must be positive");
            }
            this.maxLines = maxLines;
            this.maxCharacters = maxCharacters;
        }

        void append(String timestamp, String message) {
            if (message == null || message.isEmpty()) {
                return;
            }
            for (String line : message.replace("\r\n", "\n").replace('\r', '\n')
                    .split("\n", -1)) {
                String entry = timestamp + "  " + line;
                if (entry.length() >= maxCharacters) {
                    entry = entry.substring(0, maxCharacters - 2) + "…";
                }
                lines.addLast(entry);
                characters += entry.length() + 1;
                while (lines.size() > maxLines || characters > maxCharacters) {
                    characters -= lines.removeFirst().length() + 1;
                }
            }
        }

        List<String> snapshot() {
            return Collections.unmodifiableList(new ArrayList<>(lines));
        }

        void clear() {
            lines.clear();
            characters = 0;
        }
    }
}
