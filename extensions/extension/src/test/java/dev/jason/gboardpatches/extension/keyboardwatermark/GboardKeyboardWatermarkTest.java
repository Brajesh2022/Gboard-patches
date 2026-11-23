package dev.jason.gboardpatches.extension.keyboardwatermark;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.ByteArrayOutputStream;

import dev.jason.gboardpatches.extension.backuprestore.GboardPatchesBackupManager;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsTestHost;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class GboardKeyboardWatermarkTest {
    private Context context;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        GboardKeyboardWatermarkImages.resetCachesForTest();
    }

    @Test
    public void defaultsAreDisabledWithSubtleFadeAndKeysOnlyCoverage() {
        GboardKeyboardWatermarkSettings.Snapshot snap =
                GboardKeyboardWatermarkSettings.snapshot(context);

        assertFalse("Watermark must be OFF by default", snap.enabled);
        assertEquals(GboardKeyboardWatermarkSettings.SOURCE_SPIDEY, snap.imageSource);
        assertEquals(18, snap.opacityPercent);
        assertEquals(92, snap.scalePercent);
        assertEquals(0, snap.offsetXPercent);
        assertEquals(0, snap.offsetYPercent);
        assertEquals(0, snap.rotationDegrees);
        assertEquals(GboardKeyboardWatermarkSettings.TINT_AUTO, snap.tintMode);
        assertEquals(GboardKeyboardWatermarkSettings.BLEND_NORMAL, snap.blendMode);
        assertEquals(GboardKeyboardWatermarkSettings.COVERAGE_KEYS_ONLY, snap.coverageArea);
        assertFalse(snap.hasCustomImage());
    }

    @Test
    public void settingsClampBoundsPersistAndResetCleanly() {
        assertTrue(GboardKeyboardWatermarkSettings.setEnabled(context, true));
        assertTrue(GboardKeyboardWatermarkSettings.setOpacityPercent(context, 1));
        assertEquals(5, GboardKeyboardWatermarkSettings.snapshot(context).opacityPercent);
        assertTrue(GboardKeyboardWatermarkSettings.setOpacityPercent(context, 150));
        assertEquals(100, GboardKeyboardWatermarkSettings.snapshot(context).opacityPercent);

        assertTrue(GboardKeyboardWatermarkSettings.setScalePercent(context, 5));
        assertEquals(20, GboardKeyboardWatermarkSettings.snapshot(context).scalePercent);
        assertTrue(GboardKeyboardWatermarkSettings.setScalePercent(context, 300));
        assertEquals(180, GboardKeyboardWatermarkSettings.snapshot(context).scalePercent);

        assertTrue(GboardKeyboardWatermarkSettings.setOffsetXPercent(context, -99));
        assertEquals(-50, GboardKeyboardWatermarkSettings.snapshot(context).offsetXPercent);
        assertTrue(GboardKeyboardWatermarkSettings.setOffsetYPercent(context, 88));
        assertEquals(50, GboardKeyboardWatermarkSettings.snapshot(context).offsetYPercent);

        assertTrue(GboardKeyboardWatermarkSettings.setRotationDegrees(context, 270));
        assertEquals(180, GboardKeyboardWatermarkSettings.snapshot(context).rotationDegrees);

        assertTrue(GboardKeyboardWatermarkSettings.setCustomTintHex(context, "e53935"));
        GboardKeyboardWatermarkSettings.Snapshot custom =
                GboardKeyboardWatermarkSettings.snapshot(context);
        assertEquals(GboardKeyboardWatermarkSettings.TINT_CUSTOM, custom.tintMode);
        assertEquals("#E53935", custom.customTintHex);

        assertTrue(GboardKeyboardWatermarkSettings.setBlendMode(
                context, GboardKeyboardWatermarkSettings.BLEND_SCREEN));
        assertEquals(GboardKeyboardWatermarkSettings.BLEND_SCREEN,
                GboardKeyboardWatermarkSettings.snapshot(context).blendMode);
        assertEquals(GboardKeyboardWatermarkSettings.BLEND_NORMAL,
                GboardKeyboardWatermarkSettings.normalizeBlendMode("invalid_mode"));

        assertTrue(GboardKeyboardWatermarkSettings.setCoverageArea(
                context, GboardKeyboardWatermarkSettings.COVERAGE_FULL_KEYBOARD));
        assertEquals(
                GboardKeyboardWatermarkSettings.COVERAGE_FULL_KEYBOARD,
                GboardKeyboardWatermarkSettings.snapshot(context).coverageArea);

        assertTrue(GboardKeyboardWatermarkSettings.resetAppearanceDefaults(context));
        GboardKeyboardWatermarkSettings.Snapshot reset =
                GboardKeyboardWatermarkSettings.snapshot(context);
        assertTrue("Reset appearance should keep master toggle state", reset.enabled);
        assertEquals(18, reset.opacityPercent);
        assertEquals(92, reset.scalePercent);
        assertEquals(0, reset.offsetXPercent);
        assertEquals(0, reset.offsetYPercent);
        assertEquals(0, reset.rotationDegrees);
        assertEquals(GboardKeyboardWatermarkSettings.TINT_AUTO, reset.tintMode);
        assertEquals(GboardKeyboardWatermarkSettings.BLEND_NORMAL, reset.blendMode);
        assertEquals(GboardKeyboardWatermarkSettings.COVERAGE_KEYS_ONLY, reset.coverageArea);
    }

    @Test
    public void customImageImportRoundTripsAndDrawsCleanly() throws Exception {
        Bitmap sample = Bitmap.createBitmap(64, 96, Bitmap.Config.ARGB_8888);
        sample.eraseColor(Color.WHITE);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertTrue(sample.compress(Bitmap.CompressFormat.PNG, 100, out));
        sample.recycle();

        String encoded = GboardKeyboardWatermarkImages.importImage(out.toByteArray());
        assertNotNull(encoded);
        assertFalse(encoded.isEmpty());

        assertTrue(GboardKeyboardWatermarkSettings.setCustomImage(context, encoded));
        GboardKeyboardWatermarkSettings.Snapshot snap =
                GboardKeyboardWatermarkSettings.snapshot(context);
        assertTrue(snap.hasCustomImage());
        assertTrue(snap.usesCustomImage());

        Bitmap decoded = GboardKeyboardWatermarkImages.resolveBitmap(context, snap);
        assertNotNull(decoded);
        assertEquals(64, decoded.getWidth());
        assertEquals(96, decoded.getHeight());

        GboardKeyboardWatermarkDrawable drawable = new GboardKeyboardWatermarkDrawable();
        drawable.setBounds(0, 0, 320, 180);
        drawable.update(context, decoded, snap, true);
        assertTrue(drawable.isTintEnabled());
        assertEquals(GboardKeyboardWatermarkSettings.AUTO_DARK_SURFACE_COLOR,
                drawable.getResolvedTintColor());

        Bitmap target = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(target);
        for (String blendMode : new String[] {
                GboardKeyboardWatermarkSettings.BLEND_NORMAL,
                GboardKeyboardWatermarkSettings.BLEND_SCREEN,
                GboardKeyboardWatermarkSettings.BLEND_OVERLAY,
                GboardKeyboardWatermarkSettings.BLEND_SOFT_LIGHT,
                GboardKeyboardWatermarkSettings.BLEND_MULTIPLY,
                GboardKeyboardWatermarkSettings.BLEND_PLUS
        }) {
            assertTrue(GboardKeyboardWatermarkSettings.setBlendMode(context, blendMode));
            drawable.update(context, decoded,
                    GboardKeyboardWatermarkSettings.snapshot(context), true);
            drawable.draw(canvas);
        }
        target.recycle();

        // Light keyboard switches Auto tint to charcoal
        drawable.update(context, decoded, snap, false);
        assertEquals(GboardKeyboardWatermarkSettings.AUTO_LIGHT_SURFACE_COLOR,
                drawable.getResolvedTintColor());

        // Original mode disables tint color filter
        assertTrue(GboardKeyboardWatermarkSettings.setTintMode(
                context, GboardKeyboardWatermarkSettings.TINT_ORIGINAL));
        drawable.update(context, decoded, GboardKeyboardWatermarkSettings.snapshot(context), true);
        assertFalse(drawable.isTintEnabled());

        // Removing custom image reverts source to Spidey
        assertTrue(GboardKeyboardWatermarkSettings.removeCustomImage(context));
        GboardKeyboardWatermarkSettings.Snapshot afterRemove =
                GboardKeyboardWatermarkSettings.snapshot(context);
        assertFalse(afterRemove.hasCustomImage());
        assertEquals(GboardKeyboardWatermarkSettings.SOURCE_SPIDEY, afterRemove.imageSource);
    }

    @Test
    public void runtimeTargetsKeysAreaOrFullKeyboardAndDetachesWhenDisabled() throws Exception {
        Bitmap sample = Bitmap.createBitmap(48, 64, Bitmap.Config.ARGB_8888);
        sample.eraseColor(Color.WHITE);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        sample.compress(Bitmap.CompressFormat.PNG, 100, out);
        sample.recycle();
        String encoded = GboardKeyboardWatermarkImages.importImage(out.toByteArray());
        assertTrue(GboardKeyboardWatermarkSettings.setCustomImage(context, encoded));

        FrameLayout decor = new FrameLayout(context);
        FrameLayout keyboardRoot = new FrameLayout(context);
        keyboardRoot.setTag(".keyboard-base-area.keyboard-outline");
        FrameLayout keyboardBody = new FrameLayout(context);
        keyboardBody.setTag(".keyboard-body-area.keyboard-outline-bottom");
        TextView keyLabel = new TextView(context);
        keyLabel.setText("Q");
        keyLabel.setTextColor(0xFFE8EAED); // bright text => dark keyboard
        keyboardBody.addView(keyLabel);
        keyboardRoot.addView(keyboardBody);
        decor.addView(keyboardRoot);

        decor.layout(0, 0, 1080, 900);
        keyboardRoot.layout(0, 0, 1080, 800);
        keyboardBody.layout(0, 120, 1080, 800);
        keyLabel.layout(0, 0, 100, 100);

        GboardKeyboardWatermarkRuntime.WindowState state =
                new GboardKeyboardWatermarkRuntime.WindowState();

        // Still disabled by default: must not attach
        assertFalse(GboardKeyboardWatermarkRuntime.applyToViewTree(
                decor, context, GboardKeyboardWatermarkSettings.snapshot(context), state));
        assertNull(state.attachedTarget);

        // Enable in keys_only mode: attaches to keyboardBody and detects dark surface
        assertTrue(GboardKeyboardWatermarkSettings.setEnabled(context, true));
        assertTrue(GboardKeyboardWatermarkRuntime.applyToViewTree(
                decor, context, GboardKeyboardWatermarkSettings.snapshot(context), state));
        assertNotNull(state.attachedTarget);
        assertSame(keyboardBody, state.attachedTarget.get());
        assertTrue(state.darkKeyboard);

        // Switch to full_keyboard mode: moves overlay to keyboardRoot
        assertTrue(GboardKeyboardWatermarkSettings.setCoverageArea(
                context, GboardKeyboardWatermarkSettings.COVERAGE_FULL_KEYBOARD));
        assertTrue(GboardKeyboardWatermarkRuntime.applyToViewTree(
                decor, context, GboardKeyboardWatermarkSettings.snapshot(context), state));
        assertSame(keyboardRoot, state.attachedTarget.get());

        // Disable again: detaches cleanly
        assertTrue(GboardKeyboardWatermarkSettings.setEnabled(context, false));
        assertFalse(GboardKeyboardWatermarkRuntime.applyToViewTree(
                decor, context, GboardKeyboardWatermarkSettings.snapshot(context), state));
        assertNull(state.attachedTarget);
    }

    @Test
    public void settingsScreenAndBackupCatalogAreWired() {
        GboardKeyboardWatermarkSettingsFeature feature =
                new GboardKeyboardWatermarkSettingsFeature(context);
        GboardPatchesSettingsTestHost host = new GboardPatchesSettingsTestHost(context);
        GboardPatchesSettingsContract.Screen screen = feature.buildScreen(host);

        assertNotNull(screen);
        assertEquals(4, screen.getSections().size());
        GboardPatchesSettingsContract.Row previewRow =
                screen.getSections().get(1).getItems().get(0);
        assertTrue(previewRow instanceof GboardPatchesSettingsContract.CustomViewRow);
        View previewView = ((GboardPatchesSettingsContract.CustomViewRow) previewRow)
                .getViewFactory().create(host);
        assertNotNull(previewView);

        String exported = GboardPatchesBackupManager.exportBackup(context);
        assertTrue(GboardPatchesBackupManager.inspectBackup(exported).getModuleIds()
                .contains("gboard-patches.keyboard-watermark"));
    }
}
