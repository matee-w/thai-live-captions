package th.captions.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import th.captions.app.R
import th.captions.app.asr.ModelId
import th.captions.app.data.ModelManager

@Composable
fun SetupScreen(models: ModelManager, id: ModelId, onReady: () -> Unit, onCancel: (() -> Unit)?) {
    val scope = rememberCoroutineScope()
    var progress by remember { mutableStateOf<Float?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    // Keep the screen, and so the download, awake.
    val view = LocalView.current
    DisposableEffect(progress != null) {
        view.keepScreenOn = progress != null
        onDispose { view.keepScreenOn = false }
    }

    // Model files copied in with adb skip the download.
    LaunchedEffect(id) {
        if (withContext(Dispatchers.IO) { models.importFromExternal(id) }) onReady()
    }

    Column(
        Modifier.fillMaxSize().padding(48.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.setup_title), fontSize = 32.sp, color = MaterialTheme.colorScheme.onBackground)
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.setup_body, stringResource(when (id) {
            ModelId.PAXA_INT8 -> R.string.model_paxa
            ModelId.OPENTHAI_EDGE -> R.string.model_openthai
            ModelId.PRUKSA -> R.string.model_pruksa
        }), models.sizeMb(id)), fontSize = 20.sp, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.widthIn(max = 640.dp))
        Spacer(Modifier.height(32.dp))
        val p = progress
        if (p != null) {
            LinearProgressIndicator(progress = { p }, modifier = Modifier.width(480.dp).height(10.dp))
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.downloading, (p * 100).toInt()), fontSize = 18.sp, color = MaterialTheme.colorScheme.onBackground)
        } else {
            error?.let {
                Text(stringResource(R.string.download_failed, it), color = MaterialTheme.colorScheme.error, fontSize = 18.sp)
                Spacer(Modifier.height(12.dp))
            }
            Button(
                onClick = {
                    error = null; progress = 0f
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            runCatching { models.download(id) { done, total -> progress = done.toFloat() / total } }
                        }
                        progress = null
                        result.onSuccess { if (models.isReady(id)) onReady() }.onFailure { error = it.message ?: it.javaClass.simpleName }
                    }
                },
                modifier = Modifier.height(56.dp),
            ) { Text(stringResource(if (error == null) R.string.download else R.string.retry), fontSize = 20.sp) }
            onCancel?.let {
                Spacer(Modifier.height(12.dp))
                TextButton(onClick = it) { Text(stringResource(R.string.cancel), fontSize = 18.sp) }
            }
        }
    }
}
