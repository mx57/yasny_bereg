package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

data class TrustedContact(val name: String, val phone: String)

@Composable
fun SosActionsCard(
    trustedContacts: List<TrustedContact>,
    onAddTrustedContact: (TrustedContact) -> Unit,
    onRemoveTrustedContact: (TrustedContact) -> Unit,
    testPrefix: String = "sos"
) {
    val context = LocalContext.current

    // Доверенные контакты: локальное состояние ввода (цифры для телефона).
    var nameInput by remember { mutableStateOf("") }
    var phoneInput by remember { mutableStateOf("") }

    // Таймер «переждать волну»: 15 минут, только отсчёт вниз, без внешних вызовов.
    var waveTimerRunning by remember { mutableStateOf(false) }
    var waveSecondsLeft by remember { mutableIntStateOf(15 * 60) }

    LaunchedEffect(waveTimerRunning) {
        while (waveTimerRunning) {
            if (waveSecondsLeft <= 0) {
                waveTimerRunning = false
                break
            }
            delay(1000L)
            waveSecondsLeft = waveSecondsLeft - 1
        }
    }

    val waveGuidanceTexts = listOf(
        "Дышите спокойно: медленный вдох — и ещё более медленный выдох.",
        "Тяга приходит волной: она нарастает и затем стихает.",
        "Вы не обязаны действовать немедленно. Можно просто переждать.",
        "Прошлые волны тоже уходили. Эта уйдёт так же."
    )
    val waveElapsedSeconds = 15 * 60 - waveSecondsLeft
    val waveGuidanceIndex = (waveElapsedSeconds / 30) % waveGuidanceTexts.size
    val waveMinutesText = (waveSecondsLeft / 60).toString().padStart(2, '0')
    val waveSecondsText = (waveSecondsLeft % 60).toString().padStart(2, '0')

    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("${testPrefix}_card"),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.HealthAndSafety,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Экстренная помощь",
                    style = MaterialTheme.typography.titleLarge
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "При острой угрозе жизни звоните 112. Приложение работает офлайн и не может вызвать помощь автоматически.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(12.dp))
            Button(
                onClick = {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:112")))
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .testTag("${testPrefix}_call_112")
            ) {
                Icon(imageVector = Icons.Default.Phone, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Позвонить 112")
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Откроется номеронабиратель с номером 112 — нажмите вызов.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = "Доверенные контакты (звонок или СМС)",
                style = MaterialTheme.typography.labelLarge
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = nameInput,
                onValueChange = { nameInput = it },
                label = { Text("Имя близкого человека") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("${testPrefix}_name_input"),
                singleLine = true
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = phoneInput,
                onValueChange = { phoneInput = it.filter { ch -> ch.isDigit() } },
                label = { Text("Телефон (только цифры)") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("${testPrefix}_phone_input"),
                singleLine = true
            )
            Spacer(modifier = Modifier.height(10.dp))
            Button(
                onClick = {
                    onAddTrustedContact(TrustedContact(nameInput.trim(), phoneInput.trim()))
                    nameInput = ""
                    phoneInput = ""
                },
                enabled = nameInput.isNotBlank() && phoneInput.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 54.dp)
                    .testTag("${testPrefix}_add_contact")
            ) {
                Text("Добавить контакт")
            }

            if (trustedContacts.isEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Пока нет доверенных контактов. Добавьте близкого человека, чтобы быстро позвонить или отправить сообщение.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            trustedContacts.forEach { contact ->
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = contact.name,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = contact.phone,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = { onRemoveTrustedContact(contact) },
                        modifier = Modifier.testTag("${testPrefix}_delete_${contact.phone}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Удалить контакт",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_DIAL, Uri.parse("tel:${contact.phone}"))
                                )
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 54.dp)
                            .testTag("${testPrefix}_call_${contact.phone}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Phone,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Позвонить")
                    }
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(
                                        Intent.ACTION_SENDTO,
                                        Uri.parse("smsto:${contact.phone}")
                                    ).apply {
                                        putExtra(
                                            "sms_body",
                                            "Мне тяжело прямо сейчас. Позвони мне, пожалуйста, когда сможешь. " +
                                                "Это сообщение отправлено вручную из приложения Ясный Берег."
                                        )
                                    }
                                )
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 54.dp)
                            .testTag("${testPrefix}_sms_${contact.phone}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Sms,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("СМС")
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = "Тяга проходит волной — переждите 15 минут",
                style = MaterialTheme.typography.labelLarge
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "$waveMinutesText:$waveSecondsText",
                style = MaterialTheme.typography.displayMedium,
                color = MaterialTheme.colorScheme.primary
            )

            if (waveTimerRunning) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = waveGuidanceTexts[waveGuidanceIndex],
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (waveSecondsLeft == 0) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Волна позади. Если тяга не ослабла — позвоните близкому или 112.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        if (waveSecondsLeft <= 0) {
                            waveSecondsLeft = 15 * 60
                            waveTimerRunning = true
                        } else {
                            waveTimerRunning = !waveTimerRunning
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 54.dp)
                        .testTag("${testPrefix}_wave_timer_toggle")
                ) {
                    Icon(imageVector = Icons.Default.Timer, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = when {
                            waveTimerRunning -> "Пауза"
                            waveSecondsLeft <= 0 -> "Начать заново"
                            else -> "Начать 15 минут"
                        }
                    )
                }
                TextButton(
                    onClick = {
                        waveTimerRunning = false
                        waveSecondsLeft = 15 * 60
                    },
                    modifier = Modifier
                        .heightIn(min = 54.dp)
                        .testTag("${testPrefix}_wave_timer_reset")
                ) {
                    Text("Сбросить")
                }
            }
        }
    }
}
