package cz.mvsoftware.mvgarage

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun AuthPage(auth: AuthClient, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf("login") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var feedback by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    var countdown by remember { mutableIntStateOf(0) }
    LaunchedEffect(countdown > 0) {
        while (countdown > 0) { delay(1000); countdown-- }
    }
    fun run(action: suspend () -> Unit) {
        feedback = ""
        scope.launch {
            try { action() } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error = true
                feedback = (e as? AuthFailure)?.message ?: "Operace se nezdařila."
            }
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TextButton(onClick = onBack) { Text("← Zpět") }
        Text(when (mode) {
            "register" -> "Registrace"
            "verify" -> "Ověřit e-mail"
            else -> "Přihlášení"
        }, style = MaterialTheme.typography.headlineMedium)
        if (auth.user != null) {
            Text("Přihlášen: ${auth.user!!.email}")
            Button(enabled = !auth.busy, onClick = { run { auth.logout(); onBack() } }) {
                Text("Odhlásit se")
            }
        } else if (mode == "verify") {
            Text("Na $email jsme odeslali šestimístný kód platný 10 minut.")
            OutlinedTextField(code, { code = it.filter(Char::isDigit).take(6) },
                label = { Text("Ověřovací kód") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            Button(enabled = !auth.busy && code.length == 6, onClick = {
                run { auth.verify(email, code); onBack() }
            }, modifier = Modifier.fillMaxWidth()) { Text("Ověřit a přihlásit") }
            TextButton(enabled = !auth.busy && countdown == 0, onClick = {
                run {
                    auth.resend(email)
                    countdown = 60
                    error = false
                    feedback = "Pokud účet čeká na ověření, nový kód byl odeslán."
                }
            }) { Text(if (countdown > 0) "Další kód za ${countdown} s" else "Zaslat nový kód") }
            TextButton(onClick = { mode = "login" }) { Text("Přejít na přihlášení") }
        } else {
            if (mode == "register")
                OutlinedTextField(name, { name = it }, label = { Text("Jméno (nepovinné)") },
                    keyboardOptions = CzechTextKeyboardOptions,
                    modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(email, { email = it }, label = { Text("E-mail") },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
            OutlinedTextField(password, { password = it }, label = { Text("Heslo") },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            Button(enabled = !auth.busy && email.contains("@") &&
                password.isNotEmpty() && (mode != "register" || password.length >= 12),
                modifier = Modifier.fillMaxWidth(), onClick = {
                    run {
                        if (mode == "register") {
                            auth.register(email, password, name)
                            password = ""
                            mode = "verify"
                            countdown = 60
                            error = false
                            feedback = "Zkontroluj e-mail a zadej ověřovací kód."
                        } else {
                            auth.login(email, password)
                            password = ""
                            onBack()
                        }
                    }
                }) { Text(if (mode == "register") "Registrovat" else "Přihlásit") }
            TextButton(onClick = { mode = if (mode == "login") "register" else "login" }) {
                Text(if (mode == "login") "Vytvořit účet" else "Mám účet")
            }
            if (mode == "login") TextButton(onClick = { password = ""; mode = "verify" }) {
                Text("Mám neověřený e-mail")
            }
        }
        if (feedback.isNotBlank())
            Text(feedback, color = if (error) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.primary)
        TextButton(enabled = !auth.busy, onClick = {
            run {
                auth.checkApiHealth()
                error = false
                feedback = "Server MV Garage je dostupný. Registraci můžeš zopakovat."
            }
        }) { Text("Ověřit dostupnost serveru") }
        TextButton(onClick = onBack) { Text("Pokračovat bez přihlášení") }
        Text("Lokální data a vozidla zůstávají v telefonu. Po přihlášení proběhne automatická synchronizace vozidel.",
            style = MaterialTheme.typography.bodySmall)
    }
}
