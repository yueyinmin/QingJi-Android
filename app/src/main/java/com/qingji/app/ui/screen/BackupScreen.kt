package com.qingji.app.ui.screen

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.qingji.app.data.backup.RestoreMode
import com.qingji.app.domain.AppClock
import com.qingji.app.domain.ExportFilter
import com.qingji.app.domain.MealRules
import com.qingji.app.ui.components.AppBottomSheet
import com.qingji.app.ui.components.PageTopBar
import com.qingji.app.ui.components.PrimaryButton
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.platform.BackupShare
import com.qingji.app.ui.screen.settings.ConfirmDialog
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.viewmodel.BackupViewModel
import java.time.YearMonth
import com.qingji.app.ui.i18n.s

/**
 * ============================================================
 * 数据备份与导出（M9）
 * ------------------------------------------------------------
 * 三条路：
 * 1. 导出备份包（带图片） —— 换手机用这份，覆盖档案 / 饮食 / 体重 / 饮水 / 日记 / 围度 /
 *    运动 / 断食 / 训练 / 自律等记录类数据；不含 68 个设置项、食物搜索历史、照片文件本身、AI Key；
 * 2. 导出饮食 CSV —— 想在 Excel 里自己分析用；
 * 3. 导入 JSON —— 覆盖恢复（记录类数据），二次确认后才执行。
 *
 * 文件写在 App 私有外部目录，用系统分享发出去（微信/网盘/邮箱）。
 * 这样做不需要任何存储权限，安卓 10 之后的沙盒规则也能过。
 * ============================================================
 */
