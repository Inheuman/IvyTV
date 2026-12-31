package com.noircipher.ivytv

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Lives outside the Settings screen, so a download carries on when the viewer leaves it. */
private object Updater {
    private val scope: CoroutineScope = MainScope()
    private var job: Job? = null

    var progress by mutableStateOf<Float?>(null) // not null while downloading
    var apk by mutableStateOf<File?>(null)
    var message by mutableStateOf<String?>(null)

    fun start(ctx: Context) {
        if (progress != null) return
        progress = -1f
        message = null
        job = scope.launch {
            val self = coroutineContext[Job]
            try {
                val found = UpdateChecker.check(ctx) { p -> scope.launch { if (job == self && progress != null) progress = p } }
                apk = found
                message = if (found != null) ctx.getString(R.string.update_ready) else ctx.getString(R.string.update_latest)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = ctx.getString(R.string.update_failed)
            }
            progress = null
        }
    }

    fun cancel(ctx: Context) {
        job?.cancel()
        job = null
        progress = null
        message = ctx.getString(R.string.update_cancelled)
    }
}

@Composable
internal fun UpdateControls(autoFocusFirst: Boolean) {
    val ctx = LocalContext.current.applicationContext
    // After a button is pressed the buttons change, so the new first one must take focus.
    var used by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (Updater.progress == null) Updater.apk = withContext(Dispatchers.IO) { UpdateChecker.cachedUpdate(ctx) }
    }

    val progress = Updater.progress
    val apk = Updater.apk
    val focus = autoFocusFirst || used

    key(progress != null, apk != null) {
        when {
            progress != null -> {
                Hint(if (progress >= 0f) stringResource(R.string.update_downloading, (progress * 100).toInt()) else stringResource(R.string.update_connecting))
                Spacer(Modifier.height(Space.S))
                val shape = RoundedCornerShape(50)
                Box(Modifier.fillMaxWidth().height(8.dp).background(OutlineFaint, shape)) {
                    Box(
                        Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).fillMaxHeight()
                            .background(Color.White, shape)
                    )
                }
                Spacer(Modifier.height(Space.M))
                Row2(stringResource(R.string.update_cancel), false, autoFocus = focus) { used = true; Updater.cancel(ctx) }
            }
            apk != null -> {
                Row2(stringResource(R.string.update_install), false, autoFocus = focus) {
                    try {
                        if (!UpdateChecker.installApk(ctx, apk)) {
                            Updater.message = ctx.getString(R.string.update_allow_installs)
                        }
                    } catch (t: Throwable) {
                        Updater.message = ctx.getString(R.string.update_installer_failed)
                    }
                }
                Row2(stringResource(R.string.update_check_newer), false) { used = true; Updater.start(ctx) }
                Row2(stringResource(R.string.update_delete), false) {
                    used = true
                    UpdateChecker.delete(ctx)
                    Updater.apk = null
                    Updater.message = ctx.getString(R.string.update_deleted)
                }
            }
            else -> Row2(stringResource(R.string.update_check), false, autoFocus = focus) { used = true; Updater.start(ctx) }
        }
    }
    Updater.message?.let { Hint(it) }
}
