package dev.jason.gboardpatches.extension.keyboardnotes;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.text.InputType;
import android.view.KeyEvent;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
public final class KeyboardNotesTest {

    @Test
    public void noteModelRoundTripsJsonAndResolvesInsertText() throws Exception {
        KeyboardNote titled = new KeyboardNote("n1", "Meeting\nLink", "https://meet.google.com/abc",
                true, 1_700_000_000_000L);
        assertEquals("Meeting Link", titled.title);
        assertEquals("https://meet.google.com/abc", titled.insertText());
        assertEquals("Meeting Link\nhttps://meet.google.com/abc", titled.wholeText());

        KeyboardNote restored = KeyboardNote.fromJson(titled.toJson());
        assertNotNull(restored);
        assertEquals("n1", restored.id);
        assertEquals("Meeting Link", restored.title);
        assertEquals("https://meet.google.com/abc", restored.body);
        assertTrue(restored.pinned);
        assertEquals(1_700_000_000_000L, restored.updatedAtMs);

        KeyboardNote titleOnly = new KeyboardNote("n2", "Quick Title", "", false, 10L);
        assertEquals("Quick Title", titleOnly.insertText());
        assertEquals("Quick Title", titleOnly.displayTitle());

        KeyboardNote untitled = new KeyboardNote("n3", "", "First line\nSecond line", false, 10L);
        assertEquals("First line", untitled.displayTitle());
        assertEquals("Second line", untitled.displaySummary());
    }

    @Test
    public void defaultsUseOneColumnListStayOpenAndShowCapture() {
        GboardKeyboardNotesSettings.Snapshot defaults =
                GboardKeyboardNotesSettings.defaultSnapshot();
        assertTrue(defaults.enabled);
        assertEquals(GboardKeyboardNotesSettings.LAYOUT_LIST, defaults.layoutMode);
        assertFalse(defaults.isGridLayout());
        assertFalse(defaults.closeAfterInsert);
        assertTrue(defaults.showCaptureButton);
        assertTrue(defaults.notes.isEmpty());
    }

    @Test
    public void upsertPinDeleteRestoreAndReorderPreservePartitions() {
        KeyboardNote a = new KeyboardNote("a", "Alpha", "Body A", false, 1L);
        KeyboardNote b = new KeyboardNote("b", "Beta", "Body B", false, 2L);
        KeyboardNote c = new KeyboardNote("c", "Gamma", "Body C", true, 3L);

        List<KeyboardNote> list = GboardKeyboardNotesSettings.applyUpsert(
                Collections.<KeyboardNote>emptyList(), a);
        list = GboardKeyboardNotesSettings.applyUpsert(list, b);
        list = GboardKeyboardNotesSettings.applyUpsert(list, c);

        // Pinned notes always precede unpinned notes; newer unpinned prepends above older.
        assertEquals(Arrays.asList("c", "b", "a"), ids(list));

        // Modifying an older unpinned note moves it to the top of the unpinned section.
        KeyboardNote editedA = new KeyboardNote("a", "Alpha", "Body A edited", false, 4L);
        list = GboardKeyboardNotesSettings.applyUpsert(list, editedA);
        assertEquals(Arrays.asList("c", "a", "b"), ids(list));

        // Modifying 'b' moves it back above 'a' while keeping pinned 'c' first.
        KeyboardNote editedB = new KeyboardNote("b", "Beta", "Body B edited", false, 5L);
        list = GboardKeyboardNotesSettings.applyUpsert(list, editedB);
        assertEquals(Arrays.asList("c", "b", "a"), ids(list));

        // Toggle pin on 'a' moves it to top of pinned group.
        list = GboardKeyboardNotesSettings.applyTogglePin(list, "a");
        assertEquals(Arrays.asList("a", "c", "b"), ids(list));
        assertTrue(list.get(0).pinned);

        // Delete 'c' and undo via restoreAt preserves original slot.
        GboardKeyboardNotesSettings.DeleteResult deleted =
                GboardKeyboardNotesSettings.applyDelete(list, "c");
        assertNotNull(deleted);
        assertEquals(1, deleted.removedIndex);
        assertEquals(Arrays.asList("a", "b"), ids(deleted.updatedNotes));

        List<KeyboardNote> restored = GboardKeyboardNotesSettings.applyRestoreAt(
                deleted.updatedNotes, deleted.removedNote, deleted.removedIndex);
        assertEquals(Arrays.asList("a", "c", "b"), ids(restored));

        // Serialization round-trip preserves exact order and pin state.
        String json = GboardKeyboardNotesSettings.serializeNotes(restored);
        List<KeyboardNote> reparsed = GboardKeyboardNotesSettings.parseNotes(json);
        assertEquals(Arrays.asList("a", "c", "b"), ids(reparsed));
        assertTrue(reparsed.get(0).pinned);
        assertTrue(reparsed.get(1).pinned);
        assertFalse(reparsed.get(2).pinned);
    }

