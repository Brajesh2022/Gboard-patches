package dev.jason.gboardpatches.patches.gboard.features.commactrl

import dev.jason.gboardpatches.patches.gboard.shared.GboardSoftKeyFamilyFeature
import dev.jason.gboardpatches.patches.gboard.shared.gboardSoftKeyFamilyFeaturePatch

internal val gboardCommaCtrlKeySoftKeyPatch = gboardSoftKeyFamilyFeaturePatch(
    description = "在 SoftKeyView bind 前後將逗號鍵長按替換為單次 CTRL 修飾鍵並更新按鍵外觀。",
    feature = GboardSoftKeyFamilyFeature.COMMA_CTRL_KEY,
)
