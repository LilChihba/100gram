package org.telegram.tasks.localization

/** Additional string-only resources owned by 100gram. Keep this explicit: arbitrary
 * values files may contain styles, non-language qualifiers or Android-only strings. */
object HundredGramLocalizationInputs {
    val splitNames = setOf(
        "hg_plugins.xml",
        "hundredgram_appearance.xml",
        "hundredgram_widgets.xml",
        "hundredgram_brand.xml",
        "hundredgram_drafts.xml",
        "hundredgram_hub.xml",
        "hundredgram_login_diagnostic.xml",
        "hundredgram_profile.xml",
        "plugin_ui.xml",
        "ui_navigation.xml"
    )

    val defaultPatterns = splitNames
    val localizedPatterns = splitNames.map { "values-*/$it" }

    fun isSplit(file: java.io.File): Boolean = file.name in splitNames
}
