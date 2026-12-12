package local.sebastianrojas.hoy.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import local.sebastianrojas.hoy.R
import local.sebastianrojas.hoy.sync.SyncState
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** qml/SyncView.qml: the account shared with the desktop widget. */
@Composable
fun SyncScreen(vm: HoyViewModel, modifier: Modifier = Modifier) {
    val status by vm.sync.status.collectAsState()
    if (vm.sync.signedIn && status.state != SyncState.SignedOut) {
        Account(vm, modifier)
    } else {
        SignIn(vm, modifier)
    }
}

@Composable
private fun Field(
    value: String,
    onValue: (String) -> Unit,
    placeholder: String,
    keyboard: KeyboardOptions,
    onNext: () -> Unit,
    enabled: Boolean,
    password: Boolean = false,
) {
    val look = LocalLook.current
    var focused by remember { mutableStateOf(false) }
    Island(Modifier.fillMaxWidth().height(52.dp), focused = focused, padding = 2.dp) {
        BasicTextField(
            value = value,
            onValueChange = onValue,
            enabled = enabled,
            singleLine = true,
            textStyle = TextStyle(color = look.ink, fontSize = 16.sp),
            cursorBrush = SolidColor(look.tint),
            keyboardOptions = keyboard,
            keyboardActions = KeyboardActions(onAny = { onNext() }),
            visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
            modifier = Modifier.fillMaxSize().onFocusChanged { focused = it.isFocused }.padding(horizontal = 12.dp),
            decorationBox = { field ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) BasicText(placeholder, style = TextStyle(color = look.muted, fontSize = 16.sp))
                    field()
                }
            },
        )
    }
}

@Composable
private fun SignIn(vm: HoyViewModel, modifier: Modifier) {
    val look = LocalLook.current
    val sync = vm.sync
    val scope = rememberCoroutineScope()
    val status by sync.status.collectAsState()
    val busy = status.state == SyncState.Working
    var url by rememberSaveable { mutableStateOf(sync.serverUrl) }
    var key by rememberSaveable { mutableStateOf(sync.apiKey) }
    var email by rememberSaveable { mutableStateOf(sync.email) }
    var password by remember { mutableStateOf("") }
    fun submit(create: Boolean) = scope.launch {
        if (create) sync.signUp(url, key, email, password) else sync.signIn(url, key, email, password)
        if (sync.signedIn) password = ""
    }
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(look.gap)) {
        Island(Modifier.fillMaxWidth(), padding = 14.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                KdeIcon(R.drawable.kde_cloudstatus, look.tint, size = 28.dp)
                BasicText(
                    "Entra con la misma cuenta que en el widget de tu escritorio para ver y editar las mismas tareas.",
                    style = TextStyle(color = look.ink, fontSize = 15.sp),
                )
                if (status.message != null && !busy) {
                    BasicText(status.message!!, style = TextStyle(color = look.negative, fontSize = 13.sp))
                }
            }
        }
        if (!sync.serverBuiltIn) {
            Field(url, { url = it }, "URL del proyecto (https://….supabase.co)",
                KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next), {}, !busy)
            Field(key, { key = it }, "Clave pública (anon / publishable)",
                KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next), {}, !busy)
        }
        Field(email, { email = it }, "Correo", KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next), {}, !busy)
        Field(password, { password = it }, "Contraseña",
            KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go), { submit(false) }, !busy, password = true)
        Island(Modifier.fillMaxWidth(), padding = 6.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton("CREAR CUENTA", { submit(true) }, Modifier.weight(1f), enabled = !busy)
                TextButton(if (busy) "…" else "ENTRAR", { submit(false) }, Modifier.weight(1f), primary = true, enabled = !busy)
            }
        }
    }
}

@Composable
private fun Account(vm: HoyViewModel, modifier: Modifier) {
    val look = LocalLook.current
    val sync = vm.sync
    val scope = rememberCoroutineScope()
    val status by sync.status.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = System.currentTimeMillis()
        }
    }
    val failed = status.state == SyncState.Failed
    val busy = status.state == SyncState.Working
    val detail = when {
        failed || busy -> status.message ?: ""
        status.lastSync == null -> "Todavía no se ha sincronizado."
        else -> {
            val minutes = ((now - status.lastSync!!) / 60_000).coerceAtLeast(0)
            when {
                minutes < 1 -> "Sincronizado hace un momento."
                minutes < 60 -> "Sincronizado hace $minutes min."
                else -> "Sincronizado a las " + DateTimeFormatter.ofPattern("HH:mm")
                    .format(Instant.ofEpochMilli(status.lastSync!!).atZone(ZoneId.systemDefault())) + "."
            }
        }
    }
    Island(modifier, padding = 14.dp) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.weight(1f))
            KdeIcon(
                if (busy) R.drawable.kde_view_refresh else R.drawable.kde_cloudstatus,
                if (failed) look.negative else look.tint, size = 40.dp,
            )
            Spacer(Modifier.height(10.dp))
            MonoText(sync.email, look.ink, size = 14f, spacing = 0f)
            Spacer(Modifier.height(6.dp))
            BasicText(
                detail,
                style = TextStyle(color = if (failed) look.negative else look.muted, fontSize = 14.sp, textAlign = TextAlign.Center),
                maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            BasicText(
                "Tus tareas también están en el widget de tu escritorio.",
                style = TextStyle(color = look.muted, fontSize = 13.sp, textAlign = TextAlign.Center),
            )
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton("SALIR", { sync.signOut() }, Modifier.weight(1f))
                TextButton("SINCRONIZAR", { scope.launch { sync.sync() } }, Modifier.weight(1f), primary = true, enabled = !busy)
            }
        }
    }
}
