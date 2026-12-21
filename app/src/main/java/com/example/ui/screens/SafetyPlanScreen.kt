package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.safety.SafetyPlanData

/**
 * Один шаг плана безопасности: ключ хранилища, заголовок, короткая подсказка
 * и подпись поля ввода. Заголовок берётся из SafetyPlanData.BLOCK_TITLES,
 * чтобы экран и печатная версия не расходились с хранилищем.
 */
private data class SafetyPlanBlockSpec(
    val key: String,
    val title: String,
    val hint: String,
    val fieldLabel: String
)

/** Фиксированный порядок шести шагов плана безопасности. */
private val SAFETY_PLAN_BLOCKS: List<SafetyPlanBlockSpec> = listOf(
    SafetyPlanBlockSpec(
        key = SafetyPlanData.KEY_WARNING_SIGNS,
        title = SafetyPlanData.BLOCK_TITLES.getValue(SafetyPlanData.KEY_WARNING_SIGNS),
        hint = "Что происходит со мной перед срывом: мысли, настроение, ситуации",
        fieldLabel = "Мои признаки перед срывом"
    ),
    SafetyPlanBlockSpec(
        key = SafetyPlanData.KEY_INTERNAL_COPING,
        title = SafetyPlanData.BLOCK_TITLES.getValue(SafetyPlanData.KEY_INTERNAL_COPING),
        hint = "Проверенные способы переждать тягу: дыхание, прогулка, душ, любимое занятие",
        fieldLabel = "Мои способы справиться"
    ),
    SafetyPlanBlockSpec(
        key = SafetyPlanData.KEY_DISTRACTION,
        title = SafetyPlanData.BLOCK_TITLES.getValue(SafetyPlanData.KEY_DISTRACTION),
        hint = "К кому заглянуть и куда пойти, чтобы переключиться и не остаться наедине с тягой",
        fieldLabel = "Люди и места"
    ),
    SafetyPlanBlockSpec(
        key = SafetyPlanData.KEY_PEOPLE_TO_CALL,
        title = SafetyPlanData.BLOCK_TITLES.getValue(SafetyPlanData.KEY_PEOPLE_TO_CALL),
        hint = "Запишите имена и телефоны близких, которым можно позвонить в трудную минуту",
        fieldLabel = "Имена и телефоны"
    ),
    SafetyPlanBlockSpec(
        key = SafetyPlanData.KEY_PROFESSIONALS,
        title = SafetyPlanData.BLOCK_TITLES.getValue(SafetyPlanData.KEY_PROFESSIONALS),
        hint = "Телефоны врача, психолога и бесплатных линий помощи, по которым можно обратиться",
        fieldLabel = "Контакты специалистов"
    ),
    SafetyPlanBlockSpec(
        key = SafetyPlanData.KEY_SAFE_PLACES,
        title = SafetyPlanData.BLOCK_TITLES.getValue(SafetyPlanData.KEY_SAFE_PLACES),
        hint = "Места рядом с домом, где нет алкоголя и где вы чувствуете себя спокойно",
        fieldLabel = "Безопасные места"
    )
)

/**
 * Экран «Мой план безопасности»: шесть шагов с подсказками, зашифрованное
 * хранение через ViewModel (SafetyPlanRepository) и печать/PDF через
 * MainActivity. Поля не очищаются после сохранения — подтверждение
 * показывает родительский экран.
 */
@Composable
fun SafetyPlanScreen(
    initialPlan: SafetyPlanData,
    onSavePlan: (SafetyPlanData) -> Unit,
    onPrintPlan: (SafetyPlanData) -> Unit,
    onBackToHome: () -> Unit
) {
    BackHandler(onBack = onBackToHome)

    // Текст каждого блока инициализируется ранее сохранённым планом;
    // экран никогда не затирает введённое сам, даже после сохранения.
    val blockTexts = remember {
        mutableStateMapOf<String, String>().apply {
            SAFETY_PLAN_BLOCKS.forEach { spec ->
                put(spec.key, initialPlan.blocks[spec.key].orEmpty())
            }
        }
    }

    // Снимок текущего плана собирается в момент нажатия кнопки.
    val currentPlan = {
        SafetyPlanData(
            blocks = SAFETY_PLAN_BLOCKS.associate { spec ->
                spec.key to (blockTexts[spec.key] ?: "")
            }
        )
    }

    // Сохранять можно только непустой план: хотя бы один блок заполнен.
    val anyBlockFilled = SAFETY_PLAN_BLOCKS.any { spec ->
        !blockTexts[spec.key].isNullOrBlank()
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Мой план безопасности",
                style = MaterialTheme.typography.headlineMedium
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "План безопасности — личная памятка на трудный момент. " +
                    "Заполняется по шагам, хранится зашифрованным только на этом устройстве. " +
                    "Это не замена помощи специалиста.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        items(SAFETY_PLAN_BLOCKS, key = { it.key }) { spec ->
            ElevatedCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("safety_plan_block_${spec.key}"),
                colors = CardDefaults.elevatedCardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(
                        text = spec.title,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = spec.hint,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = blockTexts[spec.key] ?: "",
                        onValueChange = { blockTexts[spec.key] = it },
                        label = { Text(spec.fieldLabel) },
                        minLines = 3,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("safety_plan_input_${spec.key}")
                    )
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = { onSavePlan(currentPlan()) },
                    enabled = anyBlockFilled,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 56.dp)
                        .testTag("safety_plan_save")
                ) {
                    Icon(imageVector = Icons.Default.Save, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Сохранить план",
                        style = MaterialTheme.typography.titleMedium
                    )
                }
                OutlinedButton(
                    onClick = { onPrintPlan(currentPlan()) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 56.dp)
                        .testTag("safety_plan_print")
                ) {
                    Icon(imageVector = Icons.Default.Print, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Печать / PDF",
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}
