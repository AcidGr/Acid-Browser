package com.acid.browser;

import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * Pure streaming RFC 8259 top-level JSON header reader for Acid Agent session files.
 *
 * <p>Exits immediately once {@code id}, {@code title}, {@code updatedAt}, and {@code uiItemCount}
 * are obtained without allocating DOM objects for {@code uiItems} bodies or reading
 * {@code apiMessages}. Falls back to counting {@code uiItems} array elements for older files
 * lacking {@code uiItemCount}.
 */
final class SessionMetaScanner {

    private static final String TAG = "SessionMetaScanner";

    private SessionMetaScanner() {}

    static AcidSessionStore.SessionMeta readFromFile(File f) {
        if (f == null || !f.exists() || !f.isFile()) return null;
        String name = f.getName();
        String fallbackId = name.endsWith(".json") ? name.substring(0, name.length() - 5) : name;
        long fallbackUpdated = f.lastModified();

        BufferedReader reader = null;
        try {
            reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8),
                4096
            );
            JsonHeaderScanner scanner = new JsonHeaderScanner(reader);
            return scanner.readMeta(fallbackId, fallbackUpdated);
        } catch (Exception e) {
            Log.w(TAG, "Skipping unreadable session file: " + name, e);
            return null;
        } finally {
            AcidIo.closeQuietly(reader);
        }
    }

    private static final class JsonHeaderScanner {
        private final BufferedReader mReader;
        private int mPushback = -2; // -2 = empty, -1 = EOF, >=0 = char

        JsonHeaderScanner(BufferedReader reader) {
            mReader = reader;
        }

        private int read() throws IOException {
            if (mPushback != -2) {
                int c = mPushback;
                mPushback = -2;
                return c;
            }
            return mReader.read();
        }

        private int peek() throws IOException {
            if (mPushback == -2) {
                mPushback = mReader.read();
            }
            return mPushback;
        }

        private int nextNonWs() throws IOException {
            int c;
            while ((c = read()) != -1) {
                if (c != ' ' && c != '\t' && c != '\r' && c != '\n') {
                    return c;
                }
            }
            return -1;
        }

        private String readString() throws IOException {
            StringBuilder sb = new StringBuilder();
            int c;
            while ((c = read()) != -1) {
                if (c == '"') {
                    return sb.toString();
                }
                if (c == '\\') {
                    int esc = read();
                    if (esc == -1) return null;
                    switch (esc) {
                        case '"': sb.append('"'); break;
                        case '\\': sb.append('\\'); break;
                        case '/': sb.append('/'); break;
                        case 'b': sb.append('\b'); break;
                        case 'f': sb.append('\f'); break;
                        case 'n': sb.append('\n'); break;
                        case 'r': sb.append('\r'); break;
                        case 't': sb.append('\t'); break;
                        case 'u': {
                            int code = 0;
                            for (int i = 0; i < 4; i++) {
                                int h = read();
                                int digit = Character.digit(h, 16);
                                if (digit < 0) return null;
                                code = (code << 4) | digit;
                            }
                            sb.append((char) code);
                            break;
                        }
                        default:
                            return null;
                    }
                } else {
                    sb.append((char) c);
                }
            }
            return null;
        }

        private boolean skipString() throws IOException {
            int c;
            while ((c = read()) != -1) {
                if (c == '"') return true;
                if (c == '\\') {
                    int esc = read();
                    if (esc == -1) return false;
                }
            }
            return false;
        }

        private String readNumberToken() throws IOException {
            StringBuilder sb = new StringBuilder(24);
            while (true) {
                int c = peek();
                if (c == -1) break;
                if ((c >= '0' && c <= '9') || c == '-' || c == '+' || c == '.' || c == 'e' || c == 'E') {
                    sb.append((char) read());
                } else {
                    break;
                }
            }
            return sb.toString();
        }

        private boolean expectLiteral(String lit) throws IOException {
            for (int i = 1; i < lit.length(); i++) {
                if (read() != lit.charAt(i)) return false;
            }
            return true;
        }

        private boolean skipContainer(char open, char close) throws IOException {
            int depth = 1;
            int c;
            while ((c = read()) != -1) {
                if (c == '"') {
                    if (!skipString()) return false;
                } else if (c == open) {
                    depth++;
                } else if (c == close) {
                    depth--;
                    if (depth == 0) return true;
                }
            }
            return false;
        }

        private boolean skipValue() throws IOException {
            int c = nextNonWs();
            if (c == -1) return false;
            if (c == '"') return skipString();
            if (c == '{') return skipContainer('{', '}');
            if (c == '[') return skipContainer('[', ']');
            if (c == 't') return expectLiteral("true");
            if (c == 'f') return expectLiteral("false");
            if (c == 'n') return expectLiteral("null");
            if ((c >= '0' && c <= '9') || c == '-') {
                readNumberToken();
                return true;
            }
            return false;
        }

        private int countArrayElements() throws IOException {
            int c = nextNonWs();
            if (c == -1) return -1;
            if (c == ']') return 0;

            int count = 1;
            int braceDepth = 0;
            int bracketDepth = 0;
            while (true) {
                if (c == '"') {
                    if (!skipString()) return -1;
                } else if (c == '{') {
                    braceDepth++;
                } else if (c == '}') {
                    braceDepth--;
                    if (braceDepth < 0) return -1;
                } else if (c == '[') {
                    bracketDepth++;
                } else if (c == ']') {
                    if (braceDepth == 0 && bracketDepth == 0) {
                        return count;
                    }
                    bracketDepth--;
                    if (bracketDepth < 0) return -1;
                } else if (c == ',' && braceDepth == 0 && bracketDepth == 0) {
                    count++;
                }
                c = read();
                if (c == -1) return -1;
            }
        }

        private static long parseLongToken(String tok, long fallback) {
            if (tok == null || tok.isEmpty()) return fallback;
            try {
                if (tok.indexOf('.') >= 0 || tok.indexOf('e') >= 0 || tok.indexOf('E') >= 0) {
                    return (long) Double.parseDouble(tok);
                }
                return Long.parseLong(tok);
            } catch (NumberFormatException e) {
                return fallback;
            }
        }

        AcidSessionStore.SessionMeta readMeta(String fallbackId, long fallbackUpdated) throws IOException {
            int first = nextNonWs();
            if (first != '{') return null;

            String id = fallbackId;
            String title = "新对话";
            long updatedAt = fallbackUpdated;
            int uiItemCount = 0;
            boolean hasId = false;
            boolean hasTitle = false;
            boolean hasUpdatedAt = false;
            boolean hasUiItemCount = false;

            int next = nextNonWs();
            if (next == '}') {
                return new AcidSessionStore.SessionMeta(id, title, updatedAt, 0);
            }

            while (true) {
                if (next != '"') return null;
                String key = readString();
                if (key == null) return null;

                if (nextNonWs() != ':') return null;

                if ("id".equals(key)) {
                    int vc = nextNonWs();
                    if (vc == '"') {
                        String val = readString();
                        if (val == null) return null;
                        if (!val.isEmpty()) id = val;
                        hasId = true;
                    } else if (vc == 'n' && expectLiteral("null")) {
                        hasId = true;
                    } else {
                        return null;
                    }
                } else if ("title".equals(key)) {
                    int vc = nextNonWs();
                    if (vc == '"') {
                        String val = readString();
                        if (val == null) return null;
                        title = val;
                        hasTitle = true;
                    } else if (vc == 'n' && expectLiteral("null")) {
                        title = "新对话";
                        hasTitle = true;
                    } else {
                        return null;
                    }
                } else if ("updatedAt".equals(key)) {
                    int vc = nextNonWs();
                    if ((vc >= '0' && vc <= '9') || vc == '-') {
                        String tok = ((char) vc) + readNumberToken();
                        updatedAt = parseLongToken(tok, fallbackUpdated);
                        hasUpdatedAt = true;
                    } else if (vc == 'n' && expectLiteral("null")) {
                        hasUpdatedAt = true;
                    } else {
                        return null;
                    }
                } else if ("uiItemCount".equals(key)) {
                    int vc = nextNonWs();
                    if ((vc >= '0' && vc <= '9') || vc == '-') {
                        String tok = ((char) vc) + readNumberToken();
                        long parsed = parseLongToken(tok, 0L);
                        uiItemCount = parsed > 0L ? (int) Math.min(Integer.MAX_VALUE, parsed) : 0;
                        hasUiItemCount = true;
                    } else if (vc == 'n' && expectLiteral("null")) {
                        hasUiItemCount = true;
                    } else {
                        return null;
                    }
                } else if ("uiItems".equals(key) && !hasUiItemCount) {
                    int vc = nextNonWs();
                    if (vc == '[') {
                        int counted = countArrayElements();
                        if (counted < 0) return null;
                        uiItemCount = counted;
                        hasUiItemCount = true;
                    } else if (vc == 'n' && expectLiteral("null")) {
                        uiItemCount = 0;
                        hasUiItemCount = true;
                    } else {
                        return null;
                    }
                } else {
                    if (!skipValue()) return null;
                }

                if (hasId && hasTitle && hasUpdatedAt && hasUiItemCount) {
                    return new AcidSessionStore.SessionMeta(id, title, updatedAt, uiItemCount);
                }

                int sep = nextNonWs();
                if (sep == '}') {
                    return new AcidSessionStore.SessionMeta(id, title, updatedAt, uiItemCount);
                }
                if (sep != ',') {
                    return null;
                }
                next = nextNonWs();
            }
        }
    }
}
