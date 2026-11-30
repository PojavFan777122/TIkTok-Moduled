package dev.moduled.patcher.xml;

import dev.moduled.core.Result;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Читатель бинарного XML Android (AXML), в котором хранится
 * {@code AndroidManifest.xml} внутри APK (ТЗ §7.2 PAT-01).
 *
 * <p>Поддерживаются: string pool (UTF-8 и UTF-16), карта ресурсов, пространства
 * имён, элементы с атрибутами всех стандартных типов. Файл читается по границам
 * chunks с проверкой размеров: повреждённый или обрезанный manifest отклоняется
 * понятной причиной, а не интерпретируется частично.</p>
 */
public final class BinaryXmlReader {

    private static final int CHUNK_XML = 0x0003;
    private static final int CHUNK_STRING_POOL = 0x0001;
    private static final int CHUNK_RESOURCE_MAP = 0x0180;
    private static final int CHUNK_START_NAMESPACE = 0x0100;
    private static final int CHUNK_END_NAMESPACE = 0x0101;
    private static final int CHUNK_START_ELEMENT = 0x0102;
    private static final int CHUNK_END_ELEMENT = 0x0103;
    private static final int CHUNK_CDATA = 0x0104;

    private static final int FLAG_UTF8 = 1 << 8;
    private static final int MAX_CHUNKS = 100_000;

    private BinaryXmlReader() {
    }

    public static Result<XmlDocument> parse(byte[] data) {
        if (data == null || data.length < 8) {
            return Result.fail("AXML_TOO_SMALL", "Binary XML is smaller than the minimum header");
        }
        ByteBuffer buffer = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        int fileType = buffer.getShort(0) & 0xFFFF;
        int fileSize = buffer.getInt(4);
        if (fileType != CHUNK_XML) {
            return Result.fail("AXML_BAD_TYPE",
                    "Not an Android binary XML file (type=0x" + Integer.toHexString(fileType) + ')');
        }
        if (fileSize > data.length) {
            return Result.fail("AXML_TRUNCATED",
                    "Declared size " + fileSize + " exceeds actual size " + data.length);
        }

        List<String> strings = new ArrayList<>();
        List<XmlElement> stack = new ArrayList<>();
        XmlElement root = null;
        XmlDocument document = null;
        int position = 8;
        int chunks = 0;

        while (position + 8 <= fileSize) {
            if (++chunks > MAX_CHUNKS) {
                    return Result.fail("AXML_TOO_MANY_CHUNKS", "Too many chunks in binary XML");
            }
            int type = buffer.getShort(position) & 0xFFFF;
            int headerSize = buffer.getShort(position + 2) & 0xFFFF;
            long chunkSize = buffer.getInt(position + 4) & 0xFFFFFFFFL;
            if (chunkSize < headerSize || headerSize < 8) {
                return Result.fail("AXML_BAD_CHUNK",
                        "Invalid chunk sizes: header=" + headerSize + " size=" + chunkSize);
            }
            if (position + chunkSize > fileSize) {
                return Result.fail("AXML_TRUNCATED",
                        "Chunk type 0x" + Integer.toHexString(type) + " extends beyond the file");
            }
            switch (type) {
                case CHUNK_STRING_POOL:
                    Result<List<String>> parsedPool = parseStringPool(buffer, position, (int) chunkSize);
                    if (!parsedPool.isOk()) {
                        return Result.fail(parsedPool.errorCode(), parsedPool.errorMessage());
                    }
                    strings = parsedPool.value();
                    break;
                case CHUNK_RESOURCE_MAP:
                    // Карта ресурсов не нужна для анализа: имена атрибутов берутся из string pool.
                    break;
                case CHUNK_START_NAMESPACE: {
                    if (headerSize + 8 > chunkSize) {
                        return Result.fail("AXML_BAD_NAMESPACE", "Truncated namespace chunk");
                    }
                    int prefixIndex = buffer.getInt(position + headerSize);
                    int uriIndex = buffer.getInt(position + headerSize + 4);
                    if (document == null) {
                        document = new XmlDocument(null);
                    }
                    document.namespaces.add(new String[] {
                            stringAt(strings, prefixIndex), stringAt(strings, uriIndex)});
                    break;
                }
                case CHUNK_END_NAMESPACE:
                    break;
                case CHUNK_START_ELEMENT: {
                    Result<XmlElement> parsedElement =
                            parseElement(buffer, position, headerSize, strings);
                    if (!parsedElement.isOk()) {
                        return Result.fail(parsedElement.errorCode(), parsedElement.errorMessage());
                    }
                    XmlElement element = parsedElement.value();
                    if (stack.isEmpty()) {
                        root = element;
                        document = new XmlDocument(root);
                    } else {
                        XmlElement parent = stack.get(stack.size() - 1);
                        element.parent = parent;
                        parent.children.add(element);
                    }
                    stack.add(element);
                    break;
                }
                case CHUNK_END_ELEMENT:
                    if (stack.isEmpty()) {
                        return Result.fail("AXML_UNBALANCED", "EndElement without an open element");
                    }
                    stack.remove(stack.size() - 1);
                    break;
                case CHUNK_CDATA:
                    break;
                default:
                    // Неизвестный chunk пропускается по его размеру: формат расширяем.
                    break;
            }
            position += (int) chunkSize;
        }

        if (root == null) {
            return Result.fail("AXML_NO_ROOT", "Binary XML has no root element");
        }
        if (!stack.isEmpty()) {
            return Result.fail("AXML_UNBALANCED",
                    "Unclosed elements: " + stack.size() + " (damaged manifest)");
        }
        return Result.ok(document != null ? document : new XmlDocument(root));
    }