    @Test
    public void settingsPersistViaDirectBootGuardedPreferences() {
        var context = RuntimeEnvironment.getApplication();
        KeyboardNote note = KeyboardNote.createNew("Address", "1600 Amphitheatre Pkwy", true, 99L);
        assertNotNull(GboardKeyboardNotesSettings.upsertNote(context, note));
        assertTrue(GboardKeyboardNotesSettings.setLayoutMode(
                context, GboardKeyboardNotesSettings.LAYOUT_GRID));
        assertTrue(GboardKeyboardNotesSettings.setCloseAfterInsert(context, true));

        GboardKeyboardNotesSettings.Snapshot snap = GboardKeyboardNotesSettings.snapshot(context);
        assertTrue(snap.isGridLayout());
        assertTrue(snap.closeAfterInsert);
        assertEquals(1, snap.notes.size());
        assertEquals("Address", snap.notes.get(0).title);
        assertEquals("1600 Amphitheatre Pkwy", snap.notes.get(0).body);
    }

    @Test
    public void editorBridgeInsertsUndoesCapturesAndBlocksPasswords() {
        EditorInfo passwordInfo = new EditorInfo();
        passwordInfo.inputType = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD;
        assertTrue(NotesEditorBridge.isPasswordEditor(passwordInfo));

        EditorInfo normalInfo = new EditorInfo();
        normalInfo.inputType = InputType.TYPE_CLASS_TEXT;
        assertFalse(NotesEditorBridge.isPasswordEditor(normalInfo));

        FakeInputConnection ic = new FakeInputConnection("Hello ", "selected");
        NotesEditorBridge.CaptureResult selectionCapture =
                NotesEditorBridge.captureFromConnection(ic);
        assertTrue(selectionCapture.hasText());
        assertEquals("selected", selectionCapture.text);

        FakeInputConnection fullIc = new FakeInputConnection("Full field note", "");
        NotesEditorBridge.CaptureResult fullCapture =
                NotesEditorBridge.captureFromConnection(fullIc);
        assertTrue(fullCapture.hasText());
        assertEquals("Full field note", fullCapture.text);

        assertTrue(NotesEditorBridge.commitToConnection(fullIc, " + appended"));
        assertEquals("Full field note + appended", fullIc.buffer.toString());

        NotesEditorBridge.InsertUndoRecord record =
                new NotesEditorBridge.InsertUndoRecord(1L, " + appended");
        assertTrue(NotesEditorBridge.undoOnConnection(fullIc, record));
        assertEquals("Full field note", fullIc.buffer.toString());

        assertNull(GboardKeyboardNotesSettings.applyDelete(
                Collections.<KeyboardNote>emptyList(), "missing"));
    }

