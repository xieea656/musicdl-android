package top.xieea.musicdl.ui.common

import android.content.Context
import androidx.annotation.StringRes

/**
 * One-off UI side effects (snackbars) emitted by the screen ViewModels.
 *
 * ViewModels never touch Android resources directly; they emit a resource id
 * plus the already formatted arguments and the screen resolves it.
 */
sealed interface UiEvent {

    data class Message(
        @StringRes val resId: Int,
        val args: List<Any> = emptyList(),
    ) : UiEvent
}

fun UiEvent.resolve(context: Context): String = when (this) {
    is UiEvent.Message -> if (args.isEmpty()) {
        context.getString(resId)
    } else {
        context.getString(resId, *args.toTypedArray())
    }
}
