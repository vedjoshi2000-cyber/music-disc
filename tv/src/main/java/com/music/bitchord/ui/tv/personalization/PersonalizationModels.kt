package com.music.bitchord.ui.tv.personalization

import androidx.annotation.StringRes
import com.music.bitchord.R

enum class AppThemeOption(
    val id: String,
    @StringRes val title: Int,
    @StringRes val description: Int,
) {
    DYNAMIC_ARTWORK(
        id = "dynamic_artwork",
        title = R.string.tv_theme_artwork,
        description = R.string.tv_theme_artwork_detail,
    ),
    MIDNIGHT(
        id = "midnight",
        title = R.string.tv_theme_midnight,
        description = R.string.tv_theme_midnight_detail,
    ),
    PURE_BLACK(
        id = "pure_black",
        title = R.string.tv_theme_black,
        description = R.string.tv_theme_black_detail,
    );

    companion object {
        fun fromId(id: String?): AppThemeOption = when (id?.lowercase()) {
            "midnight" -> MIDNIGHT
            "pure_black", "oled" -> PURE_BLACK
            else -> DYNAMIC_ARTWORK
        }
    }
}
