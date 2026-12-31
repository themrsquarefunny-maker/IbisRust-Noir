package com.ibisrust.noir.ui

/**
 * Brush tip styles available in the Brush tool. Native IDs match the tool
 * constants in raster.h (0 = soft round, 1 = hard round, 6..9 = presets).
 * Eraser (2) and shape IDs (3..5) are not brush styles.
 */
enum class BrushStyle(val label: String, val nativeId: Int, val description: String) {
    SOFT_ROUND("Soft", 0, "Soft round tip with feathered edges"),
    HARD_ROUND("Hard", 1, "Hard round tip with crisp edges"),
    MARKER("Marker", 6, "Angled flat chisel tip"),
    AIRBRUSH("Airbrush", 7, "Very soft fading spray tip"),
    CALLIGRAPHY("Calligraphy", 8, "Broad-edge nib, thick and thin by angle"),
    CHARCOAL("Charcoal", 9, "Dry textured grain");

    companion object {
        fun fromNativeId(id: Int): BrushStyle = values().firstOrNull { it.nativeId == id } ?: SOFT_ROUND
    }
}
