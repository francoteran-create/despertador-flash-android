package com.despertadorflash

import androidx.annotation.StringRes

internal sealed interface GestureCommand {
    val preferenceKey: String
}

internal data class PersonalHandCommand(val name: String) : GestureCommand {
    override val preferenceKey get() = "personal:$name"
}

internal enum class HandCommand(val category: String, @StringRes val title: Int) : GestureCommand {
    FIST("Closed_Fist", R.string.gesture_fist),
    PALM("Open_Palm", R.string.gesture_palm),
    INDEX("Pointing_Up", R.string.gesture_index),
    THUMB_DOWN("Thumb_Down", R.string.gesture_thumb_down),
    THUMB_UP("Thumb_Up", R.string.gesture_thumb_up),
    VICTORY("Victory", R.string.gesture_victory),
    LOVE("ILoveYou", R.string.gesture_love);

    override val preferenceKey get() = name

    companion object {
        fun fromCategory(value: String) = entries.firstOrNull { it.category == value }
    }
}

internal enum class GestureAction(@StringRes val title: Int, val usesTorch: Boolean = false) {
    NONE(R.string.gesture_unassigned),
    TORCH_TOGGLE(R.string.gesture_torch_toggle, true),
    TORCH_ON(R.string.gesture_torch_on, true),
    TORCH_OFF(R.string.gesture_torch_off, true),
    APP(R.string.gesture_open_app),
    WHATSAPP(R.string.gesture_whatsapp),
    CAMERA(R.string.gesture_camera),
    GALLERY(R.string.gesture_gallery),
    VOLUME_UP(R.string.gesture_volume_up),
    VOLUME_DOWN(R.string.gesture_volume_down),
    VOLUME_MUTE(R.string.gesture_volume_mute),
    VOLUME_UNMUTE(R.string.gesture_volume_unmute),
    BRIGHT_UP(R.string.gesture_bright_up),
    BRIGHT_DOWN(R.string.gesture_bright_down),
    CONTACTS(R.string.gesture_contacts),
    SOUND(R.string.gesture_sound),
    SPEECH(R.string.gesture_speech),
    COUNTER(R.string.gesture_counter),
    ASSISTANT(R.string.gesture_assistant);
}

internal data class GestureBinding(
    val action: GestureAction = GestureAction.NONE,
    val enabled: Boolean = false,
    val appPackage: String? = null,
    val appLabel: String? = null
)

/** A held sign runs once. Low confidence is inconclusive; only an observed empty frame releases it. */
internal class GestureConfirmation(private val holdMs: Long) {
    private var candidate: GestureCommand? = null
    private var started = 0L
    private var lastFrame: Long? = null
    private var observations = 0
    private var waitingForRelease = false
    private var emptySince: Long? = null

    data class Result(val progress: Float, val confirmed: GestureCommand?, val lowerHand: Boolean)

    fun update(gesture: GestureCommand?, hands: Int, at: Long): Result {
        val previous = lastFrame
        lastFrame = at
        val interrupted = previous != null && (at <= previous || at - previous > 430)
        if (interrupted) {
            candidate = null
            emptySince = null
        }
        if (waitingForRelease) {
            if (hands == 0) {
                val first = emptySince ?: at.also { emptySince = it }
                if (at - first >= 300) {
                    waitingForRelease = false
                    candidate = null
                }
            } else emptySince = null
            return Result(0f, null, waitingForRelease)
        }
        if (hands != 1 || gesture == null) {
            candidate = null
            return Result(0f, null, false)
        }
        if (candidate != gesture) {
            candidate = gesture
            started = at
            observations = 0
        }
        observations++
        val progress = ((at - started).toFloat() / holdMs).coerceIn(0f, 1f)
        if (progress < 1f || observations < 3) return Result(progress, null, false)
        waitingForRelease = true
        emptySince = null
        return Result(1f, gesture, true)
    }
}

/** Filtering first lets an enabled gesture take precedence over an inactive lookalike. */
internal data class GestureSelection(val command: GestureCommand?, val ambiguous: Boolean = false)

internal fun selectGesture(
    builtIn: HandCommand?,
    personal: PersonalHandCommand?,
    bindings: Map<GestureCommand, GestureBinding>,
    test: Boolean
): GestureSelection {
    val candidates = listOfNotNull(builtIn, personal).filter { it is HandCommand || it in bindings }
    val enabled = candidates.filter { bindings[it]?.enabled == true }
    return when {
        enabled.size > 1 -> GestureSelection(null, ambiguous = true)
        enabled.size == 1 -> GestureSelection(enabled.single())
        test && candidates.size > 1 -> GestureSelection(null, ambiguous = true)
        test -> GestureSelection(candidates.singleOrNull())
        else -> GestureSelection(null)
    }
}
