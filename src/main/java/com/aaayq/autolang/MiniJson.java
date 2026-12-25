package com.aaayq.autolang;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Small JSON reader/writer for the API protocol and the local config.
 * Uses only the Java standard library.
 */
final class MiniJson {
    private MiniJson() {
    }

    static Object parse(String source) {
        Parser parser = new Parser(source);
        Object value = parser.value(0);
        parser.space();
        if (!parser.end()) {
            throw new IllegalArgumentException(
                    "Unexpected JSON data at " + parser.position);
        }
        return value;
    }

    static String stringify(Object value) {
        StringBuilder out = new StringBuilder();
        write(value, out, 0);
        return out.toString();
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> object(Object value) {
        if (!(value instanceof Map)) {
            throw new IllegalArgumentException("Expected JSON object");
        }
        return (Map<String, Object>) value;
    }

    static String string(Object value, String fallback) {
        return value instanceof String ? (String) value : fallback;
    }

    static boolean bool(Object value, boolean fallback) {
        return value instanceof Boolean
                ? ((Boolean) value).booleanValue() : fallback;
    }

    private static void write(Object value, StringBuilder out, int depth) {
        if (depth > 32) {
            throw new IllegalArgumentException("JSON nesting is too deep");
        }
        if (value == null) {
            out.append("null");
        } else if (value instanceof String) {
            quote((String) value, out);
        } else if (value instanceof Double
                && !Double.isFinite(((Double) value).doubleValue())) {
            throw new IllegalArgumentException("Non-finite JSON number");
        } else if (value instanceof Float
                && !Float.isFinite(((Float) value).floatValue())) {
            throw new IllegalArgumentException("Non-finite JSON number");
        } else if (value instanceof Boolean || value instanceof Number) {
            out.append(value.toString());
        } else if (value instanceof Map) {
            out.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                if (!(entry.getKey() instanceof String)) {
                    throw new IllegalArgumentException(
                            "JSON object keys must be strings");
                }
                if (!first) {
                    out.append(',');
                }
                first = false;
                quote((String) entry.getKey(), out);
                out.append(':');
                write(entry.getValue(), out, depth + 1);
            }
            out.append('}');
        } else if (value instanceof Iterable) {
            out.append('[');
            boolean first = true;
            for (Object item : (Iterable<?>) value) {
                if (!first) {
                    out.append(',');
                }
                first = false;
                write(item, out, depth + 1);
            }
            out.append(']');
        } else {
            throw new IllegalArgumentException(
                    "Unsupported JSON value: " + value.getClass().getName());
        }
    }