    private static Result<XmlElement> parseElement(ByteBuffer buffer, int chunkStart,
                                                   int headerSize, List<String> strings) {
        // Заголовок элемента: type, headerSize, size, lineNumber, comment,
        // затем ns, name, attributeStart, attributeSize, attributeCount, ...
        if (headerSize < 16) {
            return Result.fail("AXML_BAD_ELEMENT", "Element header is smaller than 16 bytes");
        }
        int nameIndex = buffer.getInt(chunkStart + headerSize + 4);
        int attributeStart = buffer.getShort(chunkStart + headerSize + 8) & 0xFFFF;
        int attributeSize = buffer.getShort(chunkStart + headerSize + 10) & 0xFFFF;
        int attributeCount = buffer.getShort(chunkStart + headerSize + 12) & 0xFFFF;
        String name = stringAt(strings, nameIndex);
        if (name == null || name.isEmpty()) {
            return Result.fail("AXML_BAD_ELEMENT", "Element name missing from string pool");
        }
        if (attributeSize != 0 && attributeSize != 20) {
            return Result.fail("AXML_BAD_ELEMENT",
                    "Unexpected attribute size: " + attributeSize + " (expected 20)");
        }
        Map<String, XmlValue> attributes = new LinkedHashMap<>();
        int attributesOffset = chunkStart + headerSize + attributeStart;
        int effectiveAttributeSize = attributeSize != 0 ? attributeSize : 20;
        for (int i = 0; i < attributeCount; i++) {
            int offset = attributesOffset + i * effectiveAttributeSize;
            if (offset + 20 > buffer.limit()) {
                return Result.fail("AXML_TRUNCATED", "Attribute " + i + " extends beyond the file");
            }
            int attrNameIndex = buffer.getInt(offset + 4);
            int rawValueIndex = buffer.getInt(offset + 8);
            int dataType = buffer.get(offset + 15) & 0xFF;
            long data = buffer.getInt(offset + 16) & 0xFFFFFFFFL;
            String attrName = stringAt(strings, attrNameIndex);
            if (attrName == null || attrName.isEmpty()) {
                attrName = stringAt(strings, rawValueIndex);
            }
            if (attrName == null || attrName.isEmpty()) {
                attrName = "attribute_" + i;
            }
            XmlValue value;
            switch (dataType) {
                case XmlValue.TYPE_STRING:
                    value = XmlValue.string(stringAt(strings, (int) data));
                    break;
                case XmlValue.TYPE_INT_BOOLEAN:
                    value = XmlValue.bool(data != 0);
                    break;
                case XmlValue.TYPE_INT_DEC:
                case XmlValue.TYPE_INT_HEX:
                case XmlValue.TYPE_REFERENCE:
                    value = new XmlValue(dataType, null, data);
                    break;
                default:
                    value = new XmlValue(dataType, stringAt(strings, (int) data), data);
                    break;
            }
            attributes.put(attrName, value);
        }
        return Result.ok(new XmlElement(name, attributes));
    }

