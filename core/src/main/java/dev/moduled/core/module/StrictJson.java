package dev.moduled.core.module;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Small strict JSON reader for the v1 manifest (rejects duplicate keys and malformed UTF-8). */
final class StrictJson {
    private final String input;
    private int at;

    private StrictJson(String input) { this.input = input; }

    static Map<String, Object> parseObject(byte[] bytes) throws ModuleFormatException {
        final String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            throw new ModuleFormatException("module.json is not valid UTF-8", e);
        }
        StrictJson parser = new StrictJson(text);
        Object result = parser.value();
        parser.whitespace();
        if (parser.at != text.length()) throw parser.error("Trailing data");
        if (!(result instanceof Map)) throw parser.error("Top-level JSON value must be an object");
        @SuppressWarnings("unchecked") Map<String, Object> object = (Map<String, Object>) result;
        return object;
    }

    private Object value() throws ModuleFormatException {
        whitespace();
        if (at >= input.length()) throw error("Unexpected end of JSON");
        char c = input.charAt(at);
        if (c == '{') return object();
        if (c == '[') return array();
        if (c == '"') return string();
        if (c == 't') { literal("true"); return Boolean.TRUE; }
        if (c == 'f') { literal("false"); return Boolean.FALSE; }
        if (c == 'n') { literal("null"); return null; }
        if (c == '-' || (c >= '0' && c <= '9')) return number();
        throw error("Unexpected JSON token");
    }

    private Map<String, Object> object() throws ModuleFormatException {
        at++;
        whitespace();
        Map<String, Object> result = new LinkedHashMap<>();
        if (take('}')) return result;
        while (true) {
            whitespace();
            if (at >= input.length() || input.charAt(at) != '"') throw error("Object key must be a string");
            String key = string();
            whitespace();
            require(':');
            Object value = value();
            if (result.containsKey(key)) throw error("Duplicate JSON key: " + key);
            result.put(key, value);
            whitespace();
            if (take('}')) return result;
            require(',');
        }
    }

    private List<Object> array() throws ModuleFormatException {
        at++;
        whitespace();
        List<Object> result = new ArrayList<>();
        if (take(']')) return result;
        while (true) {
            result.add(value());
            whitespace();
            if (take(']')) return result;
            require(',');
        }
    }

    private String string() throws ModuleFormatException {
        require('"');
        StringBuilder result = new StringBuilder();
        while (at < input.length()) {
            char c = input.charAt(at++);
            if (c == '"') return result.toString();
            if (c < 0x20) throw error("Unescaped control character in string");
            if (c != '\\') { result.append(c); continue; }
            if (at >= input.length()) throw error("Incomplete escape");
            char escaped = input.charAt(at++);
            switch (escaped) {
                case '"': case '\\': case '/': result.append(escaped); break;
                case 'b': result.append('\b'); break;
                case 'f': result.append('\f'); break;
                case 'n': result.append('\n'); break;
                case 'r': result.append('\r'); break;
                case 't': result.append('\t'); break;
                case 'u':
                    char unicode = hexChar();
                    if (Character.isHighSurrogate(unicode)) {
                        if (at + 1 >= input.length() || input.charAt(at) != '\\' || input.charAt(at + 1) != 'u') {
                            throw error("Unpaired high surrogate");
                        }
                        at += 2;
                        char low = hexChar();
                        if (!Character.isLowSurrogate(low)) throw error("Unpaired high surrogate");
                        result.append(unicode).append(low);
                    } else if (Character.isLowSurrogate(unicode)) {
                        throw error("Unpaired low surrogate");
                    } else result.append(unicode);
                    break;
                default: throw error("Invalid string escape");
            }
        }
        throw error("Unterminated string");
    }

    private char hexChar() throws ModuleFormatException {
        if (at + 4 > input.length()) throw error("Incomplete Unicode escape");
        int value = 0;
        for (int i = 0; i < 4; i++) {
            int digit = Character.digit(input.charAt(at++), 16);
            if (digit < 0) throw error("Invalid Unicode escape");
            value = (value << 4) | digit;
        }
        return (char) value;
    }

    private Long number() throws ModuleFormatException {
        int start = at;
        if (take('-') && at == input.length()) throw error("Incomplete number");
        if (take('0')) {
            if (at < input.length() && Character.isDigit(input.charAt(at))) throw error("Leading zero in number");
        } else {
            if (at >= input.length() || input.charAt(at) < '1' || input.charAt(at) > '9') throw error("Invalid number");
            while (at < input.length() && Character.isDigit(input.charAt(at))) at++;
        }
        if (at < input.length() && (input.charAt(at) == '.' || input.charAt(at) == 'e' || input.charAt(at) == 'E')) {
            throw error("Only integer JSON numbers are supported in module.json");
        }
        try { return Long.valueOf(input.substring(start, at)); }
        catch (NumberFormatException e) { throw error("Integer is out of range"); }
    }

    private void literal(String literal) throws ModuleFormatException {
        if (!input.regionMatches(at, literal, 0, literal.length())) throw error("Invalid literal");
        at += literal.length();
    }

    private void whitespace() {
        while (at < input.length()) {
            char c = input.charAt(at);
            if (c == ' ' || c == '\t' || c == '\r' || c == '\n') at++;
            else break;
        }
    }

    private boolean take(char expected) {
        if (at < input.length() && input.charAt(at) == expected) { at++; return true; }
        return false;
    }

    private void require(char expected) throws ModuleFormatException {
        if (!take(expected)) throw error("Expected '" + expected + "'");
    }

    private ModuleFormatException error(String message) {
        return new ModuleFormatException(message + " at character " + at);
    }
}
