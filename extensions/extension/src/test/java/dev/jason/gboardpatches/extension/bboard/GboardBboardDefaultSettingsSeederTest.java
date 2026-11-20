package dev.jason.gboardpatches.extension.bboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.SharedPreferences;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import dev.jason.gboardpatches.extension.clipboard.GboardClipboardSettings;
import dev.jason.gboardpatches.extension.longpressemoji.GboardLongPressEmojiSettings;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;

@RunWith(RobolectricTestRunner.class)
public final class GboardBboardDefaultSettingsSeederTest {
    private static final String SAMPLE_PRESET_JSON = "{"
            + "\"format\":\"gboard.patches.backup\","
            + "\"schemaVersion\":2,"
            + "\"sections\":{"
            + "  \"gboardPatches\":{"
            + "    \"schemaVersion\":2,"
            + "    \"modules\":["
            + "      {"
            + "        \"moduleId\":\"gboard-patches.core\","
            + "        \"entries\":{"
            + "          \"pref_force_cursor_trackpad_mode\":{\"type\":\"boolean\",\"value\":true}"
            + "        }"
            + "      },"
            + "      {"
            + "        \"moduleId\":\"gboard-patches.long-press-emoji-keys\","
            + "        \"entries\":{"
            + "          \"pref_color_mode\":{\"type\":\"string\",\"value\":\"original\"},"
            + "          \"pref_hint_size\":{\"type\":\"string\",\"value\":\"large\"}"
            + "        }"
            + "      },"
            + "      {"
            + "        \"moduleId\":\"gboard-patches.clipboard\","
            + "        \"entries\":{"
            + "          \"pref_clipboard_max_count\":{\"type\":\"string\",\"value\":\"100\"}"
            + "        }"
            + "      }"
            + "    ]"
            + "  }"
            + "}"
            + "}";

    private Context context;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        GboardBboardDefaultSettingsSeeder.resetForTesting();
        clearPrefs(GboardBboardDefaultSettingsSeeder.STATE_PREF_FILE);
        clearPrefs(GboardPatchesSettings.PREF_FILE);
        clearPrefs(GboardLongPressEmojiSettings.PREF_FILE);
        clearPrefs(GboardClipboardSettings.PREF_FILE);
    }

    @After
    public void tearDown() {
        GboardBboardDefaultSettingsSeeder.resetForTesting();
    }

    @Test
    public void seedsFreshInstallOnceAndPreservesLaterUserChanges() {
        assertTrue(GboardBboardDefaultSettingsSeeder.seedIfNeeded(context, SAMPLE_PRESET_JSON));

        SharedPreferences core = GboardPatchesSettings.preferencesOrNull(context);
        SharedPreferences emoji = GboardPatchesSettings.preferencesOrNull(
                context, GboardLongPressEmojiSettings.PREF_FILE);
        SharedPreferences clipboard = GboardPatchesSettings.preferencesOrNull(
                context, GboardClipboardSettings.PREF_FILE);
        SharedPreferences state = GboardPatchesSettings.preferencesOrNull(
                context, GboardBboardDefaultSettingsSeeder.STATE_PREF_FILE);

        assertTrue(core.getBoolean("pref_force_cursor_trackpad_mode", false));
        assertEquals("original", emoji.getString("pref_color_mode", ""));
        assertEquals("large", emoji.getString("pref_hint_size", ""));
        assertEquals("100", clipboard.getString("pref_clipboard_max_count", ""));
        assertTrue(state.getBoolean(GboardBboardDefaultSettingsSeeder.PREF_KEY_DEFAULTS_SEEDED, false));

        // User customizes a setting after seeding; subsequent runs must not overwrite it.
        emoji.edit().putString("pref_hint_size", "small").commit();
        GboardBboardDefaultSettingsSeeder.resetForTesting();
        assertFalse(GboardBboardDefaultSettingsSeeder.seedIfNeeded(context, SAMPLE_PRESET_JSON));
        assertEquals("small", emoji.getString("pref_hint_size", ""));
    }

    @Test
    public void skipsSeedingWhenExistingUserSettingsAlreadyPresent() {
        SharedPreferences emoji = GboardPatchesSettings.preferencesOrNull(
                context, GboardLongPressEmojiSettings.PREF_FILE);
        emoji.edit().putString("pref_hint_size", "small").commit();

        assertFalse(GboardBboardDefaultSettingsSeeder.seedIfNeeded(context, SAMPLE_PRESET_JSON));
        assertEquals("small", emoji.getString("pref_hint_size", ""));

        SharedPreferences core = GboardPatchesSettings.preferencesOrNull(context);
        assertFalse(core.getBoolean("pref_force_cursor_trackpad_mode", false));
    }

    @Test
    public void bootstrapLanguageKeyAloneStillCountsAsFreshInstall() {
        SharedPreferences core = GboardPatchesSettings.preferencesOrNull(context);
        core.edit().putString(GboardPatchesSettings.PREF_KEY_SETTINGS_UI_LANGUAGE, "system").commit();

        assertTrue(GboardBboardDefaultSettingsSeeder.seedIfNeeded(context, SAMPLE_PRESET_JSON));
        assertTrue(core.getBoolean("pref_force_cursor_trackpad_mode", false));
    }

    private void clearPrefs(String name) {
        SharedPreferences prefs = GboardPatchesSettings.preferencesOrNull(context, name);
        if (prefs != null) {
            prefs.edit().clear().commit();
        }
    }
}