    private static Result<List<String>> parseStringPool(ByteBuffer buffer, int chunkStart,
                                                        int chunkSize) {
        if (chunkSize < 28) {
            return Result.fail("AXML_BAD_STRING_POOL", "String pool is smaller than 28 bytes");
        }
        int stringCount = buffer.getInt(chunkStart + 8);
        int flags = buffer.getInt(chunkStart + 16);
        int stringsStart = buffer.getInt(chunkStart + 20);
        if (stringCount < 0 || stringCount > MAX_CHUNKS) {
            return Result.fail("AXML_BAD_STRING_POOL",
                    "Invalid string count in pool: " + stringCount);
        }
        if (stringsStart < 28 || stringsStart > chunkSize) {
            return Result.fail("AXML_BAD_STRING_POOL",
                    "String data offset outside chunk: " + stringsStart);
        }
        boolean utf8 = (flags & FLAG_UTF8) != 0;
        List<String> strings = new ArrayList<>(stringCount);
        int dataStart = chunkStart + stringsStart;
        for (int i = 0; i < stringCount; i++) {
            int offsetPosition = chunkStart + 28 + i * 4;
            if (offsetPosition + 4 > buffer.limit()) {
            return Result.fail("AXML_TRUNCATED", "Truncated string pool offsets");
            }
            int offset = buffer.getInt(offsetPosition);
            int absolute = dataStart + offset;
            if (absolute < dataStart || absolute > chunkStart + chunkSize) {
                return Result.fail("AXML_BAD_STRING_POOL",
                        "String " + i + " offset outside pool: " + offset);
            }
            Result<String> parsed = utf8
                    ? readUtf8String(buffer, absolute, chunkStart + chunkSize)
                    : readUtf16String(buffer, absolute, chunkStart + chunkSize);
            if (!parsed.isOk()) {
                return Result.fail(parsed.errorCode(), parsed.errorMessage());
            }
            strings.add(parsed.value());
        }
        return Result.ok(strings);
    }

    private static Result<String> readUtf8String(ByteBuffer buffer, int position, int limit) {
        int cursor = position;
        // Два поля длины: число символов и число байтов, каждое 1 или 2 байта.
        cursor = skipLengthField(buffer, cursor, limit);
        if (cursor < 0) {
            return Result.fail("AXML_TRUNCATED", "Truncated UTF-8 string length");
        }
        LengthField byteLength = readLengthField(buffer, cursor, limit);
        if (byteLength.value < 0) {
            return Result.fail("AXML_TRUNCATED", "Truncated UTF-8 string byte length");
        }
        cursor = byteLength.consumed;
        if (cursor + byteLength.value > limit) {
            return Result.fail("AXML_TRUNCATED", "UTF-8 string extends beyond pool");
        }
        byte[] bytes = new byte[byteLength.value];
        for (int i = 0; i < byteLength.value; i++) {
            bytes[i] = buffer.get(cursor + i);
        }
        return Result.ok(new String(bytes, StandardCharsets.UTF_8));
    }

    private static Result<String> readUtf16String(ByteBuffer buffer, int position, int limit) {
        // UTF-16 string-pool lengths are 16-bit units, unlike UTF-8 lengths
        // which use one/two bytes. For long strings the high bit means that a
        // second 16-bit word follows. Treating the first byte as a UTF-8 field
        // turns e.g. 0x01fb (507) into 31489 and rejects valid manifests.
        LengthField length = readUtf16LengthField(buffer, position, limit);
        if (length.value < 0) {
            return Result.fail("AXML_TRUNCATED", "Truncated UTF-16 string length");
        }
        int charCount = length.value;
        int cursor = length.consumed;
        if ((long) cursor + (long) charCount * 2 > limit) {
            return Result.fail("AXML_TRUNCATED", "UTF-16 string extends beyond pool");
        }
        char[] chars = new char[charCount];
        for (int i = 0; i < charCount; i++) {
            chars[i] = buffer.getChar(cursor + i * 2);
        }
        return Result.ok(new String(chars));
    }

    private static LengthField readUtf16LengthField(ByteBuffer buffer, int position, int limit) {
        if (position + 2 > limit) {
            return new LengthField(-1, position);
        }
        int first = buffer.getShort(position) & 0xFFFF;
        if ((first & 0x8000) == 0) {
            return new LengthField(first, position + 2);
        }
        if (position + 4 > limit) {
            return new LengthField(-1, position);
        }
        int second = buffer.getShort(position + 2) & 0xFFFF;
        int value = ((first & 0x7FFF) << 16) | second;
        return new LengthField(value, position + 4);
    }

    private static final class LengthField {
        final int value;
        final int consumed;

        LengthField(int value, int consumed) {
            this.value = value;
            this.consumed = consumed;
        }
    }

    private static LengthField readLengthField(ByteBuffer buffer, int position, int limit) {
        if (position >= limit) {
            return new LengthField(-1, position);
        }
        int first = buffer.get(position) & 0xFF;
        if ((first & 0x80) == 0) {
            return new LengthField(first, position + 1);
        }
        if (position + 1 >= limit) {
            return new LengthField(-1, position);
        }
        int second = buffer.get(position + 1) & 0xFF;
        return new LengthField(((first & 0x7F) << 8) | second, position + 2);
    }

    private static int skipLengthField(ByteBuffer buffer, int position, int limit) {
        LengthField field = readLengthField(buffer, position, limit);
        return field.value < 0 ? -1 : field.consumed;
    }

    private static String stringAt(List<String> strings, int index) {
        if (index < 0 || index >= strings.size()) {
            return null;
        }
        return strings.get(index);
    }
}
