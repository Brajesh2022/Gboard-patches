package dev.jason.gboardpatches.patches.gboard.features.longpressemoji

import dev.jason.gboardpatches.patches.gboard.shared.GboardSoftKeyFamilyFeature
import dev.jason.gboardpatches.patches.gboard.shared.gboardSoftKeyFamilyFeaturePatch

internal val gboardLongPressEmojiSoftKeyPatch = gboardSoftKeyFamilyFeaturePatch(
    description = "在 SoftKeyView bind 前後套用 A-M 長按表情符號與按鍵右上角主題提示。",
    feature = GboardSoftKeyFamilyFeature.LONG_PRESS_EMOJI_KEYS,
)
