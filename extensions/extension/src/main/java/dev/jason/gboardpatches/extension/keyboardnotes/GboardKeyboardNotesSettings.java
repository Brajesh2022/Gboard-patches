package dev.jason.gboardpatches.extension.keyboardnotes;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;

/**
 * Direct-Boot-safe storage for Keyboard Notes and its panel preferences.
 * Registered in {@code GboardPatchesBackupManager} so notes are included in backups.
 */
public final class GboardKeyboardNotesSettings {
    public static final String PREF_FILE = "gboard_patches_keyboard_notes";

    public static final String KEY_ENABLED = "enabled";
    public static final String KEY_LAYOUT_MODE = "layout_mode";
    public static final String KEY_CLOSE_AFTER_INSERT = "close_after_insert";
    public static final String KEY_SHOW_CAPTURE_BUTTON = "show_capture_button";
    public static final String KEY_NOTES_JSON = "notes_json";

    public static final String LAYOUT_LIST = "list";
    public static final String LAYOUT_GRID = "grid";

    public static final boolean DEFAULT_ENABLED = true;
    public static final String DEFAULT_LAYOUT_MODE = LAYOUT_LIST;
    public static final boolean DEFAULT_CLOSE_AFTER_INSERT = false;
    public static final boolean DEFAULT_SHOW_CAPTURE_BUTTON = true;
    public static final int MAX_NOTES = 200;

    public static final class Snapshot {
        public final boolean enabled;
        public final String layoutMode;
        public final boolean closeAfterInsert;
        public final boolean showCaptureButton;
        public final List<KeyboardNote> notes;

        Snapshot(boolean enabled, String layoutMode, boolean closeAfterInsert,
                boolean showCaptureButton, List<KeyboardNote> notes) {
            this.enabled = enabled;
            this.layoutMode = normalizeLayoutMode(layoutMode);
            this.closeAfterInsert = closeAfterInsert;
            this.showCaptureButton = showCaptureButton;
            this.notes = Collections.unmodifiableList(new ArrayList<KeyboardNote>(notes));
        }

        public boolean isGridLayout() {
            return LAYOUT_GRID.equals(layoutMode);
        }

        public KeyboardNote findNote(String noteId) {
            if (noteId == null || noteId.isEmpty()) {
                return null;
            }
            for (KeyboardNote note : notes) {
                if (noteId.equals(note.id)) {
                    return note;
                }
            }
            return null;
        }

        public List<KeyboardNote> pinnedNotes() {
            List<KeyboardNote> result = new ArrayList<KeyboardNote>();
            for (KeyboardNote note : notes) {
                if (note.pinned) {
                    result.add(note);
                }
            }
            return result;
        }

        public List<KeyboardNote> unpinnedNotes() {
            List<KeyboardNote> result = new ArrayList<KeyboardNote>();
            for (KeyboardNote note : notes) {
                if (!note.pinned) {
                    result.add(note);
                }
            }
            return result;
        }
    }

    public static final class DeleteResult {
        public final KeyboardNote removedNote;
        public final int removedIndex;
        public final List<KeyboardNote> updatedNotes;

        DeleteResult(KeyboardNote removedNote, int removedIndex, List<KeyboardNote> updatedNotes) {
            this.removedNote = removedNote;
            this.removedIndex = removedIndex;
            this.updatedNotes = updatedNotes;
        }
    }

    public static final class BatchDeleteResult {
        public final int removedCount;
        public final List<KeyboardNote> previousNotes;
        public final List<KeyboardNote> updatedNotes;

        BatchDeleteResult(int removedCount, List<KeyboardNote> previousNotes,
                List<KeyboardNote> updatedNotes) {
            this.removedCount = removedCount;
            this.previousNotes = Collections.unmodifiableList(
                    new ArrayList<KeyboardNote>(previousNotes));
            this.updatedNotes = updatedNotes;
        }
    }

    private GboardKeyboardNotesSettings() {
    }

    public static Snapshot snapshot(Context context) {
        return GboardPatchesSettings.readRuntimeSetting(
                context,
                PREF_FILE,
                prefs -> new Snapshot(
                        prefs.getBoolean(KEY_ENABLED, DEFAULT_ENABLED),
                        prefs.getString(KEY_LAYOUT_MODE, DEFAULT_LAYOUT_MODE),
                        prefs.getBoolean(KEY_CLOSE_AFTER_INSERT, DEFAULT_CLOSE_AFTER_INSERT),
                        prefs.getBoolean(KEY_SHOW_CAPTURE_BUTTON, DEFAULT_SHOW_CAPTURE_BUTTON),
                        parseNotes(prefs.getString(KEY_NOTES_JSON, ""))),
                defaultSnapshot());
    }

    public static Snapshot defaultSnapshot() {
        return new Snapshot(
                DEFAULT_ENABLED,
                DEFAULT_LAYOUT_MODE,
                DEFAULT_CLOSE_AFTER_INSERT,
                DEFAULT_SHOW_CAPTURE_BUTTON,
                Collections.<KeyboardNote>emptyList());
    }

