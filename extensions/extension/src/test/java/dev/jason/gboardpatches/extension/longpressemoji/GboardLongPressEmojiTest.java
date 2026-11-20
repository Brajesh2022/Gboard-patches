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

import java.util.Arrays;
import java.util.List;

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
    public void defaultsCoverAllSixteenKeysAToMWithBaseAndVariants() {
        GboardLongPressEmojiSettings.Snapshot snap = GboardLongPressEmojiSettings.snapshot(context);
        assertTrue(snap.enabled);
        assertEquals(16, snap.mappedKeyCount());

        for (String key : GboardLongPressEmojiSettings.ALL_KEYS) {
            GboardLongPressEmojiSettings.KeyMapping mapping = snap.mappingForLetter(key);
            assertNotNull("Expected default mapping for " + key, mapping);
            assertFalse("Expected non-empty base for " + key, mapping.base.isEmpty());
            assertFalse("Expected default variants for " + key, mapping.variants.isEmpty());
            assertEquals(mapping, snap.mappingForLetter(key.toUpperCase()));
        }

        // Spot-check curated base + variants including ZWJ sequences
        assertEquals(
                Arrays.asList("\uD83D\uDE2D", "\uD83E\uDD2A", "\uD83E\uDD7A", "\uD83D\uDE22"),
                snap.emojisForLetter("a"));
        assertEquals(
                Arrays.asList("\uD83D\uDE02", "\uD83E\uDD23", "\uD83D\uDE06", "\uD83D\uDE05"),
                snap.emojisForLetter("d"));
        assertEquals(
                Arrays.asList("\u2764\uFE0F", "\uD83D\uDC9A", "\uD83D\uDC9B", "\uD83D\uDC95", "\uD83D\uDC97"),
                snap.emojisForLetter("h"));
        assertEquals(
                Arrays.asList("\uD83D\uDC4D", "\uD83D\uDC4E", "\uD83D\uDE42\u200D\u2195\uFE0F", "\uD83D\uDD95"),
                snap.emojisForLetter("k"));
        assertEquals(
                Arrays.asList("\uD83D\uDE4F", "\uD83D\uDE45\u200D\u2642\uFE0F"),
                snap.emojisForLetter("n"));

        String[] topRow = {"q", "w", "e", "r", "t", "y", "u", "i", "o", "p"};
        for (String key : topRow) {
            assertFalse(GboardLongPressEmojiSettings.isSupportedKey(key));
            assertNull(snap.emojiForLetter(key));
            assertTrue(snap.emojisForLetter(key).isEmpty());
        }
    }

    @Test
    public void customizeVariantsClearAndResetPersistAndBumpRevision() {
        int revBefore = GboardLongPressEmojiSettings.currentRevision();
        GboardLongPressEmojiSettings.setKeyMapping(
                context, "a", "\uD83D\uDE80", "\uD83D\uDD25\u2728 \uD83D\uDE80 \uD83C\uDF89");
        assertTrue(GboardLongPressEmojiSettings.currentRevision() > revBefore);

        GboardLongPressEmojiSettings.Snapshot updated =
                GboardLongPressEmojiSettings.snapshot(context);
        // Base is deduplicated out of variants and adjacent emojis split cleanly
        assertEquals("\uD83D\uDE80", updated.emojiForLetter("a"));
        assertEquals(
                Arrays.asList("\uD83D\uDE80", "\uD83D\uDD25", "\u2728", "\uD83C\uDF89"),
                updated.emojisForLetter("A"));

        GboardLongPressEmojiSettings.setKeyMapping(context, "a", "", "");
        assertNull(GboardLongPressEmojiSettings.snapshot(context).emojiForLetter("a"));
        assertTrue(GboardLongPressEmojiSettings.snapshot(context).emojisForLetter("a").isEmpty());
        assertEquals(15, GboardLongPressEmojiSettings.snapshot(context).mappedKeyCount());

        GboardLongPressEmojiSettings.clearAllMappings(context);
        assertEquals(0, GboardLongPressEmojiSettings.snapshot(context).mappedKeyCount());

        GboardLongPressEmojiSettings.resetDefaultMappings(context);
        assertEquals(16, GboardLongPressEmojiSettings.snapshot(context).mappedKeyCount());
        assertEquals("\uD83D\uDE2D", GboardLongPressEmojiSettings.snapshot(context).emojiForLetter("a"));
    }

    @Test
    public void disableStopsLookupWithoutLosingCustomMappings() {
        GboardLongPressEmojiSettings.setKeyMapping(context, "f", "\uD83D\uDCAF", "\uD83D\uDD25");
        GboardLongPressEmojiSettings.setEnabled(context, false);

        GboardLongPressEmojiSettings.Snapshot disabled =
                GboardLongPressEmojiSettings.snapshot(context);
        assertFalse(disabled.enabled);
        assertNull(disabled.emojiForLetter("f"));
        assertTrue(disabled.emojisForLetter("f").isEmpty());
        assertEquals("\uD83D\uDCAF", disabled.rawEmojiForKey("f"));
        assertEquals(List.of("\uD83D\uDD25"), disabled.rawMappingForKey("f").variants);
    }

    @Test
    public void parseEmojiListPreservesZwjSkinTonesAndVariationSelectors() {
        assertEquals("", GboardLongPressEmojiSettings.sanitizeEmoji(null));
        assertEquals("", GboardLongPressEmojiSettings.sanitizeEmoji("   "));
        assertEquals("\u2764\uFE0F", GboardLongPressEmojiSettings.sanitizeEmoji(" \u2764\uFE0F "));
        assertEquals("\uD83D\uDC4D\uD83C\uDFFD",
                GboardLongPressEmojiSettings.sanitizeEmoji("\uD83D\uDC4D\uD83C\uDFFD\uD83D\uDD25"));

        List<String> parsed = GboardLongPressEmojiSettings.parseEmojiList(
                "\uD83D\uDE42\u200D\u2195\uFE0F\uD83D\uDE42\u200D\u2194\uFE0F "
                        + "\uD83D\uDE2E\u200D\uD83D\uDCA8,\uD83D\uDE36\u200D\uD83C\uDF2B\uFE0F "
                        + "\uD83D\uDE45\u200D\u2642\uFE0F");
        assertEquals(Arrays.asList(
                "\uD83D\uDE42\u200D\u2195\uFE0F",
                "\uD83D\uDE42\u200D\u2194\uFE0F",
                "\uD83D\uDE2E\u200D\uD83D\uDCA8",
                "\uD83D\uDE36\u200D\uD83C\uDF2B\uFE0F",
                "\uD83D\uDE45\u200D\u2642\uFE0F"), parsed);
    }

    @Test
    public void prependMultiEmojiLabelsAndIconsPreserveAccentsAndQuickActions() {
        List<String> emojis = Arrays.asList("\uD83D\uDE2D", "\uD83E\uDD2A", "\uD83E\uDD7A");
        String[] existingLabels = {"\u00E0", "\u00E1", "\u00E2", null};
        String[] existingPayloads = {"\u00E0", "\u00E1", "\u00E2", null};
        String[] labels = GboardLongPressEmojiReflectionHandles.prependLabelsForTest(
                emojis, existingLabels, existingPayloads);
        assertArrayEquals(
                new String[]{
                        "\uD83D\uDE2D", "\uD83E\uDD2A", "\uD83E\uDD7A",
                        "\u00E0", "\u00E1", "\u00E2", null
                },
                labels);

        int[] icons = GboardLongPressEmojiReflectionHandles.buildPrependedIcons(
                new int[]{0, 0, 0, 0x7f0804c1}, 4, emojis.size());
        assertArrayEquals(new int[]{0, 0, 0, 0, 0, 0, 0x7f0804c1}, icons);
    }

    @Test
    public void luminancePreservingTintRetainsFacialContrastOnDarkAndLightThemes() {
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
        assertEquals(8, insets[0]);
        assertEquals(60, insets[1]);

        FrameLayout flatSoftKey = new FrameLayout(context);
        TextView flatLabel = new TextView(context);
        flatLabel.setId(GboardLongPressEmojiReflectionHandles.PRIMARY_LABEL_VIEW_ID);
        flatLabel.setText("l");
        flatSoftKey.addView(flatLabel);

        flatSoftKey.layout(0, 0, 162, 120);
        flatLabel.layout(34, 20, 74, 90);

        int[] flatInsets = GboardLongPressEmojiRuntime.computeKeycapTopEndInsets(
                flatSoftKey, new View(context), 4, 6);
        assertEquals(4, flatInsets[0]);
        assertEquals(60, flatInsets[1]);
    }
}
