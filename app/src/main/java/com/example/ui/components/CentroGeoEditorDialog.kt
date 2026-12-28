package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.data.db.CentroEntity

@Composable
fun CentroGeoEditorDialog(
    centro: CentroEntity,
    onDismiss: () -> Unit,
    onSave: (Double?, Double?, String?, String?) -> Unit
) {
    var latText by remember(centro.codigo) { mutableStateOf(centro.latitud?.toString().orEmpty()) }
    var lonText by remember(centro.codigo) { mutableStateOf(centro.longitud?.toString().orEmpty()) }
    var barrioText by remember(centro.codigo) { mutableStateOf(centro.barrioValencia.orEmpty()) }
    var distritoText by remember(centro.codigo) { mutableStateOf(centro.distritoValencia.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ubicación de colegio") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "${centro.nombre} (${centro.codigo})\n${centro.localidad} · ${centro.provincia}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = latText,
                    onValueChange = { latText = it },
                    label = { Text("Latitud (ej. 39.4699)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = lonText,
                    onValueChange = { lonText = it },
                    label = { Text("Longitud (ej. -0.3763)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = barrioText,
                    onValueChange = { barrioText = it },
                    label = { Text("Barrio de València (opcional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = distritoText,
                    onValueChange = { distritoText = it },
                    label = { Text("Distrito de València (opcional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val lat = latText.replace(",", ".").toDoubleOrNull()
                    val lon = lonText.replace(",", ".").toDoubleOrNull()
                    onSave(lat, lon, barrioText.ifBlank { null }, distritoText.ifBlank { null })
                }
            ) {
                Text("Guardar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}
