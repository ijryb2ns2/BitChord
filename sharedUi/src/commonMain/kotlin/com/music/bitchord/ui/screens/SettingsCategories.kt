package com.music.bitchord.ui.screens

import com.music.bitchord.sharedui.resources.*
import org.jetbrains.compose.resources.StringResource

/** One category of Settings, opened from its row on the main Settings page. */
enum class SettingsCategory(val title: StringResource) {

    DOWNLOADS(Res.string.downloads),
    PLAYBACK(Res.string.playback),
    CONTENT_PREFERENCES(Res.string.content_preferences),
    APPEARANCE(Res.string.appearance),
    PERFORMANCE(Res.string.performance),
    LOCAL_MUSIC(Res.string.local_music),
    STORAGE(Res.string.storage),
    NETWORK(Res.string.network),
    YOUR_DATA(Res.string.your_data),
    MISCELLANEOUS(Res.string.miscellaneous),
    LANGUAGE(Res.string.language),
    ;

}

/** The settings whose options are a page of their own — see [SettingsChoicePage]. */
enum class SettingsChoiceKind(val title: StringResource) {

    AUDIO_QUALITY_WIFI(Res.string.on_wifi),
    AUDIO_QUALITY_CELLULAR(Res.string.on_mobile_data),
    DOWNLOAD_QUALITY(Res.string.download_quality),
    AUTOMIX_PERFORMANCE(Res.string.automix_performance),
    BIT_PERFECT(Res.string.bit_perfect_output),
    FONT(Res.string.font),
}
