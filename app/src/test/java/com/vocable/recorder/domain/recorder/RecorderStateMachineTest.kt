package com.vocable.recorder.domain.recorder

import com.vocable.recorder.domain.model.PauseCause
import com.vocable.recorder.domain.model.RecorderPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The capture transition table.
 *
 * Every one of these cases is something that actually happens on a device: a
 * call arriving mid-recording, a notification Stop tapped twice, focus coming
 * back after the user had already paused by hand.
 */
class RecorderStateMachineTest {

    private val idle = RecorderMachineState()

    private fun recording(maxDurationMs: Long? = null) = RecorderMachineState(
        phase = RecorderPhase.Recording,
        maxDurationMs = maxDurationMs,
    )

    private fun paused(cause: PauseCause, focusLost: Boolean = false) = RecorderMachineState(
        phase = RecorderPhase.Paused(cause),
        focusLost = focusLost,
    )

    @Test
    fun `start acquires focus then begins capture, in that order`() {
        val transition = RecorderStateMachine.reduce(idle, RecorderInput.Start(60_000L))

        assertEquals(RecorderPhase.Recording, transition.state.phase)
        assertEquals(60_000L, transition.state.maxDurationMs)
        assertEquals(
            listOf(
                RecorderAction.AcquireAudioFocus,
                RecorderAction.BeginCapture(60_000L),
            ),
            transition.actions,
        )
    }

    @Test
    fun `start is ignored while already capturing`() {
        val transition = RecorderStateMachine.reduce(recording(), RecorderInput.Start(1_000L))

        assertTrue(transition.actions.isEmpty())
        assertEquals(RecorderPhase.Recording, transition.state.phase)
    }

    @Test
    fun `pause by user then resume by user`() {
        val pausedTransition = RecorderStateMachine.reduce(recording(), RecorderInput.PauseByUser)
        assertEquals(RecorderPhase.Paused(PauseCause.User), pausedTransition.state.phase)
        assertEquals(listOf(RecorderAction.PauseCapture), pausedTransition.actions)

        val resumed = RecorderStateMachine.reduce(
            pausedTransition.state,
            RecorderInput.ResumeByUser,
        )
        assertEquals(RecorderPhase.Recording, resumed.state.phase)
        assertEquals(listOf(RecorderAction.ResumeCapture), resumed.actions)
    }

    @Test
    fun `pause is ignored when idle`() {
        assertTrue(RecorderStateMachine.reduce(idle, RecorderInput.PauseByUser).actions.isEmpty())
    }

    @Test
    fun `transient focus loss pauses with the interruption cause`() {
        val transition = RecorderStateMachine.reduce(
            recording(),
            RecorderInput.FocusLostTransient,
        )

        assertEquals(RecorderPhase.Paused(PauseCause.Interruption), transition.state.phase)
        assertTrue(transition.state.focusLost)
        assertEquals(listOf(RecorderAction.PauseCapture), transition.actions)
    }

    @Test
    fun `focus regained auto-resumes a capture paused by an interruption`() {
        val interrupted = paused(PauseCause.Interruption, focusLost = true)

        val transition = RecorderStateMachine.reduce(interrupted, RecorderInput.FocusRegained)

        assertEquals(RecorderPhase.Recording, transition.state.phase)
        assertFalse(transition.state.focusLost)
        assertEquals(listOf(RecorderAction.ResumeCapture), transition.actions)
    }

    @Test
    fun `focus regained does not resume a capture the user paused`() {
        val userPaused = paused(PauseCause.User, focusLost = true)

        val transition = RecorderStateMachine.reduce(userPaused, RecorderInput.FocusRegained)

        assertEquals(RecorderPhase.Paused(PauseCause.User), transition.state.phase)
        assertFalse(transition.state.focusLost)
        assertTrue(transition.actions.isEmpty())
    }

    @Test
    fun `resuming after a focus loss re-requests focus first`() {
        val userPaused = paused(PauseCause.User, focusLost = true)

        val transition = RecorderStateMachine.reduce(userPaused, RecorderInput.ResumeByUser)

        assertEquals(
            listOf(RecorderAction.AcquireAudioFocus, RecorderAction.ResumeCapture),
            transition.actions,
        )
        assertFalse(transition.state.focusLost)
    }

    @Test
    fun `resuming while focus was never lost does not re-request it`() {
        val transition = RecorderStateMachine.reduce(
            paused(PauseCause.User, focusLost = false),
            RecorderInput.ResumeByUser,
        )

        assertEquals(listOf(RecorderAction.ResumeCapture), transition.actions)
    }

    @Test
    fun `permanent focus loss stops and keeps the audio`() {
        val transition = RecorderStateMachine.reduce(
            recording(),
            RecorderInput.FocusLostPermanent,
        )

        assertEquals(RecorderPhase.Idle, transition.state.phase)
        assertEquals(
            listOf(
                RecorderAction.EndCapture(save = true),
                RecorderAction.ReleaseAudioFocus,
            ),
            transition.actions,
        )
    }

