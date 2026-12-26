package com.cofre.explorer.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.cofre.explorer.ui.MainUiState

@Composable
fun VaultSettingsDialog(
    state: MainUiState,
    onDismiss: () -> Unit,
    onToggleBiometric: (Boolean) -> Unit,
    onToggleAutoLock: (Boolean) -> Unit,
    onChangePin: (currentPin: String, newPin: String) -> String?
) {
    var currentPin by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var confirmNewPin by remember { mutableStateOf("") }
    var pinFeedback by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Segurança do Cofre", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (state.isBiometricAvailable) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Desbloqueio por Biometria", fontWeight = FontWeight.SemiBold)
                            Text(
                                "Usar digital ou reconhecimento facial ao abrir o Cofre",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = state.isBiometricEnabled,
                            onCheckedChange = onToggleBiometric
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Trancar ao sair do app", fontWeight = FontWeight.SemiBold)
                        Text(
                            "Bloqueia automaticamente ao minimizar ou apagar a tela",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = state.isAutoLockEnabled,
                        onCheckedChange = onToggleAutoLock
                    )
                }

                HorizontalDivider()

                Text("Alterar PIN ou Senha", fontWeight = FontWeight.SemiBold)
                OutlinedTextField(
                    value = currentPin,
                    onValueChange = { currentPin = it; pinFeedback = null },
                    label = { Text("PIN / senha atual") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = newPin,
                    onValueChange = { newPin = it; pinFeedback = null },
                    label = { Text("Novo PIN / senha") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = confirmNewPin,
                    onValueChange = { confirmNewPin = it; pinFeedback = null },
                    label = { Text("Confirmar novo PIN / senha") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth()
                )

                if (pinFeedback != null) {
                    Text(
                        text = pinFeedback!!,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                Button(
                    onClick = {
                        if (newPin != confirmNewPin) {
                            pinFeedback = "A confirmação do novo PIN não coincide."
                        } else {
                            val err = onChangePin(currentPin, newPin)
                            if (err == null) {
                                currentPin = ""
                                newPin = ""
                                confirmNewPin = ""
                                pinFeedback = null
                            } else {
                                pinFeedback = err
                            }
                        }
                    },
                    enabled = currentPin.isNotEmpty() && newPin.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Atualizar PIN / Senha")
                }

                HorizontalDivider()

                Text(
                    text = "Proteções ativas: AES-256-GCM por arquivo (chave mestra no Android Keystore), tela protegida contra prints (FLAG_SECURE), bloqueio de backup em nuvem, limpeza do índice do Google Fotos/MediaStore e cópias temporárias privadas apagadas ao trancar o Cofre.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Fechar")
            }
        }
    )
}
