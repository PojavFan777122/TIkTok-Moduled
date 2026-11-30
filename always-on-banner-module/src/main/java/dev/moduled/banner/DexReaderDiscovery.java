package dev.moduled.banner;

import java.io.File;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Reads DEX metadata only; never loads every host class or relies on obfuscated method names. */
final class DexReaderDiscovery {
    static final int ALL_SHAPES = 127;
    private static final int MAX_DEX_BYTES = 64 * 1024 * 1024;

    private DexReaderDiscovery() {}

    static int readerShape(Class<?> returned, Class<?>[] parameters) {
        StringBuilder signature = new StringBuilder("(");
        for (Class<?> parameter : parameters) signature.append(descriptor(parameter));
        return shape(signature.append(')').append(descriptor(returned)).toString());
    }

    private static String descriptor(Class<?> type) {
        if (type == String.class) return "Ljava/lang/String;";
        if (type == int.class) return "I";
        if (type == boolean.class) return "Z";
        if (type == long.class) return "J";
        if (type == float.class) return "F";
        if (type == double.class) return "D";
        return "?";
    }

    private static int shape(String signature) {
        switch (signature) {
            case "(IILjava/lang/String;Z)I": return 1;
            case "(ILjava/lang/String;ZZ)Z": return 2;
            case "(IJLjava/lang/String;Z)J": return 4;
            case "(ILjava/lang/String;ZF)F": return 8;
            case "(DILjava/lang/String;Z)D": return 16;
            case "(IIILjava/lang/String;Z)I": return 32;
            case "(ILjava/lang/String;)I": return 64;
            default: return 0;
        }
    }

    static Set<String> findInApk(File apk) throws IOException {
        Set<String> names = new LinkedHashSet<>();
        try (ZipFile zip = new ZipFile(apk)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (!entry.getName().matches("classes(?:[0-9]+)?\\.dex")) continue;
                if (entry.getSize() > MAX_DEX_BYTES) {
                    throw new IOException("DEX too large: " + entry.getName());
                }
                try (InputStream stream = zip.getInputStream(entry)) {
                    ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                    byte[] chunk = new byte[8192];
                    int count;
                    while ((count = stream.read(chunk)) != -1) {
                        if (buffer.size() > MAX_DEX_BYTES - count) {
                            throw new IOException("DEX too large: " + entry.getName());
                        }
                        buffer.write(chunk, 0, count);
                    }
                    names.addAll(findInDex(buffer.toByteArray()));
                }
            }
        }
        return names;
    }

    static Set<String> findInDex(byte[] bytes) throws IOException {
        try {
            return new Metadata(bytes).find();
        } catch (IndexOutOfBoundsException | IllegalArgumentException error) {
            throw new IOException("Invalid host DEX metadata", error);
        }
    }

    private static final class Metadata {
        final ByteBuffer dex;
        final int stringCount;
        final int stringsOffset;
        final int typeCount;
        final int typesOffset;
        final int protoCount;
        final int protosOffset;
        final int methodCount;
        final int methodsOffset;
        final int classCount;
        final int classesOffset;
        final String[] types;

        Metadata(byte[] bytes) {
            if (bytes.length < 112 || bytes.length > MAX_DEX_BYTES
                    || bytes[0] != 'd' || bytes[1] != 'e' || bytes[2] != 'x'
                    || bytes[3] != '\n' || bytes[7] != 0) {
                throw new IllegalArgumentException("Not a standard DEX");
            }
            dex = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
            if (dex.getInt(32) != bytes.length || dex.getInt(36) != 112
                    || dex.getInt(40) != 0x12345678) {
                throw new IllegalArgumentException("Unsupported DEX header");
            }
            stringCount = dex.getInt(56);
            stringsOffset = dex.getInt(60);
            typeCount = dex.getInt(64);
            typesOffset = dex.getInt(68);
            protoCount = dex.getInt(72);
            protosOffset = dex.getInt(76);
            methodCount = dex.getInt(88);
            methodsOffset = dex.getInt(92);
            classCount = dex.getInt(96);
            classesOffset = dex.getInt(100);
            table(stringsOffset, stringCount, 4);
            table(typesOffset, typeCount, 4);
            table(protosOffset, protoCount, 12);
            table(methodsOffset, methodCount, 8);
            table(classesOffset, classCount, 32);
            types = new String[typeCount];
        }

        void table(int offset, int count, int width) {
            if (offset < 0 || count < 0 || (long) offset + (long) count * width > dex.limit()) {
                throw new IllegalArgumentException("DEX table out of bounds");
            }
        }

        String type(int index) {
            if (types[index] != null) return types[index];
            int stringIndex = dex.getInt(typesOffset + 4 * index);
            if (stringIndex < 0 || stringIndex >= stringCount) {
                throw new IllegalArgumentException("Bad DEX string index");
            }
            int at = dex.getInt(stringsOffset + 4 * stringIndex);
            int lengthBytes = 0;
            while ((dex.get(at++) & 128) != 0) {
                if (++lengthBytes >= 5) throw new IllegalArgumentException("Bad DEX string length");
            }
            int start = at;
            while (dex.get(at) != 0) at++;
            types[index] = new String(dex.array(), start, at - start, StandardCharsets.UTF_8);
            return types[index];
        }

        Set<String> find() {
            boolean[] defined = new boolean[typeCount];
            for (int i = 0; i < classCount; i++) defined[dex.getInt(classesOffset + i * 32)] = true;
            int[] shapes = new int[protoCount];
            int[] singletonReturns = new int[protoCount];
            java.util.Arrays.fill(singletonReturns, -1);
            for (int i = 0; i < protoCount; i++) {
                int base = protosOffset + 12 * i;
                int returned = dex.getInt(base + 4);
                int parameters = dex.getInt(base + 8);
                int count = parameters == 0 ? 0 : dex.getInt(parameters);
                if (count == 0) singletonReturns[i] = returned;
                if (count != 2 && count != 4 && count != 5) continue;
                table(parameters + 4, count, 2);
                StringBuilder signature = new StringBuilder("(");
                for (int j = 0; j < count; j++) {
                    signature.append(type(Short.toUnsignedInt(dex.getShort(parameters + 4 + 2 * j))));
                }
                shapes[i] = shape(signature.append(')').append(type(returned)).toString());
            }
            int[] masks = new int[typeCount];
            boolean[] singleton = new boolean[typeCount];
            for (int i = 0; i < methodCount; i++) {
                int base = methodsOffset + 8 * i;
                int owner = Short.toUnsignedInt(dex.getShort(base));
                int proto = Short.toUnsignedInt(dex.getShort(base + 2));
                if (!defined[owner]) continue;
                masks[owner] |= shapes[proto];
                singleton[owner] |= singletonReturns[proto] == owner;
            }
            Set<String> found = new LinkedHashSet<>();
            for (int i = 0; i < typeCount; i++) {
                if (masks[i] != ALL_SHAPES || !singleton[i]) continue;
                String name = type(i);
                if (!name.startsWith("L") || !name.endsWith(";")) continue;
                found.add(name.substring(1, name.length() - 1).replace('/', '.'));
            }
            return found;
        }
    }
}
