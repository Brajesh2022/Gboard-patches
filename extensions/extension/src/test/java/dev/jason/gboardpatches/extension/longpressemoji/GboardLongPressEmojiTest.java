package dev.jason.gboardpatches.extension.longpressemoji;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

@RunWith(RobolectricTestRunner.class)
public final class GboardLongPressEmojiTest {
    private Context context;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        GboardLongPressEmojiSettings.setEnabled(context, true);
        GboardLongPressEmojiSettings.setColorMode(
                context, GboardLongPressEmojiSettings.COLOR_MATERIAL_ACCENT);
        GboardLongPressEmojiSettings.setHintSize(
                context, GboardLongPressEmojiSettings.SIZE_MEDIUM);
        GboardLongPressEmojiSettings.resetDefaultMappings(context);
    }

    @Test
    public void defaultsCoverAllSixteenKeysAToMAndExcludeTopRowQToP() {
        GboardLongPressEmojiSettings.Snapshot snap = GboardLongPressEmojiSettings.snapshot(context);
        assertTrue(snap.enabled);
        assertEquals(16, snap.mappedKeyCount());

        for (String key : GboardLongPressEmojiSettings.ALL_KEYS) {
            assertNotNull("Expected default emoji for " + key, snap.emojiForLetter(key));
            assertEquals(snap.emojiForLetter(key), snap.emojiForLetter(key.toUpperCase()));
        }
        String[] topRow = {"q", "w", "e", "r", "t", "y", "u", "i", "o", "p"};
        for (String key : topRow) {
            assertFalse(GboardLongPressEmojiSettings.isSupportedKey(key));
            assertNull(snap.emojiForLetter(key));
        }
    }

    @Test
    public void customizeClearAndResetPersistAndBumpRevision() {
        int revBefore = GboardLongPressEmojiSettings.currentRevision();
        GboardLongPressEmojiSettings.setKeyEmoji(context, "a", "\uD83D\uDE80");
        assertTrue(GboardLongPressEmojiSettings.currentRevision() > revBefore);

        GboardLongPressEmojiSettings.Snapshot updated =
                GboardLongPressEmojiSettings.snapshot(context);
        assertEquals("\uD83D\uDE80", updated.emojiForLetter("a"));
        assertEquals("\uD83D\uDE80", updated.emojiForLetter("A"));

        GboardLongPressEmojiSettings.setKeyEmoji(context, "a", "");
        assertNull(GboardLongPressEmojiSettings.snapshot(context).emojiForLetter("a"));
        assertEquals(15, GboardLongPressEmojiSettings.snapshot(context).mappedKeyCount());

        GboardLongPressEmojiSettings.clearAllMappings(context);
        assertEquals(0, GboardLongPressEmojiSettings.snapshot(context).mappedKeyCount());

        GboardLongPressEmojiSettings.resetDefaultMappings(context);
        assertEquals(16, GboardLongPressEmojiSettings.snapshot(context).mappedKeyCount());
        assertEquals("\uD83D\uDE02", GboardLongPressEmojiSettings.snapshot(context).emojiForLetter("a"));
    }

    @Test
    public void disableStopsLookupWithoutLosingCustomMappings() {
        GboardLongPressEmojiSettings.setKeyEmoji(context, "f", "\uD83D\uDCAF");
        GboardLongPressEmojiSettings.setEnabled(context, false);

        GboardLongPressEmojiSettings.Snapshot disabled =
                GboardLongPressEmojiSettings.snapshot(context);
        assertFalse(disabled.enabled);
        assertNull(disabled.emojiForLetter("f"));
        assertEquals("\uD83D\uDCAF", disabled.rawEmojiForKey("f"));
    }

    @Test
    public void sanitizeEmojiPreservesSingleGraphemeClustersAndTrimsMultiples() {
        assertEquals("", GboardLongPressEmojiSettings.sanitizeEmoji(null));
        assertEquals("", GboardLongPressEmojiSettings.sanitizeEmoji("   "));
        assertEquals("\u2764\uFE0F", GboardLongPressEmojiSettings.sanitizeEmoji(" \u2764\uFE0F "));
        assertEquals("\uD83D\uDC4D\uD83C\uDFFD",
                GboardLongPressEmojiSettings.sanitizeEmoji("\uD83D\uDC4D\uD83C\uDFFD\uD83D\uDD25"));
        assertEquals("\uD83D\uDE02",
                GboardLongPressEmojiSettings.sanitizeEmoji("\uD83D\uDE02 hello world"));
    }

    @Test
    public void prependLabelsAndIconsPreserveAccentsAndQuickActions() {
        String[] existingLabels = {"\u00E0", "\u00E1", "\u00E2", null};
        String[] existingPayloads = {"\u00E0", "\u00E1", "\u00E2", null};
        String[] labels = GboardLongPressEmojiReflectionHandles.prependLabelsForTest(
                "\uD83D\uDE02", existingLabels, existingPayloads);
        assertArrayEquals(
                new String[]{"\uD83D\uDE02", "\u00E0", "\u00E1", "\u00E2", null},
                labels);

        int[] icons = GboardLongPressEmojiReflectionHandles.buildPrependedIcons(
                new int[]{0, 0, 0, 0x7f0804c1}, 4);
        assertArrayEquals(new int[]{0, 0, 0, 0, 0x7f0804c1}, icons);
    }

    @Test
    public void luminancePreservingTintRetainsFacialContrastOnDarkAndLightThemes() {
        // Synthetic two-tone emoji: bright yellow face (0,0) + dark brown eye (1,0) + transparent (2,0)
        Bitmap darkBmp = Bitmap.createBitmap(3, 1, Bitmap.Config.ARGB_8888);
        darkBmp.setPixel(0, 0, Color.argb(255, 255, 220, 60));
        darkBmp.setPixel(1, 0, Color.argb(255, 45, 30, 15));
        darkBmp.setPixel(2, 0, Color.TRANSPARENT);

        int darkAccent = Color.argb(224, 168, 199, 250);
        GboardLongPressEmojiHintRenderer.tintBitmapPreservingLuminance(darkBmp, darkAccent, true);

        int darkFace = darkBmp.getPixel(0, 0);
        int darkEye = darkBmp.getPixel(1, 0);
        assertEquals(0, Color.alpha(darkBmp.getPixel(2, 0)));
        assertTrue("Face should be brighter than eye on dark theme",
                GboardLongPressEmojiHintRenderer.perceptualLuminance(
                        Color.red(darkFace), Color.green(darkFace), Color.blue(darkFace))
                        > GboardLongPressEmojiHintRenderer.perceptualLuminance(
                        Color.red(darkEye), Color.green(darkEye), Color.blue(darkEye)) + 0.25f);
        assertTrue("Face should carry blue accent tint", Color.blue(darkFace) > Color.red(darkFace));

        Bitmap lightBmp = Bitmap.createBitmap(3, 1, Bitmap.Config.ARGB_8888);
        lightBmp.setPixel(0, 0, Color.argb(255, 255, 220, 60));
        lightBmp.setPixel(1, 0, Color.argb(255, 45, 30, 15));
        lightBmp.setPixel(2, 0, Color.TRANSPARENT);

        int lightAccent = Color.argb(224, 27, 110, 243);
        GboardLongPressEmojiHintRenderer.tintBitmapPreservingLuminance(lightBmp, lightAccent, false);

        int lightFace = lightBmp.getPixel(0, 0);
        int lightEye = lightBmp.getPixel(1, 0);
        assertEquals(0, Color.alpha(lightBmp.getPixel(2, 0)));
        assertNotEquals(lightFace, lightEye);
        assertTrue("Face should remain lighter than dark eye detail on light theme",
                GboardLongPressEmojiHintRenderer.perceptualLuminance(
                        Color.red(lightFace), Color.green(lightFace), Color.blue(lightFace))
                        > GboardLongPressEmojiHintRenderer.perceptualLuminance(
                        Color.red(lightEye), Color.green(lightEye), Color.blue(lightEye)) + 0.20f);
    }

    @Test
    public void keycapInsetsKeepEdgeKeyEmojiInsideVisibleKeycap() {
        // Case 1: 'L' key with wider SoftKeyView (162px) and inner keycap container (0..108px)
        FrameLayout edgeSoftKey = new FrameLayout(context);
        FrameLayout innerCap = new FrameLayout(context);
        TextView label = new TextView(context);
        label.setId(GboardLongPressEmojiReflectionHandles.PRIMARY_LABEL_VIEW_ID);
        label.setText("l");
        innerCap.addView(label);
        edgeSoftKey.addView(innerCap);

        edgeSoftKey.layout(0, 0, 162, 120);
        innerCap.layout(0, 4, 108, 116);
        label.layout(30, 20, 78, 90);

        int[] insets = GboardLongPressEmojiRuntime.computeKeycapTopEndInsets(
                edgeSoftKey, new View(context), 4, 6);
        assertEquals(8, insets[0]);   // 4px capTop + 4px baseTop
        assertEquals(60, insets[1]);  // (162 - 108) + 6px baseEnd

        // Case 2: 'L' key with flat hierarchy where primaryLabel is shifted left (centerX = 54)
        FrameLayout flatSoftKey = new FrameLayout(context);
        TextView flatLabel = new TextView(context);
        flatLabel.setId(GboardLongPressEmojiReflectionHandles.PRIMARY_LABEL_VIEW_ID);
        flatLabel.setText("l");
        flatSoftKey.addView(flatLabel);

        flatSoftKey.layout(0, 0, 162, 120);
        flatLabel.layout(34, 20, 74, 90); // centerX = 54 => inferred capRight = 108

        int[] flatInsets = GboardLongPressEmojiRuntime.computeKeycapTopEndInsets(
                flatSoftKey, new View(context), 4, 6);
        assertEquals(4, flatInsets[0]);
        assertEquals(60, flatInsets[1]); // (162 - 108) + 6px baseEnd
    }
}