    private static void quote(String value, StringBuilder out) {
        out.append('"');
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            switch (ch) {
                case '"':
                    out.append("\\\"");
                    break;
                case '\\':
                    out.append("\\\\");
                    break;
                case '\b':
                    out.append("\\b");
                    break;
                case '\f':
                    out.append("\\f");
                    break;
                case '\n':
                    out.append("\\n");
                    break;
                case '\r':
                    out.append("\\r");
                    break;
                case '\t':
                    out.append("\\t");
                    break;
                default:
                    if (ch < 0x20) {
                        String hex = Integer.toHexString(ch);
                        out.append("\\u");
                        for (int n = hex.length(); n < 4; n++) {
                            out.append('0');
                        }
                        out.append(hex);
                    } else {
                        out.append(ch);
                    }
            }
        }
        out.append('"');
    }

    private static final class Parser {
        private final String source;
        private int position;

        Parser(String source) {
            if (source == null) {
                throw new IllegalArgumentException("JSON input is null");
            }
            this.source = source;
        }

        boolean end() {
            return position >= source.length();
        }

        void space() {
            while (!end()) {
                char ch = source.charAt(position);
                if (ch == ' ' || ch == '\n' || ch == '\r' || ch == '\t') {
                    position++;
                } else {
                    break;
                }
            }
        }

        Object value(int depth) {
            if (depth > 32) {
                fail("JSON nesting is too deep");
            }
            space();
            if (end()) {
                fail("Unexpected end of JSON");
            }

            char ch = source.charAt(position);
            if (ch == '"') {
                return string();
            }
            if (ch == '{') {
                return objectValue(depth + 1);
            }
            if (ch == '[') {
                return arrayValue(depth + 1);
            }
            if (ch == 't') {
                return literal("true", Boolean.TRUE);
            }
            if (ch == 'f') {
                return literal("false", Boolean.FALSE);
            }
            if (ch == 'n') {
                return literal("null", null);
            }
            if (ch == '-' || (ch >= '0' && ch <= '9')) {
                return number();
            }
            fail("Unexpected character");
            return null;
        }

        private Object objectValue(int depth) {
            position++;
            LinkedHashMap<String, Object> map =
                    new LinkedHashMap<String, Object>();
            space();
            if (take('}')) {
                return map;
            }

            while (true) {
                space();
                if (end() || source.charAt(position) != '"') {
                    fail("Expected object key");
                }
                String key = string();
                space();
                expect(':');
                map.put(key, value(depth));
                space();
                if (take('}')) {
                    return map;
                }
                expect(',');
            }
        }

        private Object arrayValue(int depth) {
            position++;
            List<Object> list = new ArrayList<Object>();
            space();
            if (take(']')) {
                return list;
            }

            while (true) {
                list.add(value(depth));
                space();
                if (take(']')) {
                    return list;
                }
                expect(',');
            }
        }

        private String string() {
            expect('"');
            StringBuilder out = new StringBuilder();
            while (!end()) {
                char ch = source.charAt(position++);
                if (ch == '"') {
                    return out.toString();
                }
                if (ch == '\\') {
                    if (end()) {
                        fail("Incomplete string escape");
                    }
                    char escape = source.charAt(position++);
                    switch (escape) {
                        case '"':
                            out.append('"');
                            break;
                        case '\\':
                            out.append('\\');
                            break;
                        case '/':
                            out.append('/');
                            break;
                        case 'b':
                            out.append('\b');
                            break;
                        case 'f':
                            out.append('\f');
                            break;
                        case 'n':
                            out.append('\n');
                            break;
                        case 'r':
                            out.append('\r');
                            break;
                        case 't':
                            out.append('\t');
                            break;
                        case 'u':
                            if (position + 4 > source.length()) {
                                fail("Incomplete unicode escape");
                            }
                            try {
                                out.append((char) Integer.parseInt(
                                        source.substring(position, position + 4), 16));
                            } catch (NumberFormatException error) {
                                fail("Invalid unicode escape");
                            }
                            position += 4;
                            break;
                        default:
                            fail("Invalid string escape");
                    }
                } else {
                    if (ch < 0x20) {
                        fail("Control character in string");
                    }
                    out.append(ch);
                }
            }
            fail("Unterminated string");
            return "";
        }

        private Object number() {
            int start = position;
            take('-');

            if (take('0')) {
                if (!end()) {
                    char next = source.charAt(position);
                    if (next >= '0' && next <= '9') {
                        fail("Leading zero in number");
                    }
                }
            } else {
                digits();
            }

            if (take('.')) {
                digits();
            }
            if (take('e') || take('E')) {
                if (!take('+')) {
                    take('-');
                }
                digits();
            }

            try {
                return new BigDecimal(source.substring(start, position));
            } catch (NumberFormatException error) {
                fail("Invalid number");
                return BigDecimal.ZERO;
            }
        }

        private void digits() {
            int start = position;
            while (!end()) {
                char ch = source.charAt(position);
                if (ch < '0' || ch > '9') {
                    break;
                }
                position++;
            }
            if (start == position) {
                fail("Expected digit");
            }
        }

        private Object literal(String token, Object result) {
            if (!source.startsWith(token, position)) {
                fail("Invalid literal");
            }
            position += token.length();
            return result;
        }

        private boolean take(char expected) {
            if (!end() && source.charAt(position) == expected) {
                position++;
                return true;
            }
            return false;
        }

        private void expect(char expected) {
            if (!take(expected)) {
                fail("Expected '" + expected + "'");
            }
        }

        private void fail(String message) {
            throw new IllegalArgumentException(
                    message + " at " + position);
        }
    }
}
