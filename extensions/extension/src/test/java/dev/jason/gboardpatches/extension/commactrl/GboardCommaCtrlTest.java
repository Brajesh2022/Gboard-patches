package dev.jason.gboardpatches.extension.commactrl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.InputConnection;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

import dev.jason.gboardpatches.extension.backuprestore.GboardPatchesBackupManager;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsTestHost;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, manifest = Config.NONE)
public final class GboardCommaCtrlTest {
    private Context context;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        GboardCommaCtrlRuntime.resetStateForTest();
    }

    @Test
    public void defaultsAreEnabledAndPersistCleanly() {
        GboardCommaCtrlSettings.Snapshot snap = GboardCommaCtrlSettings.snapshot(context);
        assertTrue(snap.enabled);
        assertTrue(snap.showHint);
        assertTrue(snap.hapticFeedback);

        assertTrue(GboardCommaCtrlSettings.setEnabled(context, false));
        assertTrue(GboardCommaCtrlSettings.setShowHint(context, false));
        assertTrue(GboardCommaCtrlSettings.setHapticFeedback(context, false));

        GboardCommaCtrlSettings.Snapshot updated = GboardCommaCtrlSettings.snapshot(context);
        assertFalse(updated.enabled);
        assertFalse(updated.showHint);
        assertFalse(updated.hapticFeedback);
    }

    @Test
    public void resolvesLettersDigitsSymbolsAndSpecialKeysToAndroidKeyCodes() {
        assertEquals(KeyEvent.KEYCODE_Z,
                GboardCommaCtrlRuntime.resolveAndroidKeyCode(-0x2719, "z", "z"));
        assertEquals(KeyEvent.KEYCODE_Z,
                GboardCommaCtrlRuntime.resolveAndroidKeyCode(-0x2719, "Z", "Z"));
        assertEquals(KeyEvent.KEYCODE_Y,
                GboardCommaCtrlRuntime.resolveAndroidKeyCode(-0x2719, "y", "y"));
        assertEquals(KeyEvent.KEYCODE_A,
                GboardCommaCtrlRuntime.resolveAndroidKeyCode(-0x2719, "a", "a"));
        assertEquals(KeyEvent.KEYCODE_C,
                GboardCommaCtrlRuntime.resolveAndroidKeyCode(-0x2719, "c", "c"));
        assertEquals(KeyEvent.KEYCODE_V,
                GboardCommaCtrlRuntime.resolveAndroidKeyCode(-0x2719, "v", "v"));
        assertEquals(KeyEvent.KEYCODE_5,
                GboardCommaCtrlRuntime.resolveAndroidKeyCode(-0x2719, "5", "5"));
        assertEquals(KeyEvent.KEYCODE_DEL,
                GboardCommaCtrlRuntime.resolveAndroidKeyCode(KeyEvent.KEYCODE_DEL, null, null));
        assertEquals(KeyEvent.KEYCODE_SLASH,
                GboardCommaCtrlRuntime.resolveAndroidKeyCode(-0x2719, "/", "/"));
        assertEquals(0,
                GboardCommaCtrlRuntime.resolveAndroidKeyCode(-0x2712, null, null));
    }

    @Test
    public void sendControlChordEmitsBalancedCtrlDownKeyDownKeyUpCtrlUpSequence() {
        List<KeyEvent> recorded = new ArrayList<>();
        InputConnection connection = new BaseInputConnection(new View(context), false) {
            @Override
            public boolean sendKeyEvent(KeyEvent event) {
                recorded.add(event);
                return true;
            }
        };

        assertTrue(GboardCommaCtrlRuntime.sendControlChord(connection, KeyEvent.KEYCODE_Z, 1234L));
        assertEquals(4, recorded.size());

        assertEquals(KeyEvent.ACTION_DOWN, recorded.get(0).getAction());
        assertEquals(KeyEvent.KEYCODE_CTRL_LEFT, recorded.get(0).getKeyCode());

        assertEquals(KeyEvent.ACTION_DOWN, recorded.get(1).getAction());
        assertEquals(KeyEvent.KEYCODE_Z, recorded.get(1).getKeyCode());
        assertTrue(recorded.get(1).isCtrlPressed());

        assertEquals(KeyEvent.ACTION_UP, recorded.get(2).getAction());
        assertEquals(KeyEvent.KEYCODE_Z, recorded.get(2).getKeyCode());
        assertTrue(recorded.get(2).isCtrlPressed());

        assertEquals(KeyEvent.ACTION_UP, recorded.get(3).getAction());
        assertEquals(KeyEvent.KEYCODE_CTRL_LEFT, recorded.get(3).getKeyCode());
    }

    @Test
    public void commaKeyVisualSwitchesBetweenCommaAndActiveCtrlPill() {
        FrameLayout softKey = new FrameLayout(context);
        TextView primary = new TextView(context);
        primary.setId(GboardCommaCtrlReflectionHandles.PRIMARY_LABEL_VIEW_ID);
        primary.setText(",");
        primary.setTextColor(0xFFE8EAED);
        softKey.addView(primary);

        // Disarmed with hint
        GboardCommaCtrlRuntime.applyCommaVisualState(softKey, false, true);
        assertEquals(1f, primary.getAlpha(), 0.01f);
        View badge = softKey.findViewWithTag(GboardCommaCtrlRuntime.CTRL_BADGE_TAG);
        View hint = softKey.findViewWithTag(GboardCommaCtrlRuntime.CTRL_HINT_TAG);
        assertNotNull(badge);
        assertNotNull(hint);
        assertEquals(View.GONE, badge.getVisibility());
        assertEquals(View.VISIBLE, hint.getVisibility());

        // Armed: primary ',' fades out, CTRL pill becomes visible
        GboardCommaCtrlRuntime.applyCommaVisualState(softKey, true, true);
        assertEquals(0f, primary.getAlpha(), 0.01f);
        assertEquals(View.VISIBLE, badge.getVisibility());
        assertEquals(View.GONE, hint.getVisibility());

        // Window hide disarms CTRL state cleanly
        GboardCommaCtrlRuntime.setArmedForTest(true);
        assertTrue(GboardCommaCtrlRuntime.isCtrlArmed());
        GboardCommaCtrlRuntime.onWindowHidden(null);
        assertFalse(GboardCommaCtrlRuntime.isCtrlArmed());
    }

    @Test
    public void settingsScreenAndBackupCatalogAreWired() {
        GboardCommaCtrlSettingsFeature feature = new GboardCommaCtrlSettingsFeature(context);
        GboardPatchesSettingsTestHost host = new GboardPatchesSettingsTestHost(context);
        GboardPatchesSettingsContract.Screen screen = feature.buildScreen(host);

        assertNotNull(screen);
        assertEquals(2, screen.getSections().size());

        String exported = GboardPatchesBackupManager.exportBackup(context);
        assertTrue(GboardPatchesBackupManager.inspectBackup(exported).getModuleIds()
                .contains("gboard-patches.comma-ctrl-key"));
    }
}