@Composable
fun BackupScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    // TASK-06：任务状态与结果都交给 BackupViewModel，UI 只负责显示与转发操作。
    val vm: BackupViewModel = viewModel()
    val busy by vm.busy.collectAsState()
    val lastFile by vm.lastFile.collectAsState()
    val importResult by vm.importResult.collectAsState()
    val message by vm.message.collectAsState()
    val backupPreview by vm.preview.collectAsState()
    val restoreReport by vm.restoreReport.collectAsState()

    // QJ-NEXT-A：恢复方式默认覆盖，用户可改成合并（只补没有的记录）
    var restoreMode by remember { mutableStateOf(RestoreMode.REPLACE) }

    // 一次性提示：弹完立刻消费掉，转屏不会重复弹
    LaunchedEffect(message) {
        message?.let {
            Toast.makeText(
                context,
                it.text,
                if (it.long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT
            ).show()
            vm.consumeMessage()
        }
    }

    // 选完文件先挂在这里，等用户点「查看摘要」再只读解析
    var pendingUri by remember { mutableStateOf<Uri?>(null) }
    // 摘要确认阶段要记得是哪个文件，不能丢
    var inspectedUri by remember { mutableStateOf<Uri?>(null) }

    // v3.4.0：CSV 导出范围。null / 空集合都表示「不限」，老用户默认行为不变。
    var exportMonth by remember { mutableStateOf<YearMonth?>(null) }
    var exportMeals by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showMonthPicker by remember { mutableStateOf(false) }

    // 选文件（导入用）。用 */* 是因为有些文件管理器把 .json 报成 octet-stream
    val pickFile = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) pendingUri = uri
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(PageBackground)
    ) {
        PageTopBar(title = s("数据备份与导出"), onBack = onBack)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            // ---------- 换机与数据迁移（v1.4.2：从设置主页「关于」并进来） ----------
            // 原「设置 → 关于 → 换机与数据迁移」独立入口已删除，说明统一放这里。
            SectionCard {
                Text(
                    text = s("换机与数据迁移"),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = s("轻记的数据全部存在本机，不上云、不需要账号。换手机两步：\\n") +
                        s("1. 旧手机：用下面的「导出备份包（带图片）」→ 系统分享发到微信 / 网盘；\\n") +
                        s("2. 新手机：装好轻记 → 用下面的「导入」→ 选中那个备份文件。"),
                    fontSize = 12.sp,
                    color = TextPrimary,
                    lineHeight = 19.sp
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = s("备份文件实际包含什么"),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = QingJiGreenDark
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = s("✅ 包含：个人档案、饮食记录、体重、饮水、日记、围度、运动、断食、训练、自律等记录类数据，以及照片条目；")
                        + s("v9 起还包含 AI 管家的对话、长期记忆与提醒历史。\\n") +
                        s("❌ 不包含：68 个设置项、食物搜索历史、AI 聊天附件图片（隐私优先，不打包）、AI Key（单独加密存在系统 Keystore）。\\n\\n") +
                        s("所以备份不是「完整克隆设备」：换机后设置要重新调一遍，饮食/日记/进度照片随备份包一起走，聊天图片不随包，") +
                        s("AI Key 要重新填一次。JSON 里没有的数据不会被恢复。"),
                    fontSize = 11.sp,
                    color = TextSecondary,
                    lineHeight = 18.sp
                )
            }

            Spacer(Modifier.height(12.dp))

            // ---------- 导出 ----------
            SectionCard {
                Text(
                    text = s("导出"),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = s("导出的文件会放在 App 私有目录，然后用系统分享发到微信 / 网盘 / 邮箱。"),
                    fontSize = 11.sp,
                    color = TextSecondary
                )
                Spacer(Modifier.height(4.dp))
                // 阶段 L：v9 起文件里带 AI 对话，分享前得让人知道这一点
                Text(
                    text = s("文件里包含你的 AI 对话与长期记忆，分享出去前请确认接收方能看这些内容。"),
                    fontSize = 11.sp,
                    color = QingJiGreenDark
                )
                Spacer(Modifier.height(12.dp))

                PrimaryButton(
                    text = if (busy) s("正在导出…") else s("导出备份包（带图片，换手机用这个）"),
                    enabled = !busy,
                    onClick = { vm.exportJson() }
                )

                Spacer(Modifier.height(16.dp))

                // ---------- CSV 导出范围（v3.4.0） ----------
                Text(
                    text = s("CSV 导出范围"),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = s("只影响下面的饮食 CSV；备份包始终导出全部记录，不受这里筛选影响。"),
                    fontSize = 11.sp,
                    color = TextSecondary
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = exportMonth?.let { s("时间：") + (it.year) + s(" 年 ") + (it.monthValue) + s(" 月") }
                        ?: s("时间：全部（点这里选月份）"),
                    fontSize = 12.sp,
                    color = QingJiGreenDark,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(QingJiGreenLight)
                        .clickable { showMonthPicker = true }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                )
                Spacer(Modifier.height(8.dp))
                Text(text = s("餐次（不选 = 全部）"), fontSize = 11.sp, color = TextSecondary)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MealRules.ALL.forEach { meal ->
                        val selected = meal in exportMeals
                        Text(
                            text = MealRules.label(meal),
                            fontSize = 12.sp,
                            color = if (selected) androidx.compose.ui.graphics.Color.White else TextSecondary,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (selected) QingJiGreen else QingJiGreenLight)
                                .clickable {
                                    exportMeals = if (selected) exportMeals - meal else exportMeals + meal
                                }
                                .padding(vertical = 8.dp)
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = s("本次导出：") + (ExportFilter.describe(exportMonth, exportMeals)),
                    fontSize = 11.sp,
                    color = TextSecondary
                )

                Spacer(Modifier.height(12.dp))

                PrimaryButton(
                    text = if (busy) s("正在导出…") else s("导出饮食记录 CSV（Excel 能开）"),
                    enabled = !busy,
                    onClick = { vm.exportCsv(exportMonth, exportMeals) }
                )

                lastFile?.let { file ->
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(QingJiGreenLight)
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(file.name, fontSize = 12.sp, color = QingJiGreenDark)
                            Text(
                                text = vm.sizeText(file.length()),
                                fontSize = 11.sp,
                                color = TextSecondary
                            )
                            Text(
                                text = s("未包含：68 个设置项、食物搜索历史、AI 聊天附件图片、AI Key"),
                                fontSize = 10.sp,
                                color = TextSecondary
                            )
                        }
                        Text(
                            text = s("分享出去"),
                            fontSize = 13.sp,
                            color = QingJiGreen,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(androidx.compose.ui.graphics.Color.White)
                                .clickable { BackupShare.send(context, file) }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                Text(
                    text = s("目录：") + (vm.backupDirPath()),
                    fontSize = 10.sp,
                    color = TextSecondary
                )
            }

            Spacer(Modifier.height(12.dp))

            // ---------- 导入 ----------
            SectionCard {
                Text(
                    text = s("导入（覆盖 / 合并恢复）"),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = s("支持新版 .qjbackup（带真实图片附件）和旧版 JSON。会先解析出摘要给你看，") +
                        s("确认后才写库。覆盖 = 清空后灌入；合并 = 只补本机没有的记录。\\n") +
                        s("拿不准就先在上面导一份现在的备份保底。"),
                    fontSize = 11.sp,
                    color = TextSecondary,
                    lineHeight = 17.sp
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { restoreMode = RestoreMode.REPLACE },
                        enabled = restoreMode != RestoreMode.REPLACE
                    ) { Text(s("覆盖恢复")) }
                    Button(
                        onClick = { restoreMode = RestoreMode.MERGE },
                        enabled = restoreMode != RestoreMode.MERGE
                    ) { Text(s("合并导入")) }
                }
                Spacer(Modifier.height(8.dp))
                PrimaryButton(
                    text = s("选择备份文件（JSON / .qjbackup）"),
                    enabled = !busy,
                    onClick = { pickFile.launch(arrayOf("application/json", "application/octet-stream", "text/plain", "*/*")) }
                )

                importResult?.let { text ->
                    Spacer(Modifier.height(10.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(QingJiGreenLight)
                            .padding(10.dp)
                    ) {
                        Text(text, fontSize = 12.sp, color = QingJiGreenDark)
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // ---------- 说明 ----------
            SectionCard {
                Text(
                    text = s("几点说明"),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
                Spacer(Modifier.height(8.dp))
                listOf(
                    s("备份包包含记录与饮食/日记/进度照片 —— 68 个设置项、食物搜索历史、AI 聊天附件图片、AI Key 不包含，换机后需要重新设置 / 重新配置。")
                        + s("（v9 起 AI 管家的对话与长期记忆会一起备份，它们也是记录。）"),
                    s("API Key 不在备份里 —— Key 单独加密存在系统 Keystore，导出时根本读不到，所以新手机要重新填一次。"),
                    s("饮食/日记/进度照片随备份包走；AI 聊天附件图片不打包，恢复后聊天里不显示图片。"),
                    s("CSV 只导饮食记录 —— 可以按月份、按餐次筛选，方便在 Excel 里做分析，但它不是备份，不能用来恢复。"),
                    s("卸载 App 会清掉私有目录 —— 导出后请务必用「分享出去」把文件发到别的地方。")
                ).forEach { line ->
                    Row(modifier = Modifier.padding(bottom = 6.dp)) {
                        Text("· ", fontSize = 12.sp, color = QingJiGreen)
                        Text(line, fontSize = 12.sp, color = TextSecondary, lineHeight = 18.sp)
                    }
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }

    // 月份选择：年份左右翻 + 12 个月格子，外加「不限月份」
    if (showMonthPicker) {
        AppBottomSheet(
            title = s("选择导出月份"),
            subtitle = s("只影响饮食记录 CSV，JSON 备份不受影响"),
            onDismiss = { showMonthPicker = false }
        ) {
            var viewYear by remember { mutableStateOf(exportMonth?.year ?: AppClock.today().year) }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = s("上一年"),
                    fontSize = 12.sp,
                    color = QingJiGreenDark,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(QingJiGreenLight)
                        .clickable { viewYear -= 1 }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
                Text(text = "" + (viewYear) + s(" 年"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Text(
                    text = s("下一年"),
                    fontSize = 12.sp,
                    color = QingJiGreenDark,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(QingJiGreenLight)
                        .clickable { viewYear += 1 }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
            Spacer(Modifier.height(12.dp))
            (1..12).chunked(4).forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    row.forEach { m ->
                        val selected = exportMonth == YearMonth.of(viewYear, m)
                        Text(
                            text = "" + (m) + s("月"),
                            fontSize = 13.sp,
                            color = if (selected) androidx.compose.ui.graphics.Color.White else TextPrimary,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (selected) QingJiGreen else QingJiGreenLight)
                                .clickable {
                                    exportMonth = YearMonth.of(viewYear, m)
                                    showMonthPicker = false
                                }
                                .padding(vertical = 10.dp)
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            Text(
                text = s("不限月份（导出全部时间）"),
                fontSize = 13.sp,
                color = QingJiGreenDark,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        exportMonth = null
                        showMonthPicker = false
                    }
                    .padding(vertical = 10.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }

    // 第一道确认：选完文件先解析摘要（只读），绝不在这里写库
    pendingUri?.let { uri ->
        ConfirmDialog(
            title = s("先看看这份备份？"),
            body = if (restoreMode == RestoreMode.REPLACE) {
                s("下一步会先只读解析这份备份，把时间、包含的内容、附件数和警告列给你看。") +
                    s("确认摘要后才会清空本机记录并灌入。AI Key 与 68 个设置项不会随备份走。")
            } else {
                s("下一步会先只读解析这份备份。合并模式只补本机没有的记录，") +
                    s("档案、训练、自律、品牌/食物组与 AI 数据保持本机现状。")
            },
            confirmText = s("查看摘要"),
            onConfirm = {
                pendingUri = null
                inspectedUri = uri
                vm.inspect(uri)
            },
            onDismiss = { pendingUri = null }
        )
    }

    // 第二道确认：解析摘要。用户点确认后才真正写库。
    backupPreview?.let { preview ->
        ConfirmDialog(
            title = s("确认导入？"),
            body = preview.summary + "\n" +
                preview.warnings.joinToString("\n") + "\n\n" +
                s("确认后将按「") + s(if (restoreMode == RestoreMode.REPLACE) s("覆盖") else s("合并")) + s("」方式写入。"),
            confirmText = s("确认导入"),
            onConfirm = {
                vm.consumePreview()
                inspectedUri?.let { vm.importV2(it, restoreMode) }
                inspectedUri = null
            },
            onDismiss = {
                vm.consumePreview()
                inspectedUri = null
            }
        )
    }

    restoreReport?.let { report ->
        ConfirmDialog(
            title = s("导入结果"),
            body = report.summary + s("\\n附件已写入：") + (report.attachmentsInstalled) + s(" 个\\n") +
                (if (report.warnings.isEmpty()) s("没有警告。") else report.warnings.joinToString("\n")),
            confirmText = s("知道了"),
            onConfirm = { vm.consumeRestoreReport() },
            onDismiss = { vm.consumeRestoreReport() }
        )
    }
}
