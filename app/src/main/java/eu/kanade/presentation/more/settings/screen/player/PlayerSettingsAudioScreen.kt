package eu.kanade.presentation.more.settings.screen.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import eu.kanade.presentation.more.settings.Preference
import eu.kanade.presentation.more.settings.screen.SearchableSettings
import eu.kanade.tachiyomi.ui.player.settings.AudioChannels
import eu.kanade.tachiyomi.ui.player.settings.AudioPreferences
import kotlinx.collections.immutable.toImmutableMap
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.collectAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.Locale
import java.util.MissingResourceException

object PlayerSettingsAudioScreen : SearchableSettings {

    @ReadOnlyComposable
    @Composable
    override fun getTitleRes() = MR.strings.pref_player_audio

    @Composable
    override fun getPreferences(): List<Preference> {
        val audioPreferences = remember { Injekt.get<AudioPreferences>() }

        val prefLangs = audioPreferences.preferredAudioLanguages()
        val pitchCorrection = audioPreferences.enablePitchCorrection()
        val audioChannels = audioPreferences.audioChannels()
        val boostCappreference = audioPreferences.volumeBoostCap()
        val boostCap by boostCappreference.collectAsState()
        val condenserPaddingPref = audioPreferences.condenserPaddingMillis()
        val condenserPadding by condenserPaddingPref.collectAsState()
        val condenserMergeGapPref = audioPreferences.condenserMergeGapMillis()
        val condenserMergeGap by condenserMergeGapPref.collectAsState()
        val condenserBitratePref = audioPreferences.condenserBitrateKbps()

        return listOf(
            Preference.PreferenceItem.EditTextInfoPreference(
                preference = prefLangs,
                dialogSubtitle = stringResource(MR.strings.pref_player_audio_lang_info),
                title = stringResource(MR.strings.pref_player_audio_lang),
                validate = { pref ->
                    val langs = pref.split(",").filter(String::isNotEmpty).map(String::trim)
                    langs.forEach {
                        try {
                            val locale = Locale(it)
                            if (locale.isO3Language == locale.language &&
                                locale.language == locale.getDisplayName(Locale.ENGLISH)
                            ) {
                                throw MissingResourceException("", "", "")
                            }
                        } catch (_: MissingResourceException) {
                            return@EditTextInfoPreference false
                        }
                    }

                    true
                },
                errorMessage = { pref ->
                    val langs = pref.split(",").filter(String::isNotEmpty).map(String::trim)
                    langs.forEach {
                        try {
                            val locale = Locale(it)
                            if (locale.isO3Language == locale.language &&
                                locale.language == locale.getDisplayName(Locale.ENGLISH)
                            ) {
                                throw MissingResourceException("", "", "")
                            }
                        } catch (_: MissingResourceException) {
                            return@EditTextInfoPreference stringResource(
                                MR.strings.pref_player_subtitle_invalid_lang,
                                it,
                            )
                        }
                    }
                    ""
                },
            ),
            Preference.PreferenceItem.SwitchPreference(
                preference = pitchCorrection,
                title = stringResource(MR.strings.pref_player_audio_pitch_correction),
                subtitle = stringResource(MR.strings.pref_player_audio_pitch_correction_summary),
            ),
            Preference.PreferenceItem.ListPreference(
                preference = audioChannels,
                title = stringResource(MR.strings.pref_player_audio_channels),
                entries = AudioChannels.entries.associateWith {
                    stringResource(it.titleRes)
                }.toImmutableMap(),
            ),
            Preference.PreferenceItem.SliderPreference(
                value = boostCap,
                title = stringResource(MR.strings.pref_player_audio_boost_cap),
                subtitle = boostCap.toString(),
                valueRange = 0..200,
                onValueChanged = {
                    boostCappreference.set(it)
                    true
                },
            ),
            Preference.PreferenceGroup(
                title = stringResource(MR.strings.pref_condenser_header),
                preferenceItems = kotlinx.collections.immutable.persistentListOf(
                    Preference.PreferenceItem.SliderPreference(
                        value = condenserPadding,
                        title = stringResource(MR.strings.pref_condenser_padding),
                        subtitle = stringResource(MR.strings.pref_condenser_padding_summary, condenserPadding),
                        valueRange = 0..1000,
                        onValueChanged = {
                            condenserPaddingPref.set((it / 50) * 50)
                            true
                        },
                    ),
                    Preference.PreferenceItem.SliderPreference(
                        value = condenserMergeGap,
                        title = stringResource(MR.strings.pref_condenser_merge_gap),
                        subtitle = stringResource(MR.strings.pref_condenser_merge_gap_summary, condenserMergeGap),
                        valueRange = 0..2000,
                        onValueChanged = {
                            condenserMergeGapPref.set((it / 100) * 100)
                            true
                        },
                    ),
                    Preference.PreferenceItem.ListPreference(
                        preference = condenserBitratePref,
                        title = stringResource(MR.strings.pref_condenser_bitrate),
                        entries = mapOf(
                            64 to "64 kbps",
                            96 to "96 kbps",
                            128 to "128 kbps",
                        ).toImmutableMap(),
                    ),
                ),
            ),
        )
    }
}
