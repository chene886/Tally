package com.example.budgetapp.miuix

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.budgetapp.util.AssistantConfig
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.extra.SuperArrow
import top.yukonga.miuix.kmp.theme.MiuixTheme

private fun Float.toInputText(): String = if (this > 0f) this.toString() else ""

// =========================================================================
// 加班薪资标准页
// =========================================================================

@Composable
fun MiuixOvertimeSettingsPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val config = remember { AssistantConfig(context) }
    var base by remember { mutableStateOf(config.monthlyBaseSalary.toInputText()) }
    var weekday by remember { mutableStateOf(config.weekdayOvertimeRate.toInputText()) }
    var holiday by remember { mutableStateOf(config.holidayOvertimeRate.toInputText()) }

    MiuixAdaptiveScaffold(title = "加班薪资标准", onBack = onBack) { paddingValues, listState ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 12.dp,
                end = 12.dp,
                top = paddingValues.calculateTopPadding() + 10.dp,
                bottom = paddingValues.calculateBottomPadding() + 20.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                SmallTitle(text = "薪资标准")
                MiuixSubPageCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        val keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                        TextField(
                            value = base,
                            onValueChange = { base = it },
                            label = "每月底薪",
                            keyboardOptions = keyboard,
                            singleLine = true
                        )
                        TextField(
                            value = weekday,
                            onValueChange = { weekday = it },
                            label = "工作日时薪",
                            keyboardOptions = keyboard,
                            singleLine = true
                        )
                        TextField(
                            value = holiday,
                            onValueChange = { holiday = it },
                            label = "节假日(周末)时薪",
                            keyboardOptions = keyboard,
                            singleLine = true
                        )
                    }
                }
            }

            item {
                Text(
                    text = "留空表示 0。保存后用于记账助手的加班费自动计算。",
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(horizontal = 6.dp)
                )
            }

            item {
                TextButton(
                    text = "保存",
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    onClick = {
                        try {
                            val b = if (base.isBlank()) 0f else base.trim().toFloat()
                            val w = if (weekday.isBlank()) 0f else weekday.trim().toFloat()
                            val h = if (holiday.isBlank()) 0f else holiday.trim().toFloat()
                            config.monthlyBaseSalary = b
                            config.weekdayOvertimeRate = w
                            config.holidayOvertimeRate = h
                            Toast.makeText(context, "设置已保存", Toast.LENGTH_SHORT).show()
                            onBack()
                        } catch (_: NumberFormatException) {
                            Toast.makeText(context, "输入格式错误", Toast.LENGTH_SHORT).show()
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

// =========================================================================
// 数据备份与恢复页
// =========================================================================

@Composable
fun MiuixBackupRestorePage(
    onBack: () -> Unit,
    onAction: (String) -> Unit
) {
    val context = LocalContext.current
    var hasBackupPassphrase by remember {
        mutableStateOf(com.example.budgetapp.security.SecurityStore.hasBackupPassphrase(context))
    }
    var showPassphraseDialog by remember { mutableStateOf(false) }
    var passphraseInput by remember { mutableStateOf("") }
    var passphraseConfirm by remember { mutableStateOf("") }

    MiuixAdaptiveScaffold(title = "数据备份与恢复", onBack = onBack) { paddingValues, listState ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 12.dp,
                end = 12.dp,
                top = paddingValues.calculateTopPadding() + 10.dp,
                bottom = paddingValues.calculateBottomPadding() + 20.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                SmallTitle(text = "本应用数据")
                MiuixSubPageCard(modifier = Modifier.fillMaxWidth()) {
                    SuperArrow(title = "导出数据 (Zip)", onClick = { onAction("export_zip") })
                    SuperArrow(title = "导入数据 (Zip)", onClick = { onAction("import_zip") })
                    SuperArrow(title = "导出账单 (Excel)", onClick = { onAction("export_excel") })
                    SuperArrow(title = "导入账单 (Excel)", onClick = { onAction("import_excel") })
                    SuperArrow(title = "导出账单模板 (CSV)", onClick = { onAction("export_template") })
                }
            }

            item {
                SmallTitle(text = "备份加密")
                MiuixSubPageCard(modifier = Modifier.fillMaxWidth()) {
                    SuperArrow(
                        title = "备份口令",
                        summary = if (hasBackupPassphrase) {
                            "已设置 · 导出与 WebDAV 备份将加密（AES-256），导入时需输口令"
                        } else {
                            "未设置 · 备份为明文，拿到文件即可读全部账目，建议设置"
                        },
                        onClick = {
                            passphraseInput = ""
                            passphraseConfirm = ""
                            showPassphraseDialog = true
                        }
                    )
                }
            }

            item {
                SmallTitle(text = "分类预设")
                MiuixSubPageCard(modifier = Modifier.fillMaxWidth()) {
                    SuperArrow(title = "导出分类预设 (JSON)", onClick = { onAction("export_category") })
                    SuperArrow(title = "导入分类预设 (JSON)", onClick = { onAction("import_category") })
                }
            }

            item {
                SmallTitle(text = "从其他记账应用导入")
                MiuixSubPageCard(modifier = Modifier.fillMaxWidth()) {
                    SuperArrow(title = "钱迹 (JSON/CSV)", onClick = { onAction("import_external") })
                    SuperArrow(title = "蜜蜂记账 (CSV)", onClick = { onAction("import_beecount") })
                    SuperArrow(title = "一木记账 (xls)", onClick = { onAction("import_yimu") })
                    SuperArrow(title = "咔皮记账 (xlsx)", onClick = { onAction("import_kapi") })
                    SuperArrow(title = "小青账 (CSV)", onClick = { onAction("import_xiaoqing") })
                    SuperArrow(title = "飞鸭记账 (CSV)", onClick = { onAction("import_feiya") })
                    SuperArrow(title = "Verifin (Zip/JSON)", onClick = { onAction("import_verifin") })
                }
            }

            item {
                SmallTitle(text = "从支付平台导入")
                MiuixSubPageCard(modifier = Modifier.fillMaxWidth()) {
                    SuperArrow(title = "小米钱包 (xls)", onClick = { onAction("import_xiaomi") })
                    SuperArrow(title = "微信账单 (xlsx)", onClick = { onAction("import_wechat") })
                    SuperArrow(title = "支付宝账单 (CSV)", onClick = { onAction("import_alipay") })
                }
            }
        }

        WindowDialog(
            show = showPassphraseDialog,
            title = if (hasBackupPassphrase) "修改备份口令" else "设置备份口令",
            summary = "设置后，导出的 Zip 与 WebDAV 备份都会用口令加密；" +
                "在新设备导入时需要输入同一口令。口令遗忘将无法恢复加密备份，请妥善保管。" +
                if (hasBackupPassphrase) "留空保存表示清除口令（之后备份恢复明文）。" else "",
            onDismissRequest = { showPassphraseDialog = false }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TextField(
                    value = passphraseInput,
                    onValueChange = { passphraseInput = it.replace("\r", "").replace("\n", "") },
                    label = "备份口令（至少 6 位）",
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                TextField(
                    value = passphraseConfirm,
                    onValueChange = { passphraseConfirm = it.replace("\r", "").replace("\n", "") },
                    label = "再次输入确认",
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TextButton(
                        text = "取消",
                        onClick = { showPassphraseDialog = false },
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        text = "保存",
                        onClick = {
                            val pwd = passphraseInput
                            when {
                                pwd.isEmpty() && hasBackupPassphrase -> {
                                    com.example.budgetapp.security.SecurityStore
                                        .setBackupPassphrase(context, "")
                                    hasBackupPassphrase = false
                                    showPassphraseDialog = false
                                    Toast.makeText(context, "备份口令已清除，之后备份为明文", Toast.LENGTH_LONG).show()
                                }
                                pwd.length < 6 -> Toast.makeText(
                                    context, "口令至少 6 位", Toast.LENGTH_SHORT
                                ).show()
                                pwd != passphraseConfirm -> Toast.makeText(
                                    context, "两次输入不一致", Toast.LENGTH_SHORT
                                ).show()
                                else -> {
                                    com.example.budgetapp.security.SecurityStore
                                        .setBackupPassphrase(context, pwd)
                                    hasBackupPassphrase = true
                                    showPassphraseDialog = false
                                    Toast.makeText(context, "备份口令已设置，之后备份将加密", Toast.LENGTH_LONG).show()
                                }
                            }
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.textButtonColorsPrimary()
                    )
                }
            }
        }
    }
}
