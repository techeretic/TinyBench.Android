package tools.tinybench.android.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import tools.tinybench.android.R
import tools.tinybench.android.core.PdfLocks
import tools.tinybench.android.job.ToolJob
import tools.tinybench.android.job.ToolJob.Lock

@Composable
private fun Hint(text: Int, isWrong: Boolean = false) = Text(
    stringResource(text), Modifier.testTag("password-hint").semantics { liveRegion = LiveRegionMode.Polite },
    style = Theme.small, color = if (isWrong) Theme.danger else Theme.muted,
)

/** A new password, twice. */
@Composable
fun NewPassword(password: String, repeated: String, set: (String, String) -> Unit) {
    var shows by remember { mutableStateOf(false) }
    TypedField(
        stringResource(R.string.password), "password", password, { set(it, repeated) }, keyboard = KeyboardType.Password, isHidden = !shows, hasNext = true,
    )
    TypedField(
        stringResource(R.string.repeat_password), "password-again", repeated, { set(password, it) }, keyboard = KeyboardType.Password,
        isHidden = !shows,
    ) {
        when {
            password.isNotEmpty() && !PdfLocks.accepts(password) -> Hint(R.string.plain_password, isWrong = true)
            repeated.isNotEmpty() && repeated != password -> Hint(R.string.not_the_same, isWrong = true)
            else -> Hint(R.string.keep_password)
        }
    }
    Toggle(stringResource(R.string.show_password), shows) { shows = it }
}

/** Asks for the password, or says what happens to a PDF that opens without one. */
@Composable
fun UnlockOptions(job: ToolJob, set: (String) -> Unit) {
    var shows by remember { mutableStateOf(false) }
    when (job.lock) {
        null -> Unit
        Lock.PASSWORD -> TypedField(
            stringResource(R.string.password), "password", job.options.password, set, keyboard = KeyboardType.Password, isHidden = !shows,
            end = {
                SymbolButton(if (shows) R.drawable.ic_eye_off else R.drawable.ic_eye, if (shows) R.string.hide_password else R.string.show_password) {
                    shows = !shows
                }
            },
            done = { job.run() },
        ) {
            val isWrong = job.isWrongPassword && job.options.password.isEmpty()
            Hint(if (isWrong) R.string.wrong_password else R.string.password_needed, isWrong)
        }
        Lock.LIMITS -> {
            Text(stringResource(R.string.only_limits), Modifier.testTag("lock"), style = Theme.body, color = Theme.ink)
            Text(stringResource(R.string.only_if_allowed), style = Theme.body, color = Theme.muted)
        }
        Lock.NOTHING -> Text(stringResource(R.string.nothing_to_unlock), Modifier.testTag("lock"), style = Theme.body, color = Theme.ink)
    }
}
