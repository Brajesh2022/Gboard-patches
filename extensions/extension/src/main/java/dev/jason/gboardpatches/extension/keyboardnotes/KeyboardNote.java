package dev.jason.gboardpatches.extension.keyboardnotes;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.List;
import java.util.UUID;

/** Immutable persistent note entry for Keyboard Notes. */
public final class KeyboardNote {
    public static final int MAX_TITLE_LENGTH = 120;
    public static final int MAX_BODY_LENGTH = 16_384;

    public final String id;
    public final String title;
    public final String body;
    public final boolean pinned;
    public final long updatedAtMs;

    public KeyboardNote(String id, String title, String body, boolean pinned, long updatedAtMs) {
        this.id = sanitizeId(id);
        this.title = sanitizeTitle(title);
        this.body = sanitizeBody(body);
        this.pinned = pinned;
        this.updatedAtMs = Math.max(0L, updatedAtMs);
    }

    public static KeyboardNote createNew(String title, String body, boolean pinned, long nowMs) {
        return new KeyboardNote(generateId(), title, body, pinned, nowMs);
    }

    public static String generateId() {
        return "note_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    public boolean hasTitle() {
        return !title.isEmpty();
    }

    public boolean isBlank() {
        return title.isEmpty() && body.trim().isEmpty();
    }

    /** Text committed into the active editor when inserting this note. */
    public String insertText() {
        if (!body.isEmpty()) {
            return body;
        }
        return title;
    }

    /** Full note text (title + body when both exist) used for Copy whole note. */
    public String wholeText() {
        return formatWholeText(title, body);
    }

    public static String formatWholeText(String rawTitle, String rawBody) {
        String cleanTitle = rawTitle == null ? "" : rawTitle.trim();
        String cleanBody = rawBody == null ? "" : rawBody;
        boolean hasBody = !cleanBody.trim().isEmpty();
        if (!cleanTitle.isEmpty() && hasBody) {
            return cleanTitle + "\n" + cleanBody;
        }
        if (hasBody) {
            return cleanBody;
        }
        return cleanTitle;
    }

    /** Joins selected notes in exact selection order for insertion into the active app. */
    public static String joinForInsert(List<KeyboardNote> orderedNotes) {
        if (orderedNotes == null || orderedNotes.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (KeyboardNote note : orderedNotes) {
            if (note == null) {
                continue;
            }
            String piece = note.insertText();
            if (piece.isEmpty()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(piece);
        }
        return sb.toString();
    }

    /** Joins selected notes in exact selection order for copying to the clipboard. */
    public static String joinForCopy(List<KeyboardNote> orderedNotes) {
        if (orderedNotes == null || orderedNotes.isEmpty()) {
            return "";
        }
        if (orderedNotes.size() == 1) {
            KeyboardNote single = orderedNotes.get(0);
            return single == null ? "" : single.wholeText();
        }
        StringBuilder sb = new StringBuilder();
        for (KeyboardNote note : orderedNotes) {
            if (note == null) {
                continue;
            }
            String piece = note.wholeText();
            if (piece.isEmpty()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append("\n\n");
            }
            sb.append(piece);
        }
        return sb.toString();
    }

    /** Single-line primary label for compact contexts (e.g., Settings row title). */
    public String displayTitle() {
        if (!title.isEmpty()) {
            return title;
        }
        String trimmed = body.trim();
        int newline = trimmed.indexOf('\n');
        String firstLine = newline >= 0 ? trimmed.substring(0, newline).trim() : trimmed;
        if (firstLine.length() > 64) {
            return firstLine.substring(0, 64) + "…";
        }
        return firstLine;
    }

    /** Secondary preview line for compact Settings rows. */
    public String displaySummary() {
        if (title.isEmpty()) {
            String trimmed = body.trim();
            int newline = trimmed.indexOf('\n');
            if (newline < 0) {
                return "";
            }
            return collapseWhitespace(trimmed.substring(newline + 1));
        }
        return collapseWhitespace(body);
    }

    public KeyboardNote withPinned(boolean nextPinned) {
        return new KeyboardNote(id, title, body, nextPinned, updatedAtMs);
    }

    public KeyboardNote withContent(String nextTitle, String nextBody, boolean nextPinned,
            long nowMs) {
        return new KeyboardNote(id, nextTitle, nextBody, nextPinned, nowMs);
    }

    public JSONObject toJson() throws JSONException {
        JSONObject obj = new JSONObject();
        obj.put("id", id);
        obj.put("title", title);
        obj.put("body", body);
        obj.put("pinned", pinned);
        obj.put("updatedAtMs", updatedAtMs);
        return obj;
    }

    public static KeyboardNote fromJson(JSONObject obj) {
        if (obj == null) {
            return null;
        }
        String id = obj.optString("id", "").trim();
        String title = obj.optString("title", "");
        String body = obj.optString("body", "");
        boolean pinned = obj.optBoolean("pinned", false);
        long updatedAtMs = obj.optLong("updatedAtMs", 0L);
        KeyboardNote note = new KeyboardNote(id, title, body, pinned, updatedAtMs);
        return note.isBlank() ? null : note;
    }

    private static String sanitizeId(String raw) {
        String trimmed = raw == null ? "" : raw.trim();
        return trimmed.isEmpty() ? generateId() : trimmed;
    }

    private static String sanitizeTitle(String raw) {
        if (raw == null) {
            return "";
        }
        String singleLine = raw.replace('\r', ' ').replace('\n', ' ').trim();
        if (singleLine.length() > MAX_TITLE_LENGTH) {
            return singleLine.substring(0, MAX_TITLE_LENGTH);
        }
        return singleLine;
    }

    private static String sanitizeBody(String raw) {
        if (raw == null) {
            return "";
        }
        String normalized = raw.replace("\r\n", "\n").replace('\r', '\n');
        if (normalized.length() > MAX_BODY_LENGTH) {
            return normalized.substring(0, MAX_BODY_LENGTH);
        }
        return normalized;
    }

    private static String collapseWhitespace(String raw) {
        if (raw == null) {
            return "";
        }
        String collapsed = raw.replace('\n', ' ').replaceAll("\\s+", " ").trim();
        if (collapsed.length() > 90) {
            return collapsed.substring(0, 90) + "…";
        }
        return collapsed;
    }
}
