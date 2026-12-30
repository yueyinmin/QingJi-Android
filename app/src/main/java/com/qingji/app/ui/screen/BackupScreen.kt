package com.qingji.app.ui.screen
import com.qingji.app.ui.guide.GuideId
import com.qingji.app.ui.guide.RegisterGuidePrepare
import com.qingji.app.ui.guide.guideAnchor
import com.qingji.app.ui.guide.scrollToGuideAnchor
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.Icons

import com.qingji.app.ui.components.qingJiVerticalScrollWithEdgeFade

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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalDensity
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
import com.qingji.app.ui.components.ExportDestinationChooser
import com.qingji.app.ui.components.PageTopBar
import com.qingji.app.ui.components.PrimaryButton
import com.qingji.app.ui.components.SecondaryButton
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.platform.BackupShare
import com.qingji.app.ui.screen.settings.ConfirmDialog
import androidx.compose.ui.graphics.Color
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.ScreenBackground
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
 * 导出后自动存一份到 Download/QingJi（普通文件管理器打开「下载」就能找到，
 * 安卓 10+ 走 MediaStore 不需要存储权限），也可以「另存到」自己选位置或系统分享。
 * 以前只写 App 私有外部目录并把路径显示给用户——那个目录普通文件管理器根本进不去，
 * 备份等于找不到。私有目录那份保留给分享用，旧备份在页面上列出来供分享/另存。
 * ============================================================
 */
