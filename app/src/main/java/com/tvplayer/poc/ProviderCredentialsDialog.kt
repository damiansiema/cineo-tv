package com.tvplayer.poc

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.tvplayer.poc.ui.AppTextField
import com.tvplayer.poc.ui.ButtonKind
import com.tvplayer.poc.ui.Ink
import com.tvplayer.poc.ui.TvButton
import com.tvplayer.poc.ui.TvDialog
import com.tvplayer.poc.ui.Typo
import kotlinx.coroutines.launch

/** Login + password of a provider that needs them (the gear on its row), saved on this device only. */
@Composable
internal fun CredentialsDialog(
    provider: ProviderInfo,
    paths: ProviderPaths,
    onDismiss: () -> Unit,
    onSaved: (String) -> Unit,
    onError: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var login by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordSet by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf("") }
    val loginFocus = remember { FocusRequester() }
    val saveFocus = remember { FocusRequester() }
    var viaPhone by remember { mutableStateOf(false) }
    val mobile = LocalMobile.current

    fun save() {
        if (saving) return
        saving = true
        scope.launch {
            try {
                ProviderManager.saveCredentials(paths, provider.id, login.trim(), password)
                onSaved("Zapisano dane logowania: ${provider.name.removeSuffix("_provider")}")
            } catch (t: Throwable) {
                saving = false
                onError("Błąd zapisu: " + (t.message ?: t.toString()).lines().first())
            }
        }
    }

    LaunchedEffect(Unit) {
        try {
            val c = ProviderManager.getCredentials(paths, provider.id)
            login = c.login
            passwordSet = c.passwordSet
        } catch (t: Throwable) { info = "Błąd odczytu: " + (t.message ?: t.toString()) }
        runCatching { loginFocus.requestFocus() }
    }

    if (viaPhone) {
        // the same login + password, typed on the phone: saved as soon as they arrive
        PhoneLoginDialog(
            overline = "DOSTAWCA  ·  ${provider.name.removeSuffix("_provider").uppercase()}",
            title = "Zaloguj się telefonem",
            fields = listOf(LinkField("login", "Login"), LinkField("password", "Hasło", secret = true)),
            onResult = { v ->
                login = v["login"].orEmpty().ifBlank { login }
                password = v["password"].orEmpty()
                save()
            },
            onDismiss = { viaPhone = false },
            onManual = { viaPhone = false },
            status = if (saving) "Zapisuję…" else null,
        )
        return
    }

    TvDialog(onDismiss = onDismiss) {
        Text("Konfiguracja", style = Typo.Overline)
        Spacer(Modifier.height(6.dp))
        Text(provider.name.removeSuffix("_provider"), style = Typo.Headline)
        Spacer(Modifier.height(4.dp))
        Text("Dane logowania są zapisywane lokalnie na tym urządzeniu.", style = Typo.Caption)
        Spacer(Modifier.height(20.dp))

        AppTextField(
            value = login, onValueChange = { login = it }, hint = "Login",
            modifier = Modifier.fillMaxWidth().focusRequester(loginFocus),
            keyboardType = KeyboardType.Text, imeAction = ImeAction.Next, // Next -> password (default: focus down)
        )
        Spacer(Modifier.height(12.dp))
        AppTextField(
            value = password, onValueChange = { password = it },
            hint = if (passwordSet) "Hasło (pozostaw puste, by nie zmieniać)" else "Hasło",
            modifier = Modifier.fillMaxWidth(),
            secret = true, imeAction = ImeAction.Done,
            onDone = { runCatching { saveFocus.requestFocus() } }, // IME "Done" -> "Zapisz" (not the geometrically nearest button)
        )
        if (info.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(info, style = Typo.Caption, color = Ink.Danger)
        }
        Spacer(Modifier.height(24.dp))
        Row {
            TvButton("Zapisz", ::save, Modifier.focusRequester(saveFocus), kind = ButtonKind.Primary, enabled = !saving)
            Spacer(Modifier.width(12.dp))
            if (!mobile) {
                TvButton("Zaloguj telefonem", { viaPhone = true })
                Spacer(Modifier.width(12.dp))
            }
            TvButton("Anuluj", onDismiss)
        }
    }
}