    public static boolean setEnabled(Context context, boolean enabled) {
        SharedPreferences prefs = GboardPatchesSettings.preferencesOrNull(context, PREF_FILE);
        return prefs != null && prefs.edit().putBoolean(KEY_ENABLED, enabled).commit();
    }

    public static boolean setLayoutMode(Context context, String layoutMode) {
        SharedPreferences prefs = GboardPatchesSettings.preferencesOrNull(context, PREF_FILE);
        return prefs != null
                && prefs.edit().putString(KEY_LAYOUT_MODE, normalizeLayoutMode(layoutMode)).commit();
    }

    public static boolean setCloseAfterInsert(Context context, boolean closeAfterInsert) {
        SharedPreferences prefs = GboardPatchesSettings.preferencesOrNull(context, PREF_FILE);
        return prefs != null
                && prefs.edit().putBoolean(KEY_CLOSE_AFTER_INSERT, closeAfterInsert).commit();
    }

    public static boolean setShowCaptureButton(Context context, boolean showCaptureButton) {
        SharedPreferences prefs = GboardPatchesSettings.preferencesOrNull(context, PREF_FILE);
        return prefs != null
                && prefs.edit().putBoolean(KEY_SHOW_CAPTURE_BUTTON, showCaptureButton).commit();
    }

    public static boolean saveNotes(Context context, List<KeyboardNote> notes) {
        SharedPreferences prefs = GboardPatchesSettings.preferencesOrNull(context, PREF_FILE);
        if (prefs == null) {
            return false;
        }
        return prefs.edit().putString(KEY_NOTES_JSON, serializeNotes(notes)).commit();
    }

    public static KeyboardNote upsertNote(Context context, KeyboardNote note) {
        if (note == null || note.isBlank()) {
            return null;
        }
        List<KeyboardNote> current = new ArrayList<KeyboardNote>(snapshot(context).notes);
        List<KeyboardNote> updated = applyUpsert(current, note);
        return saveNotes(context, updated) ? note : null;
    }

    public static DeleteResult deleteNote(Context context, String noteId) {
        List<KeyboardNote> current = new ArrayList<KeyboardNote>(snapshot(context).notes);
        DeleteResult result = applyDelete(current, noteId);
        if (result == null) {
            return null;
        }
        return saveNotes(context, result.updatedNotes) ? result : null;
    }

    public static BatchDeleteResult deleteNotes(Context context, List<String> noteIds) {
        List<KeyboardNote> current = new ArrayList<KeyboardNote>(snapshot(context).notes);
        BatchDeleteResult result = applyDeleteBatch(current, noteIds);
        if (result == null || result.removedCount == 0) {
            return null;
        }
        return saveNotes(context, result.updatedNotes) ? result : null;
    }

    public static boolean setPinnedForNotes(Context context, List<String> noteIds,
            boolean pinned) {
        List<KeyboardNote> current = new ArrayList<KeyboardNote>(snapshot(context).notes);
        List<KeyboardNote> updated = applySetPinnedBatch(current, noteIds, pinned);
        return updated != null && saveNotes(context, updated);
    }

    public static boolean restoreNoteAt(Context context, KeyboardNote note, int index) {
        if (note == null || note.isBlank()) {
            return false;
        }
        List<KeyboardNote> current = new ArrayList<KeyboardNote>(snapshot(context).notes);
        List<KeyboardNote> updated = applyRestoreAt(current, note, index);
        return saveNotes(context, updated);
    }

    public static KeyboardNote togglePin(Context context, String noteId) {
        List<KeyboardNote> current = new ArrayList<KeyboardNote>(snapshot(context).notes);
        List<KeyboardNote> updated = applyTogglePin(current, noteId);
        if (updated == null || !saveNotes(context, updated)) {
            return null;
        }
        for (KeyboardNote note : updated) {
            if (note.id.equals(noteId)) {
                return note;
            }
        }
        return null;
    }

    public static boolean reorderNotes(Context context, List<KeyboardNote> reordered) {
        return saveNotes(context, normalizeOrder(reordered));
    }

    static String normalizeLayoutMode(String raw) {
        return LAYOUT_GRID.equals(raw) ? LAYOUT_GRID : LAYOUT_LIST;
    }

    static List<KeyboardNote> applyUpsert(List<KeyboardNote> existing, KeyboardNote note) {
        List<KeyboardNote> list = new ArrayList<KeyboardNote>();
        boolean replaced = false;
        if (existing != null) {
            for (KeyboardNote item : existing) {
                if (item.id.equals(note.id)) {
                    list.add(note);
                    replaced = true;
                } else {
                    list.add(item);
                }
            }
        }
        if (!replaced) {
            // Prepend new notes at the top of their section (pinned or unpinned).
            list.add(0, note);
        }
        return clampAndNormalize(list);
    }

    static DeleteResult applyDelete(List<KeyboardNote> existing, String noteId) {
        if (existing == null || noteId == null || noteId.isEmpty()) {
            return null;
        }
        List<KeyboardNote> updated = new ArrayList<KeyboardNote>(existing);
        for (int index = 0; index < updated.size(); index++) {
            KeyboardNote candidate = updated.get(index);
            if (noteId.equals(candidate.id)) {
                updated.remove(index);
                return new DeleteResult(candidate, index, updated);
            }
        }
        return null;
    }

