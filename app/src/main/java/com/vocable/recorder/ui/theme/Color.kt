package com.vocable.recorder.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Vocable's palette.
 *
 * Built around one idea: the app is a quiet, warm sheet of paper that a bright
 * electric signal is drawn onto. Neutrals are warm (a touch of red in the light
 * surfaces, a touch of violet in the dark ones) so the saturated indigo reads as
 * a deliberate accent rather than as "the default Compose purple", and the
 * recording state gets its own dedicated red that is deliberately *not* the
 * error colour - recording is not a failure.
 *
 * Every role is written out. Dynamic colour is off by default (see [VocableTheme])
 * because a utility app with one strong brand accent loses more from being
 * recoloured by the wallpaper than it gains.
 */

// ---- Brand ---------------------------------------------------------------

internal val IndigoP40 = Color(0xFF5B46E8)
internal val IndigoP30 = Color(0xFF4231CF)
internal val IndigoP20 = Color(0xFF2A1A7A)
internal val IndigoP10 = Color(0xFF1A0A66)
internal val IndigoP80 = Color(0xFFC4BBFF)
internal val IndigoP90 = Color(0xFFE4DFFF)
internal val IndigoP95 = Color(0xFFF2EFFF)

internal val TealS40 = Color(0xFF00897A)
internal val TealS20 = Color(0xFF005046)
internal val TealS10 = Color(0xFF002721)
internal val TealS80 = Color(0xFF6FD9C6)
internal val TealS90 = Color(0xFFB9F2E7)

internal val ClayT40 = Color(0xFFB2601A)
internal val ClayT20 = Color(0xFF8B4600)
internal val ClayT10 = Color(0xFF341100)
internal val ClayT80 = Color(0xFFFFB77C)
internal val ClayT90 = Color(0xFFFFDCC2)

// ---- Neutrals ------------------------------------------------------------

internal val PaperN99 = Color(0xFFFCFAF8)
internal val PaperN98 = Color(0xFFF8F5F2)
internal val PaperN96 = Color(0xFFF2EEEB)
internal val PaperN94 = Color(0xFFECE7E4)
internal val PaperN92 = Color(0xFFE6E1DE)
internal val PaperN90 = Color(0xFFE0DAD6)
internal val PaperN100 = Color(0xFFFFFFFF)

internal val InkN4 = Color(0xFF0A0910)
internal val InkN6 = Color(0xFF0F0E15)
internal val InkN10 = Color(0xFF17161F)
internal val InkN12 = Color(0xFF1B1A24)
internal val InkN17 = Color(0xFF26242F)
internal val InkN22 = Color(0xFF312F3A)
internal val InkN24 = Color(0xFF353340)
internal val InkN30 = Color(0xFF48455A)
internal val InkN90 = Color(0xFFE6E1EC)
internal val InkN95 = Color(0xFFF4EFF7)

internal val OutlineLight = Color(0xFF79768B)
internal val OutlineVariantLight = Color(0xFFCAC6D6)
internal val OutlineDark = Color(0xFF948FA4)

internal val SurfaceVariantLight = Color(0xFFE6E1EC)
internal val OnSurfaceVariantLight = Color(0xFF48455A)
internal val OnSurfaceLight = Color(0xFF1B1A22)

// ---- Error ---------------------------------------------------------------

internal val ErrorLight = Color(0xFFBA1A1A)
internal val ErrorContainerLight = Color(0xFFFFDAD6)
internal val OnErrorContainerLight = Color(0xFF410002)
internal val ErrorDark = Color(0xFFFFB4AB)
internal val OnErrorDark = Color(0xFF690005)
internal val ErrorContainerDark = Color(0xFF93000A)

// ---- Extended (not part of Material's role set) ---------------------------

/** Recording red. Separate from `error` on purpose. */
internal val RecordLight = Color(0xFFE03E52)
internal val RecordDark = Color(0xFFFF7A8A)
internal val RecordContainerLight = Color(0xFFFFE0E3)
internal val RecordContainerDark = Color(0xFF5E1420)

/** Waveform gradient, bottom-to-top. */
internal val WaveStartLight = Color(0xFF5B46E8)
internal val WaveEndLight = Color(0xFF00BFA1)
internal val WaveStartDark = Color(0xFF8E7DFF)
internal val WaveEndDark = Color(0xFF4FE3C6)

/** Pro / paywall accent. */
internal val ProLight = Color(0xFF8A5A00)
internal val ProContainerLight = Color(0xFFFFE1A8)
internal val ProDark = Color(0xFFFFCF70)
internal val ProContainerDark = Color(0xFF4A3100)
