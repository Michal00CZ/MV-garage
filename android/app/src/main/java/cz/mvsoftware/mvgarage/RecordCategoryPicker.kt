package cz.mvsoftware.mvgarage

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.text.Normalizer

private fun categorySearchKey(text: String): String =
    Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "")

@Composable
fun RecordCategoryPicker(
    kindLabel: String,
    standard: List<String>,
    custom: List<String>,
    onChoose: (String) -> Unit,
    onCreate: (String, (Boolean) -> Unit) -> Unit,
    onDismiss: () -> Unit
) {
    var search by remember { mutableStateOf("") }
    var creating by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val options = (standard + custom).distinct().sorted()
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text("Vybrat druh $kindLabel") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (creating) {
                    OutlinedTextField(name, { name = it; error = "" },
                        label = { Text("Název vlastního druhu") },
                        keyboardOptions=CzechTextKeyboardOptions,
                        modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Button(
                        enabled = !saving && name.trim().isNotEmpty(),
                        onClick = {
                            val chosen = name.trim()
                            if (options.any { it.equals(chosen, ignoreCase = true) }) {
                                error = "Tento druh již existuje."
                            } else {
                                saving = true
                                onCreate(chosen) { ok ->
                                    saving = false
                                    if (ok) onChoose(chosen)
                                    else error = "Vlastní druh se nepodařilo uložit."
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (saving) "Ukládám…" else "Uložit vlastní druh") }
                    TextButton(enabled = !saving, onClick = { creating = false; error = "" }) {
                        Text("Zpět na výběr")
                    }
                } else {
                    OutlinedTextField(search, { search = it },
                        label = { Text("Hledat druh $kindLabel") },
                        keyboardOptions=CzechTextKeyboardOptions,
                        singleLine = true, modifier = Modifier.fillMaxWidth())
                    TextButton(onClick = {
                        name = search.trim()
                        creating = true
                    }) { Text("+ Vytvořit vlastní druh") }
                    HorizontalDivider()
                    val results = options.filter {
                        categorySearchKey(it).contains(categorySearchKey(search.trim()))
                    }
                    Column(
                        Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        if (results.isEmpty()) Text(
                            "Žádný odpovídající druh. Použij + Vytvořit vlastní druh."
                        )
                        results.forEach { option ->
                            TextButton(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = { onChoose(option) }
                            ) { Text(option, modifier = Modifier.fillMaxWidth()) }
                        }
                    }
                }
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(enabled = !saving, onClick = onDismiss) { Text("Zavřít") }
        }
    )
}