    static BatchDeleteResult applyDeleteBatch(List<KeyboardNote> existing, List<String> noteIds) {
        if (existing == null || existing.isEmpty() || noteIds == null || noteIds.isEmpty()) {
            return null;
        }
        Set<String> targets = new LinkedHashSet<String>(noteIds);
        List<KeyboardNote> updated = new ArrayList<KeyboardNote>(existing.size());
        int removedCount = 0;
        for (KeyboardNote note : existing) {
            if (targets.contains(note.id)) {
                removedCount++;
            } else {
                updated.add(note);
            }
        }
        if (removedCount == 0) {
            return null;
        }
        return new BatchDeleteResult(removedCount, existing, updated);
    }

    static List<KeyboardNote> applySetPinnedBatch(List<KeyboardNote> existing,
            List<String> noteIds, boolean pinned) {
        if (existing == null || existing.isEmpty() || noteIds == null || noteIds.isEmpty()) {
            return null;
        }
        Set<String> targets = new LinkedHashSet<String>(noteIds);
        List<KeyboardNote> updated = new ArrayList<KeyboardNote>(existing.size());
        boolean changed = false;
        for (KeyboardNote note : existing) {
            if (targets.contains(note.id) && note.pinned != pinned) {
                updated.add(note.withPinned(pinned));
                changed = true;
            } else {
                updated.add(note);
            }
        }
        return changed ? normalizeOrder(updated) : null;
    }

    static List<KeyboardNote> applyRestoreAt(List<KeyboardNote> existing, KeyboardNote note,
            int index) {
        List<KeyboardNote> list = existing == null
                ? new ArrayList<KeyboardNote>() : new ArrayList<KeyboardNote>(existing);
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).id.equals(note.id)) {
                list.remove(i);
            }
        }
        int safeIndex = Math.max(0, Math.min(index, list.size()));
        list.add(safeIndex, note);
        return clampAndNormalize(list);
    }

    static List<KeyboardNote> applyTogglePin(List<KeyboardNote> existing, String noteId) {
        if (existing == null || noteId == null || noteId.isEmpty()) {
            return null;
        }
        List<KeyboardNote> list = new ArrayList<KeyboardNote>(existing);
        int foundIndex = -1;
        for (int i = 0; i < list.size(); i++) {
            if (noteId.equals(list.get(i).id)) {
                foundIndex = i;
                break;
            }
        }
        if (foundIndex < 0) {
            return null;
        }
        KeyboardNote toggled = list.remove(foundIndex);
        KeyboardNote updated = toggled.withPinned(!toggled.pinned);
        // Place newly pinned/unpinned item at top of its target partition.
        list.add(0, updated);
        return normalizeOrder(list);
    }

    /** Keeps pinned notes grouped above unpinned notes while preserving relative order in each group. */
    static List<KeyboardNote> normalizeOrder(List<KeyboardNote> raw) {
        if (raw == null || raw.isEmpty()) {
            return Collections.emptyList();
        }
        List<KeyboardNote> pinned = new ArrayList<KeyboardNote>();
        List<KeyboardNote> others = new ArrayList<KeyboardNote>();
        Set<String> seenIds = new LinkedHashSet<String>();
        for (KeyboardNote note : raw) {
            if (note == null || note.isBlank() || !seenIds.add(note.id)) {
                continue;
            }
            if (note.pinned) {
                pinned.add(note);
            } else {
                others.add(note);
            }
        }
        List<KeyboardNote> combined = new ArrayList<KeyboardNote>(pinned.size() + others.size());
        combined.addAll(pinned);
        combined.addAll(others);
        return combined;
    }

    private static List<KeyboardNote> clampAndNormalize(List<KeyboardNote> raw) {
        List<KeyboardNote> normalized = normalizeOrder(raw);
        if (normalized.size() <= MAX_NOTES) {
            return normalized;
        }
        return new ArrayList<KeyboardNote>(normalized.subList(0, MAX_NOTES));
    }

    public static List<KeyboardNote> parseNotes(String json) {
        if (json == null || json.trim().isEmpty()) {
            return Collections.emptyList();
        }
        try {
            JSONArray array = new JSONArray(json);
            List<KeyboardNote> parsed = new ArrayList<KeyboardNote>(array.length());
            for (int index = 0; index < array.length(); index++) {
                JSONObject obj = array.optJSONObject(index);
                KeyboardNote note = KeyboardNote.fromJson(obj);
                if (note != null) {
                    parsed.add(note);
                }
            }
            return clampAndNormalize(parsed);
        } catch (Throwable ignored) {
            return Collections.emptyList();
        }
    }

    public static String serializeNotes(List<KeyboardNote> notes) {
        JSONArray array = new JSONArray();
        if (notes != null) {
            for (KeyboardNote note : clampAndNormalize(notes)) {
                try {
                    array.put(note.toJson());
                } catch (Throwable ignored) {
                    // Skip malformed entry.
                }
            }
        }
        return array.toString();
    }
}
