package com.vocable.recorder.domain.recorder

import com.vocable.recorder.domain.model.PauseCause
import com.vocable.recorder.domain.model.RecorderPhase

/**
 * Inputs the capture pipeline can receive. Everything that can change the
 * recorder's phase goes through here - user taps, audio-focus callbacks,
 * the duration cap and hardware failures alike.
 */
sealed interface RecorderInput {
    data class Start(val maxDurationMs: Long?) : RecorderInput
    data object PauseByUser : RecorderInput
    data object ResumeByUser : RecorderInput
    data object Stop : RecorderInput
    data object Cancel : RecorderInput

    /** Transient audio-focus loss: incoming call, alarm, assistant. */
    data object FocusLostTransient : RecorderInput

    /** Permanent audio-focus loss: another app took the mic for good. */
    data object FocusLostPermanent : RecorderInput

    data object FocusRegained : RecorderInput
    data object DurationLimitReached : RecorderInput
    data class Failure(val reason: String) : RecorderInput
}

/**
 * Side effects the machine asks for. The machine itself touches no Android API,
 * which is what makes the whole transition table unit-testable.
 */
sealed interface RecorderAction {
    data class BeginCapture(val maxDurationMs: Long?) : RecorderAction
    data object PauseCapture : RecorderAction
    data object ResumeCapture : RecorderAction

    /** Tear down the encoder. [save] false discards the partial file. */
    data class EndCapture(val save: Boolean) : RecorderAction

    data object AcquireAudioFocus : RecorderAction
    data object ReleaseAudioFocus : RecorderAction

    data class NotifyDurationLimitReached(val limitMs: Long) : RecorderAction
    data class NotifyFailure(val reason: String) : RecorderAction
}

data class RecorderMachineState(
    val phase: RecorderPhase = RecorderPhase.Idle,
    val maxDurationMs: Long? = null,
    /** True when focus was lost and has not come back; resume must re-request. */
    val focusLost: Boolean = false,
) {
    val pauseCause: PauseCause? get() = (phase as? RecorderPhase.Paused)?.cause
}

data class RecorderTransition(
    val state: RecorderMachineState,
    val actions: List<RecorderAction>,
) {
    val changed: Boolean get() = actions.isNotEmpty()
}

/**
 * Pure transition table for the recorder.
 *
 * Rules worth stating out loud, because they are the ones that go wrong:
 *  - A capture paused by an interruption resumes itself when focus comes back.
 *    A capture paused by the user never does.
 *  - Every input is accepted in every state. Illegal combinations are no-ops
 *    rather than exceptions, because audio-focus callbacks and notification
 *    buttons both arrive late and out of order in the real world.
 *  - Stop always saves; Cancel and Failure always discard.
 */
object RecorderStateMachine {

    fun reduce(state: RecorderMachineState, input: RecorderInput): RecorderTransition =
        when (input) {
            is RecorderInput.Start -> onStart(state, input)
            RecorderInput.PauseByUser -> onPauseByUser(state)
            RecorderInput.ResumeByUser -> onResumeByUser(state)
            RecorderInput.Stop -> onFinish(state, save = true, extra = emptyList())
            RecorderInput.Cancel -> onFinish(state, save = false, extra = emptyList())
            RecorderInput.FocusLostTransient -> onFocusLostTransient(state)
            RecorderInput.FocusLostPermanent -> onFocusLostPermanent(state)
            RecorderInput.FocusRegained -> onFocusRegained(state)
            RecorderInput.DurationLimitReached -> onDurationLimitReached(state)
            is RecorderInput.Failure -> onFailure(state, input.reason)
        }

    private fun noop(state: RecorderMachineState) = RecorderTransition(state, emptyList())

    private fun onStart(
        state: RecorderMachineState,
        input: RecorderInput.Start,
    ): RecorderTransition {
        if (state.phase.isActive) return noop(state)
        return RecorderTransition(
            state = RecorderMachineState(
                phase = RecorderPhase.Recording,
                maxDurationMs = input.maxDurationMs,
                focusLost = false,
            ),
            actions = listOf(
                RecorderAction.AcquireAudioFocus,
                RecorderAction.BeginCapture(input.maxDurationMs),
            ),
        )
    }

    private fun onPauseByUser(state: RecorderMachineState): RecorderTransition {
        if (state.phase !is RecorderPhase.Recording) return noop(state)
        return RecorderTransition(
            state = state.copy(phase = RecorderPhase.Paused(PauseCause.User)),
            actions = listOf(RecorderAction.PauseCapture),
        )
    }

    private fun onResumeByUser(state: RecorderMachineState): RecorderTransition {
        if (state.phase !is RecorderPhase.Paused) return noop(state)
        val actions = buildList {
            if (state.focusLost) add(RecorderAction.AcquireAudioFocus)
            add(RecorderAction.ResumeCapture)
        }
        return RecorderTransition(
            state = state.copy(phase = RecorderPhase.Recording, focusLost = false),
            actions = actions,
        )
    }

    private fun onFinish(
        state: RecorderMachineState,
        save: Boolean,
        extra: List<RecorderAction>,
    ): RecorderTransition {
        if (!state.phase.isActive) return noop(state)
        return RecorderTransition(
            state = RecorderMachineState(),
            actions = buildList {
                add(RecorderAction.EndCapture(save))
                add(RecorderAction.ReleaseAudioFocus)
                addAll(extra)
            },
        )
    }

    private fun onFocusLostTransient(state: RecorderMachineState): RecorderTransition {
        if (state.phase !is RecorderPhase.Recording) {
            // Already paused: remember that focus is gone so resume re-requests it.
            return if (state.phase.isActive) {
                RecorderTransition(state.copy(focusLost = true), emptyList())
            } else {
                noop(state)
            }
        }
        return RecorderTransition(
            state = state.copy(
                phase = RecorderPhase.Paused(PauseCause.Interruption),
                focusLost = true,
            ),
            actions = listOf(RecorderAction.PauseCapture),
        )
    }

    private fun onFocusLostPermanent(state: RecorderMachineState): RecorderTransition =
        if (!state.phase.isActive) {
            noop(state)
        } else {
            // Keep what was captured: losing the mic is not the user's fault.
            onFinish(state, save = true, extra = emptyList())
        }

    private fun onFocusRegained(state: RecorderMachineState): RecorderTransition {
        val cause = state.pauseCause ?: return if (state.phase.isActive) {
            RecorderTransition(state.copy(focusLost = false), emptyList())
        } else {
            noop(state)
        }
        if (cause == PauseCause.User) {
            // Stay paused, but note that focus is back.
            return RecorderTransition(state.copy(focusLost = false), emptyList())
        }
        return RecorderTransition(
            state = state.copy(phase = RecorderPhase.Recording, focusLost = false),
            actions = listOf(RecorderAction.ResumeCapture),
        )
    }

    private fun onDurationLimitReached(state: RecorderMachineState): RecorderTransition {
        if (!state.phase.isActive) return noop(state)
        val limit = state.maxDurationMs ?: return noop(state)
        return onFinish(
            state = state,
            save = true,
            extra = listOf(RecorderAction.NotifyDurationLimitReached(limit)),
        )
    }

    private fun onFailure(state: RecorderMachineState, reason: String): RecorderTransition {
        if (!state.phase.isActive) {
            return RecorderTransition(state, listOf(RecorderAction.NotifyFailure(reason)))
        }
        return onFinish(
            state = state,
            save = false,
            extra = listOf(RecorderAction.NotifyFailure(reason)),
        )
    }
}