@Composable
fun BackupScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val guideScrollState = rememberScrollState()
    val guideDensity = LocalDensity.current
    // 导出按钮在长页下方：聚光 prepare 先滚到锚点再展示，不跳步吞掉
    RegisterGuidePrepare(GuideId.BACKUP) { anchor ->
        if (anchor == "backup_export") {
            scrollToGuideAnchor(guideScrollState, anchor, with(guideDensity) { 120.dp.toPx() })
        } else false
    }
    // TASK-06：任务状态与结果都交给 BackupViewModel，UI 只负责显示与转发操作。
    val vm: BackupViewModel = viewModel()
    val busy by vm.busy.collectAsState()
    val weeklyAutoBackup by vm.weeklyAutoBackup.collectAsState()
    val lastFile by vm.lastFile.collectAsState()
    val importResult by vm.importResult.collectAsState()
    val message by vm.message.collectAsState()
    val backupPreview by vm.preview.collectAsState()
    val restoreReport by vm.restoreReport.collectAsState()
    val exportReport by vm.exportReport.collectAsState()
    val existingBackups by vm.existingBackups.collectAsState()
    val pendingSaveAs by vm.pendingSaveAs.collectAsState()
    val pendingShare by vm.pendingShare.collectAsState()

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
    var showCsv by remember { mutableStateOf(false) }
    var showNotes by remember { mutableStateOf(false) }

    // 选文件（导入用）。用 */* 是因为有些文件管理器把 .json 报成 octet-stream
    val pickFile = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) pendingUri = uri
    }

    // 「另存到」：系统文件选择器让用户自己选保存位置（默认就是下载/文档）。
    // CreateDocument 的 MIME 在构造时定死，备份包和 CSV 各一个启动器。
    var saveAsFile by remember { mutableStateOf<java.io.File?>(null) }
    val createBackupDoc = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val file = saveAsFile
        saveAsFile = null
        if (uri != null && file != null) vm.saveCopyTo(uri, file)
    }
    val createCsvDoc = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        val file = saveAsFile
        saveAsFile = null
        if (uri != null && file != null) vm.saveCopyTo(uri, file)
    }
    fun saveAs(file: java.io.File) {
        saveAsFile = file
        if (file.extension.lowercase() == "csv") createCsvDoc.launch(file.name)
        else createBackupDoc.launch(file.name)
    }

    // 先选位置与方式再导出：备份包/CSV 共用 ExportDestinationChooser。
    var exportChooserFor by remember { mutableStateOf<String?>(null) } // "backup" / "csv"
    LaunchedEffect(pendingSaveAs) {
        pendingSaveAs?.let { file ->
            vm.consumePendingSaveAs()
            saveAs(file)
        }
    }
    LaunchedEffect(pendingShare) {
        pendingShare?.let { file ->
            vm.consumePendingShare()
            runCatching { BackupShare.send(context, file) }
        }
    }
    exportChooserFor?.let { kind ->
        ExportDestinationChooser(
            title = if (kind == "csv") "导出 CSV" else "导出备份包",
            onPick = { destination ->
                exportChooserFor = null
                if (kind == "csv") vm.exportCsv(exportMonth, exportMeals, destination)
                else vm.exportJson(destination)
            },
            onDismiss = { exportChooserFor = null }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ScreenBackground)
    ) {
        PageTopBar(title = s("数据备份与导出"), onBack = onBack)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .qingJiVerticalScrollWithEdgeFade(guideScrollState)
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
                    text = s("数据全在本机，不上云、不用账号。"),
                    fontSize = 12.sp,
                    color = TextSecondary
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = s("1. 旧手机：导出备份包，先选保存到下载、自选位置或分享到微信 / 网盘"),
                    fontSize = 13.sp,
                    color = TextPrimary,
                    lineHeight = 19.sp
                )
                Text(
                    text = s("2. 新手机：装好轻记，导入那个备份文件"),
                    fontSize = 13.sp,
                    color = TextPrimary,
                    lineHeight = 19.sp
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = s("包含：全部记录、饮食/日记/进度照片、AI 对话与长期记忆"),
                    fontSize = 12.sp,
                    color = TextSecondary,
                    lineHeight = 17.sp
                )
                Text(
                    text = s("不包含：设置项、AI 聊天图片、AI Key（换机后重新设置）"),
                    fontSize = 12.sp,
                    color = TextSecondary,
                    lineHeight = 17.sp
                )
                Text(
                    text = s("系统云备份已关闭，不会自动上传。卸载重装用备份包恢复。"),
                    fontSize = 12.sp,
                    color = TextSecondary,
                    lineHeight = 17.sp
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
                Spacer(Modifier.height(12.dp))

                PrimaryButton(
                    text = if (busy) s("正在导出…") else s("导出备份包"),
                    enabled = !busy,
                    onClick = { exportChooserFor = "backup" },
                    modifier = Modifier.guideAnchor("backup_export")
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = s("含 AI 对话与长期记忆，分享前确认接收方。"),
                    fontSize = 12.sp,
                    color = QingJiGreenDark,
                    lineHeight = 16.sp
                )

                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = s("每周自动备份"),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        Text(
                            text = s("存 Download/QingJi，留最近 4 份"),
                            fontSize = 12.sp,
                            color = TextSecondary,
                            lineHeight = 16.sp
                        )
                    }
                    Switch(
                        checked = weeklyAutoBackup,
                        onCheckedChange = { vm.setWeeklyAutoBackup(it) }
                    )
                }

                Spacer(Modifier.height(16.dp))

                // ---------- CSV 导出（次级，默认折叠） ----------
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { showCsv = !showCsv }
                        .padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = s("饮食 CSV（Excel 分析用，不是备份）"),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Icon(
                        if (showCsv) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = null, tint = TextSecondary, modifier = Modifier.size(20.dp)
                    )
                }
                if (showCsv) {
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
                Text(text = s("餐次（不选 = 全部）"), fontSize = 12.sp, color = TextSecondary)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MealRules.ALL.forEach { meal ->
                        val selected = meal in exportMeals
                        Text(
                            text = s(MealRules.label(meal)),
                            fontSize = 12.sp,
                            color = if (selected) Color.White else TextSecondary,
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
                    fontSize = 12.sp,
                    color = TextSecondary
                )

                Spacer(Modifier.height(12.dp))

                SecondaryButton(
                    text = if (busy) s("正在导出…") else s("导出 CSV"),
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { exportChooserFor = "csv" }
                )
                }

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
                                fontSize = 12.sp,
                                color = TextSecondary
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = s("分享出去"),
                                fontSize = 13.sp,
                                color = QingJiGreen,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(CardWhite)
                                    .clickable { BackupShare.send(context, file) }
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = s("另存到…"),
                                fontSize = 13.sp,
                                color = QingJiGreen,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(CardWhite)
                                    .clickable { saveAs(file) }
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Text(
                    text = s("导出时先选位置：保存到 Download/QingJi 用文件管理器打开「下载」就能找到，也可以自选位置或直接分享。"),
                    fontSize = 12.sp,
                    color = TextSecondary,
                    lineHeight = 17.sp
                )

                // 旧版本导出的备份困在私有目录里文件管理器找不到，这里直接列出来。
                if (existingBackups.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = s("本机已有的备份/日志"),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = s("以前导出的也在这里，不用去文件管理器里找，点分享或另存就能拿走。"),
                        fontSize = 12.sp,
                        color = TextSecondary,
                        lineHeight = 17.sp
                    )
                    existingBackups.forEach { file ->
                        Spacer(Modifier.height(8.dp))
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
                                    fontSize = 12.sp,
                                    color = TextSecondary
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = s("分享出去"),
                                    fontSize = 13.sp,
                                    color = QingJiGreen,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(CardWhite)
                                        .clickable { BackupShare.send(context, file) }
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = s("另存到…"),
                                    fontSize = 13.sp,
                                    color = QingJiGreen,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(CardWhite)
                                        .clickable { saveAs(file) }
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = s("删除"),
                                    fontSize = 13.sp,
                                    color = TextSecondary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(CardWhite)
                                        .clickable { vm.deleteExisting(file) }
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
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
                    text = s("先解析摘要，确认后才写库。覆盖 = 清空后灌入；合并 = 只补没有的记录。"),
                    fontSize = 12.sp,
                    color = TextSecondary,
                    lineHeight = 17.sp
                )
                Text(
                    text = s("拿不准就先在上面导一份现在的备份保底。"),
                    fontSize = 12.sp,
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
                    text = s("选择备份文件"),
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

            // ---------- 说明（默认折叠） ----------
            SectionCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { showNotes = !showNotes }
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = s("几点说明"),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Icon(
                        if (showNotes) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = null, tint = TextSecondary, modifier = Modifier.size(20.dp)
                    )
                }
                if (showNotes) {
                    Spacer(Modifier.height(8.dp))
                    listOf(
                        s("设置项和 AI Key 不随备份走，换机后重新设置、重新填 Key。"),
                        s("AI 聊天附件图片不打包，恢复后聊天里不显示图片。"),
                        s("CSV 只是饮食记录导出，不能用来恢复。"),
                        s("Download/QingJi 里的备份用文件管理器就能找到；换机前再分享到微信 / 网盘留一份更稳。")
                    ).forEach { line ->
                        Row(modifier = Modifier.padding(bottom = 6.dp)) {
                            Text("· ", fontSize = 12.sp, color = QingJiGreen)
                            Text(line, fontSize = 12.sp, color = TextSecondary, lineHeight = 18.sp)
                        }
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
                            color = if (selected) Color.White else TextPrimary,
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

    // P1-8：导出不完整（AI 读失败/附件丢失）明示警告，不只弹文件名。
    exportReport?.let { report ->
        ConfirmDialog(
            title = s("导出完成（有警告）"),
            body = s("备份已导出，但不完整：") + report.file.name + "\n" +
                report.warnings.joinToString("\n"),
            confirmText = s("知道了"),
            onConfirm = { vm.consumeExportReport() },
            onDismiss = { vm.consumeExportReport() }
        )
    }

    restoreReport?.let { report ->
        ConfirmDialog(
            title = s("导入结果"),
            body = report.summary + "\n" + s("附件已写入：") + (report.attachmentsInstalled) + s(" 个") + "\n" +
                (if (report.warnings.isEmpty()) s("没有警告。") else report.warnings.joinToString("\n")),
            confirmText = s("知道了"),
            onConfirm = { vm.consumeRestoreReport() },
            onDismiss = { vm.consumeRestoreReport() }
        )
    }
}