    @Test
    fun `stop saves and releases focus`() {
        val transition = RecorderStateMachine.reduce(recording(), RecorderInput.Stop)

        assertEquals(RecorderPhase.Idle, transition.state.phase)
        assertEquals(
            listOf(
                RecorderAction.EndCapture(save = true),
                RecorderAction.ReleaseAudioFocus,
            ),
            transition.actions,
        )
    }

    @Test
    fun `cancel discards`() {
        val transition = RecorderStateMachine.reduce(recording(), RecorderInput.Cancel)

        assertEquals(
            listOf(
                RecorderAction.EndCapture(save = false),
                RecorderAction.ReleaseAudioFocus,
            ),
            transition.actions,
        )
    }

    @Test
    fun `a second stop is a no-op`() {
        val afterStop = RecorderStateMachine.reduce(recording(), RecorderInput.Stop).state

        val second = RecorderStateMachine.reduce(afterStop, RecorderInput.Stop)

        assertTrue(second.actions.isEmpty())
        assertEquals(RecorderPhase.Idle, second.state.phase)
    }

    @Test
    fun `stopping a paused capture still saves it`() {
        val transition = RecorderStateMachine.reduce(
            paused(PauseCause.User),
            RecorderInput.Stop,
        )

        assertEquals(RecorderPhase.Idle, transition.state.phase)
        assertTrue(transition.actions.contains(RecorderAction.EndCapture(save = true)))
    }

    @Test
    fun `duration limit saves and notifies with the limit value`() {
        val transition = RecorderStateMachine.reduce(
            recording(maxDurationMs = 180_000L),
            RecorderInput.DurationLimitReached,
        )

        assertEquals(RecorderPhase.Idle, transition.state.phase)
        assertEquals(
            listOf(
                RecorderAction.EndCapture(save = true),
                RecorderAction.ReleaseAudioFocus,
                RecorderAction.NotifyDurationLimitReached(180_000L),
            ),
            transition.actions,
        )
    }

    @Test
    fun `duration limit without a configured limit is ignored`() {
        val transition = RecorderStateMachine.reduce(
            recording(maxDurationMs = null),
            RecorderInput.DurationLimitReached,
        )

        assertTrue(transition.actions.isEmpty())
        assertEquals(RecorderPhase.Recording, transition.state.phase)
    }

    @Test
    fun `failure discards the capture and reports`() {
        val transition = RecorderStateMachine.reduce(
            recording(),
            RecorderInput.Failure("encoder died"),
        )

        assertEquals(RecorderPhase.Idle, transition.state.phase)
        assertEquals(
            listOf(
                RecorderAction.EndCapture(save = false),
                RecorderAction.ReleaseAudioFocus,
                RecorderAction.NotifyFailure("encoder died"),
            ),
            transition.actions,
        )
    }

    @Test
    fun `failure while idle only reports`() {
        val transition = RecorderStateMachine.reduce(idle, RecorderInput.Failure("no mic"))

        assertEquals(listOf(RecorderAction.NotifyFailure("no mic")), transition.actions)
        assertEquals(RecorderPhase.Idle, transition.state.phase)
    }

    @Test
    fun `focus loss while already paused only records that focus is gone`() {
        val transition = RecorderStateMachine.reduce(
            paused(PauseCause.User),
            RecorderInput.FocusLostTransient,
        )

        assertTrue(transition.actions.isEmpty())
        assertTrue(transition.state.focusLost)
        assertEquals(RecorderPhase.Paused(PauseCause.User), transition.state.phase)
    }

    @Test
    fun `every input is accepted while idle without throwing`() {
        val inputs = listOf(
            RecorderInput.PauseByUser,
            RecorderInput.ResumeByUser,
            RecorderInput.Stop,
            RecorderInput.Cancel,
            RecorderInput.FocusLostTransient,
            RecorderInput.FocusLostPermanent,
            RecorderInput.FocusRegained,
            RecorderInput.DurationLimitReached,
        )

        inputs.forEach { input ->
            val transition = RecorderStateMachine.reduce(idle, input)
            assertEquals("Input $input changed the idle phase", RecorderPhase.Idle, transition.state.phase)
        }
    }

    @Test
    fun `a full session returns to a clean idle state`() {
        var state = idle
        val inputs = listOf(
            RecorderInput.Start(120_000L),
            RecorderInput.FocusLostTransient,
            RecorderInput.FocusRegained,
            RecorderInput.PauseByUser,
            RecorderInput.ResumeByUser,
            RecorderInput.Stop,
        )

        inputs.forEach { input ->
            state = RecorderStateMachine.reduce(state, input).state
        }

        assertEquals(RecorderMachineState(), state)
    }
}
