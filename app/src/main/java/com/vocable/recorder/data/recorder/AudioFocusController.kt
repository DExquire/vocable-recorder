package com.vocable.recorder.data.recorder

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/** Normalised audio-focus transitions. */
enum class AudioFocusChange {
    /** Someone took focus for a while - a call, an alarm, the assistant. */
    LostTransient,

    /** Focus is gone for good. */
    LostPermanent,

    Gained,
}

/**
 * Which kind of focus to ask for. Capture wants other apps silent; playback is
 * happy to yield politely.
 */
enum class AudioFocusProfile {
    Capture,
    Playback,
}

/**
 * Wraps [AudioManager] focus handling.
 *
 * While capturing, Vocable asks for `AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE`: other
 * apps should be silent rather than ducked, and we want to be told the moment
 * anything else needs the audio path. Playback asks for the ordinary transient
 * gain instead.
 *
 * Not a singleton on purpose: capture and playback each hold their own request,
 * so pausing playback cannot abandon the recorder's focus.
 *
 * Audio focus - not `READ_PHONE_STATE` - is how an incoming call is detected.
 * The telephony callbacks need a permission users are right to refuse, they do
 * not fire for VoIP calls at all, and they say nothing about alarms or the
 * assistant. Focus loss covers all of those with no permission.
 */
class AudioFocusController @Inject constructor(
    @ApplicationContext context: Context,
) {

    private val audioManager: AudioManager? =
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private var request: AudioFocusRequest? = null
    private var callback: ((AudioFocusChange) -> Unit)? = null

    private val listener = AudioManager.OnAudioFocusChangeListener { change ->
        val mapped = when (change) {
            AudioManager.AUDIOFOCUS_GAIN,
            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT,
            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE,
            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,
            -> AudioFocusChange.Gained

            AudioManager.AUDIOFOCUS_LOSS -> AudioFocusChange.LostPermanent

            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            // We are capturing, not playing: ducking is meaningless, so a
            // "can duck" loss is treated as a plain transient loss.
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK,
            -> AudioFocusChange.LostTransient

            else -> null
        }
        mapped?.let { callback?.invoke(it) }
    }

    /** Returns true when focus was granted. */
    fun acquire(
        profile: AudioFocusProfile = AudioFocusProfile.Capture,
        onChange: (AudioFocusChange) -> Unit,
    ): Boolean {
        val manager = audioManager ?: return false
        callback = onChange

        // Already holding focus: re-requesting would be a no-op, and building a
        // second request would leak the first one's listener registration.
        if (request != null) return true

        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()

        val gain = when (profile) {
            AudioFocusProfile.Capture -> AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE
            AudioFocusProfile.Playback -> AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
        }

        val focusRequest = AudioFocusRequest
            .Builder(gain)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener(listener)
            // We handle interruptions ourselves rather than being auto-paused,
            // because pausing an encoder is not the same as pausing playback.
            .setWillPauseWhenDucked(false)
            .setAcceptsDelayedFocusGain(false)
            .build()

        request = focusRequest
        val result = manager.requestAudioFocus(focusRequest)
        if (result != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            request = null
            return false
        }
        return true
    }

    fun abandon() {
        val manager = audioManager
        val focusRequest = request
        request = null
        callback = null
        if (manager != null && focusRequest != null) {
            manager.abandonAudioFocusRequest(focusRequest)
        }
    }
}
