package com.music.bitchord.ui.components

import com.music.bitchord.data.LocaleTags
import com.music.bitchord.sharedui.resources.Res
import com.music.bitchord.sharedui.resources.english
import com.music.bitchord.sharedui.resources.spanish
import com.music.bitchord.sharedui.resources.french
import com.music.bitchord.sharedui.resources.german
import com.music.bitchord.sharedui.resources.polish
import com.music.bitchord.sharedui.resources.portuguese
import com.music.bitchord.sharedui.resources.indonesian
import com.music.bitchord.sharedui.resources.hindi
import com.music.bitchord.sharedui.resources.japanese
import com.music.bitchord.sharedui.resources.russian
import com.music.bitchord.sharedui.resources.chinese_simplified
import com.music.bitchord.sharedui.resources.chinese_traditional
import com.music.bitchord.sharedui.resources.hebrew
import com.music.bitchord.sharedui.resources.italian
import com.music.bitchord.sharedui.resources.turkish
import com.music.bitchord.sharedui.resources.thai
import com.music.bitchord.sharedui.resources.vietnamese
import com.music.bitchord.sharedui.resources.korean
import com.music.bitchord.sharedui.resources.swedish
import com.music.bitchord.sharedui.resources.persian
import org.jetbrains.compose.resources.StringResource

data class AppLanguage(val tag: String, val nameRes: StringResource)

val SUPPORTED_LANGUAGES = listOf(
    AppLanguage("en", Res.string.english),
    AppLanguage("es", Res.string.spanish),
    AppLanguage("fr", Res.string.french),
    AppLanguage("de", Res.string.german),
    AppLanguage("pl", Res.string.polish),
    AppLanguage("pt", Res.string.portuguese),
    AppLanguage("id", Res.string.indonesian),
    AppLanguage("hi", Res.string.hindi),
    AppLanguage("ja", Res.string.japanese),
    AppLanguage("ru", Res.string.russian),
    AppLanguage("zh-CN", Res.string.chinese_simplified),
    AppLanguage("zh-TW", Res.string.chinese_traditional),
    AppLanguage("he", Res.string.hebrew),
    AppLanguage("it", Res.string.italian),
    AppLanguage("tr", Res.string.turkish),
    AppLanguage("th", Res.string.thai),
    AppLanguage("vi", Res.string.vietnamese),
    AppLanguage("ko", Res.string.korean),
    AppLanguage("sv", Res.string.swedish),
    AppLanguage("fa", Res.string.persian),
)

fun languageDisplayNameRes(languageTag: String): StringResource {
    val norm = com.music.bitchord.data.LocaleTags.normalizeAppTag(languageTag)
    return SUPPORTED_LANGUAGES.firstOrNull {
        com.music.bitchord.data.LocaleTags.normalizeAppTag(it.tag) == norm
    }?.nameRes ?: Res.string.english
}