    @Test
    public void inputConnectionRouterRedirectsTypingWithoutLeakingToHostApp() {
        var context = RuntimeEnvironment.getApplication();
        FakeInputConnection hostIc = new FakeInputConnection("WhatsApp msg", "");
        InputConnection wrapped = NotesInputConnectionRouter.wrap(hostIc);
        assertEquals(hostIc, NotesInputConnectionRouter.unwrapHost(wrapped));

        // When no note field is attached, typing goes to WhatsApp host IC.
        wrapped.commitText("!", 1);
        assertEquals("WhatsApp msg!", hostIc.buffer.toString());

        // Attach in-IME note EditText: typing, backspace, and Enter go strictly to note field.
        InImeEditText noteField = new InImeEditText(context, 0xFF0B57D0);
        NotesInputConnectionRouter.attachEditorField(noteField, null, null);
        try {
            assertTrue(NotesInputConnectionRouter.isOverrideActive());
            wrapped.commitText("Buy milk", 1);
            wrapped.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL));
            wrapped.commitText("k", 1);
            wrapped.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER));
            wrapped.commitText("Eggs", 1);

            assertEquals("Buy milk\nEggs", noteField.getText().toString());
            // Host app (WhatsApp) must remain completely untouched.
            assertEquals("WhatsApp msg!", hostIc.buffer.toString());
        } finally {
            NotesInputConnectionRouter.clearEditorField();
        }

        // After closing the in-IME editor, cached wrapped IC immediately routes back to WhatsApp.
        assertFalse(NotesInputConnectionRouter.isOverrideActive());
        wrapped.commitText(" ok", 1);
        assertEquals("WhatsApp msg! ok", hostIc.buffer.toString());
    }

    @Test
    public void multiSelectPreservesExactSelectionSequenceForInsertCopyPinAndDelete() {
        KeyboardNote a = new KeyboardNote("a", "First", "Alpha", false, 1L);
        KeyboardNote b = new KeyboardNote("b", "Second", "Beta", false, 2L);
        KeyboardNote c = new KeyboardNote("c", "", "Gamma", false, 3L);

        // Toggle selection in sequence: b -> c -> a, then deselect c -> [b, a].
        List<String> selected = GboardNotesPanelView.toggleSelection(
                Collections.<String>emptyList(), "b");
        selected = GboardNotesPanelView.toggleSelection(selected, "c");
        selected = GboardNotesPanelView.toggleSelection(selected, "a");
        assertEquals(Arrays.asList("b", "c", "a"), selected);

        assertEquals("Beta\nGamma\nAlpha", KeyboardNote.joinForInsert(Arrays.asList(b, c, a)));
        assertEquals("Second\nBeta\n\nGamma\n\nFirst\nAlpha",
                KeyboardNote.joinForCopy(Arrays.asList(b, c, a)));

        selected = GboardNotesPanelView.toggleSelection(selected, "c");
        assertEquals(Arrays.asList("b", "a"), selected);

        // Batch pin & batch delete + undo restore.
        List<KeyboardNote> all = Arrays.asList(a, b, c);
        List<KeyboardNote> pinned = GboardKeyboardNotesSettings.applySetPinnedBatch(
                all, Arrays.asList("b", "c"), true);
        assertEquals(Arrays.asList("b", "c", "a"), ids(pinned));
        assertTrue(pinned.get(0).pinned);
        assertTrue(pinned.get(1).pinned);
        assertFalse(pinned.get(2).pinned);

        GboardKeyboardNotesSettings.BatchDeleteResult deleted =
                GboardKeyboardNotesSettings.applyDeleteBatch(pinned, Arrays.asList("b", "a"));
        assertNotNull(deleted);
        assertEquals(2, deleted.removedCount);
        assertEquals(Collections.singletonList("c"), ids(deleted.updatedNotes));
        assertEquals(Arrays.asList("b", "c", "a"), ids(deleted.previousNotes));
    }

    @Test
    public void richKeyboardSwitchTargetsTermuxAndRestrictedFieldsOnly() {
        EditorInfo whatsapp = new EditorInfo();
        whatsapp.inputType = InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE;
        assertFalse(GboardInImeNoteSheet.needsRichKeyboardSwitch(whatsapp));

        EditorInfo termuxRaw = new EditorInfo();
        termuxRaw.inputType = InputType.TYPE_NULL;
        assertTrue(GboardInImeNoteSheet.needsRichKeyboardSwitch(termuxRaw));

        EditorInfo noSuggestions = new EditorInfo();
        noSuggestions.inputType = InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
        assertTrue(GboardInImeNoteSheet.needsRichKeyboardSwitch(noSuggestions));

        EditorInfo noMic = new EditorInfo();
        noMic.inputType = InputType.TYPE_CLASS_TEXT;
        noMic.privateImeOptions = "nm";
        assertTrue(GboardInImeNoteSheet.needsRichKeyboardSwitch(noMic));

        EditorInfo numberField = new EditorInfo();
        numberField.inputType = InputType.TYPE_CLASS_NUMBER;
        assertTrue(GboardInImeNoteSheet.needsRichKeyboardSwitch(numberField));

        // Synthetic restart guard prevents start()/end() from clearing active in-IME routing.
        InImeEditText field = new InImeEditText(RuntimeEnvironment.getApplication(), 0xFF1A73E8);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        EditorInfo noteInfo = NotesInputConnectionRouter.attachEditorField(field, null, null);
        assertNotNull(noteInfo);
        assertNull(noteInfo.privateImeOptions);
        try {
            GboardKeyboardNotesRuntime.runWithSyntheticRestartGuard(() -> {
                GboardKeyboardNotesRuntime.end();
                GboardKeyboardNotesRuntime.start(null);
            });
            assertTrue(NotesInputConnectionRouter.isOverrideActive());
        } finally {
            NotesInputConnectionRouter.clearEditorField();
        }
    }

    @Test
    public void inImeEditTextSelectsWordsAndHandlesUnicodeBoundaries() {
        int[] english = InImeEditText.findWordBounds("Hello world!", 7);
        assertNotNull(english);
        assertEquals("world", "Hello world!".substring(english[0], english[1]));

        // Offset right at trailing space after word still selects the word.
        int[] trailing = InImeEditText.findWordBounds("Hello world", 5);
        assertNotNull(trailing);
        assertEquals("Hello", "Hello world".substring(trailing[0], trailing[1]));

        // Internal apostrophes stay intact.
        int[] contraction = InImeEditText.findWordBounds("I don't mind", 4);
        assertNotNull(contraction);
        assertEquals("don't", "I don't mind".substring(contraction[0], contraction[1]));

        // Devanagari combining marks stay attached to their word.
        String hindi = "मैं स्कूल जाता हूँ";
        int[] devanagari = InImeEditText.findWordBounds(hindi, 6);
        assertNotNull(devanagari);
        assertEquals("स्कूल", hindi.substring(devanagari[0], devanagari[1]));

        // InImeEditText selection state toggles cleanly.
        InImeEditText field = new InImeEditText(RuntimeEnvironment.getApplication(), 0xFF1A73E8);
        field.setText("Quick brown fox");
        field.setActiveField(true);
        assertTrue(field.selectWordAtOffset(8));
        assertTrue(field.hasTextSelection());
        assertEquals("brown", field.getText().subSequence(
                field.getSelectionStart(), field.getSelectionEnd()).toString());

        field.collapseSelectionToEnd();
        assertFalse(field.hasTextSelection());

        // Single insertion cursor handle shows on demand, hides on typing or selecting text.
        field.showInsertionHandle();
        assertTrue(field.isInsertionHandleVisible());
        field.getText().append("!");
        assertFalse(field.isInsertionHandleVisible());

        field.showInsertionHandle();
        assertTrue(field.isInsertionHandleVisible());
        field.setSelection(0, 5);
        assertFalse(field.isInsertionHandleVisible());

        // Magnifier view initializes hidden and hides safely when detached.
        InImeMagnifierView magnifier = new InImeMagnifierView(
                RuntimeEnvironment.getApplication(), 0xFF282A2E, 0x24FFFFFF);
        assertEquals(android.view.View.GONE, magnifier.getVisibility());
        magnifier.hide();
        assertEquals(android.view.View.GONE, magnifier.getVisibility());

        // Double-tap on a word selects that word instead of being hijacked by the insertion handle.
        org.robolectric.android.controller.ActivityController<android.app.Activity> host =
                org.robolectric.Robolectric.buildActivity(android.app.Activity.class).setup();
        InImeEditText tapField = new InImeEditText(host.get(), 0xFF1A73E8);
        tapField.setText("Quick brown fox");
        host.get().setContentView(tapField);
        host.visible();
        tapField.setActiveField(true);
        if (tapField.getLayout() == null) {
            tapField.measure(
                    android.view.View.MeasureSpec.makeMeasureSpec(
                            400, android.view.View.MeasureSpec.EXACTLY),
                    android.view.View.MeasureSpec.makeMeasureSpec(
                            200, android.view.View.MeasureSpec.AT_MOST));
            tapField.layout(0, 0, tapField.getMeasuredWidth(), tapField.getMeasuredHeight());
        }
        assertNotNull(tapField.getLayout());
        float tapX = tapField.getTotalPaddingLeft() + tapField.getLayout().getPrimaryHorizontal(8);
        float tapY = tapField.getTotalPaddingTop()
                + (tapField.getLayout().getLineTop(0) + tapField.getLayout().getLineBottom(0)) * 0.5f;

        android.view.MotionEvent d1 = android.view.MotionEvent.obtain(
                1000L, 1000L, android.view.MotionEvent.ACTION_DOWN, tapX, tapY, 0);
        android.view.MotionEvent u1 = android.view.MotionEvent.obtain(
                1000L, 1030L, android.view.MotionEvent.ACTION_UP, tapX, tapY, 0);
        android.view.MotionEvent d2 = android.view.MotionEvent.obtain(
                1100L, 1100L, android.view.MotionEvent.ACTION_DOWN, tapX, tapY, 0);
        android.view.MotionEvent u2 = android.view.MotionEvent.obtain(
                1100L, 1130L, android.view.MotionEvent.ACTION_UP, tapX, tapY, 0);
        try {
            tapField.onTouchEvent(d1);
            tapField.onTouchEvent(u1);
            assertTrue(tapField.isInsertionHandleVisible());
            assertFalse(tapField.hasTextSelection());
            int tappedOffset = tapField.getSelectionStart();
            int[] expectedWord = InImeEditText.findWordBounds("Quick brown fox", tappedOffset);
            assertNotNull(expectedWord);

            tapField.onTouchEvent(d2);
            tapField.onTouchEvent(u2);
            assertTrue(tapField.hasTextSelection());
            assertFalse(tapField.isInsertionHandleVisible());
            assertEquals(expectedWord[0], tapField.getSelectionStart());
            assertEquals(expectedWord[1], tapField.getSelectionEnd());
        } finally {
            d1.recycle();
            u1.recycle();
            d2.recycle();
            u2.recycle();
            host.close();
        }
    }

    @Test
    public void hostTypingListenerFiresOnceOnUserTypingAndIgnoresPassiveCalls() {
        FakeInputConnection hostIc = new FakeInputConnection("Hello", "");
        InputConnection wrapped = NotesInputConnectionRouter.wrap(hostIc);

        final int[] fired = {0};
        NotesInputConnectionRouter.setOnHostTypingListener(() -> fired[0]++);
        try {
            // Passive calls must NOT dismiss Undo pill prematurely.
            wrapped.finishComposingText();
            wrapped.commitText("", 1);
            assertEquals(0, fired[0]);

            // Typing a character immediately fires one-shot listener once.
            wrapped.commitText("a", 1);
            assertEquals(1, fired[0]);
            wrapped.commitText("b", 1);
            assertEquals(1, fired[0]);

            // Backspace also dismisses immediately.
            NotesInputConnectionRouter.setOnHostTypingListener(() -> fired[0]++);
            wrapped.deleteSurroundingText(1, 0);
            assertEquals(2, fired[0]);

            // While an in-IME field is active, host typing listener must NOT fire.
            InImeEditText inIme = new InImeEditText(RuntimeEnvironment.getApplication(), 0xFF1A73E8);
            NotesInputConnectionRouter.attachEditorField(inIme, null, null);
            NotesInputConnectionRouter.setOnHostTypingListener(() -> fired[0]++);
            wrapped.commitText("x", 1);
            assertEquals(2, fired[0]);
        } finally {
            NotesInputConnectionRouter.clearEditorField();
            NotesInputConnectionRouter.setOnHostTypingListener(null);
        }
    }

    private static List<String> ids(List<KeyboardNote> notes) {
        String[] result = new String[notes.size()];
        for (int i = 0; i < notes.size(); i++) {
            result[i] = notes.get(i).id;
        }
        return Arrays.asList(result);
    }

    private static final class FakeInputConnection extends BaseInputConnection {
        final StringBuilder buffer;
        final String selected;

        FakeInputConnection(String initial, String selected) {
            super(new android.view.View(RuntimeEnvironment.getApplication()), false);
            this.buffer = new StringBuilder(initial);
            this.selected = selected;
        }

        @Override
        public CharSequence getSelectedText(int flags) {
            return selected.isEmpty() ? null : selected;
        }

        @Override
        public ExtractedText getExtractedText(ExtractedTextRequest request, int flags) {
            ExtractedText et = new ExtractedText();
            et.text = buffer.toString();
            return et;
        }

        @Override
        public CharSequence getTextBeforeCursor(int length, int flags) {
            int start = Math.max(0, buffer.length() - length);
            return buffer.substring(start);
        }

        @Override
        public boolean commitText(CharSequence text, int newCursorPosition) {
            buffer.append(text);
            return true;
        }

        @Override
        public boolean deleteSurroundingText(int beforeLength, int afterLength) {
            int start = Math.max(0, buffer.length() - beforeLength);
            buffer.delete(start, buffer.length());
            return true;
        }
    }
}
