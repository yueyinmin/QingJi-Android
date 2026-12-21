package com.qingji.app.ui.screen.aichat

import com.qingji.app.ui.components.qingJiVerticalScrollWithEdgeFade

import android.provider.Settings
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.qingji.app.R
import com.qingji.app.domain.ai.persona.PersonaDefinition
import com.qingji.app.domain.ai.persona.PersonaRegistry
import com.qingji.app.domain.ai.persona.PersonaSnapshot
import com.qingji.app.ui.theme.pressable
import com.qingji.app.domain.ai.persona.PersonaStyleProfile
import com.qingji.app.domain.ai.persona.PersonaStyleSettings
import com.qingji.app.ui.components.AppBottomSheet
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.DangerRed
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import java.io.File

/** 内置人物图映射；未知 key 回退大肥鱼，图缺失不崩。 */
fun personaDrawableRes(imageKey: String): Int = when (imageKey) {
    "gentle" -> R.drawable.persona_gentle
    "tsundere" -> R.drawable.persona_tsundere
    "energetic" -> R.drawable.persona_energetic
    "strategist" -> R.drawable.persona_strategist
    "literary" -> R.drawable.persona_literary
    "coach" -> R.drawable.persona_coach
    "clingy" -> R.drawable.persona_clingy
    else -> R.drawable.persona_humorous
}

@Composable
fun PersonaAvatar(
    imageKey: String,
    imagePath: String,
    modifier: Modifier = Modifier,
    breathing: Boolean = false
) {
    val context = LocalContext.current
    val reduceMotion = remember {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f
            ) == 0f
        }.getOrDefault(false)
    }
    var offsetY = 0f
    var scale = 1f
    if (breathing && !reduceMotion) {
        val transition = rememberInfiniteTransition(label = "persona-breathing")
        val t by transition.animateFloat(
            initialValue = 0f, targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1600),
                repeatMode = RepeatMode.Reverse
            ),
            label = "persona-breathing-t"
        )
        offsetY = -5f * t
        scale = 1f + 0.02f * t
    }
    val density = LocalDensity.current
    val animated = modifier.graphicsLayer {
        translationY = with(density) { offsetY.dp.toPx() }
        scaleX = scale
        scaleY = scale
    }
    if (imagePath.isNotBlank() && File(imagePath).exists()) {
        AsyncImage(
            model = File(imagePath),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = animated.clip(CircleShape)
        )
    } else {
        Image(
            painter = painterResource(personaDrawableRes(imageKey)),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = animated.clip(CircleShape)
        )
    }
}

/**
 * v1.5.4 顶部人物（仿 Muse 排法）：头像居中浮在渐变遮挡上，
 * 胶囊压在头像下半部——平时只显示 AI 管家姓名，工作时同一颗胶囊
 * 换成绿点呼吸 + 动态（思考中/查记录中/生成中/等你确认），
 * 做完换回姓名。点头像或胶囊打开换人物抽屉，不再单独挂按钮。
 * 胶囊宽度随文字伸缩、中心不动，本身不跟头像浮，免得文字晃。
 * 呼吸浮动只在页面可见时跑（离屏即不组合），系统关动画时静止。
 */
@Composable
fun PersonaHeader(
    persona: PersonaSnapshot,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** 头像下动态状态（思考中/查记录中/生成中）；null = 空闲，胶囊显示姓名。 */
    statusLabel: String? = null
) {
    val fontScale = LocalDensity.current.fontScale
    // 字号档最高 130%，旧阈值 >1.3 永远触发不了，大字档头像一直 92dp 顶着渐变。
    val avatarSize = when {
        fontScale >= 1.29f -> 76.dp
        fontScale >= 1.14f -> 84.dp
        else -> 92.dp
    }
    Column(
        // 按压 A 版（浅绿底轻缩裁圆角），不用裸 clickable 的灰方片
        modifier = modifier.pressable { onClick() },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(contentAlignment = Alignment.BottomCenter) {
            PersonaAvatar(
                imageKey = persona.imageKey,
                imagePath = persona.imagePath,
                breathing = true,
                modifier = Modifier
                    .size(avatarSize)
                    .shadow(10.dp, CircleShape)
                    .border(3.dp, CardWhite.copy(alpha = 0.95f), CircleShape)
            )
            // 胶囊压头像下半部：负偏移让它骑在头像下沿上
            Row(
                modifier = Modifier
                    .offset(y = 14.dp)
                    .shadow(8.dp, RoundedCornerShape(999.dp))
                    .clip(RoundedCornerShape(999.dp))
                    .background(CardWhite.copy(alpha = 0.96f))
                    .animateContentSize(
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMediumLow
                        )
                    )
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (statusLabel != null) {
                    val context = LocalContext.current
                    val reduceMotion = remember {
                        runCatching {
                            Settings.Global.getFloat(
                                context.contentResolver,
                                Settings.Global.ANIMATOR_DURATION_SCALE, 1f
                            ) == 0f
                        }.getOrDefault(false)
                    }
                    var dotAlpha = 1f
                    if (!reduceMotion) {
                        val transition = rememberInfiniteTransition(label = "persona-status-dot")
                        val a by transition.animateFloat(
                            initialValue = 0.35f, targetValue = 1f,
                            animationSpec = infiniteRepeatable(
                                animation = tween(durationMillis = 700),
                                repeatMode = RepeatMode.Reverse
                            ),
                            label = "persona-status-dot-alpha"
                        )
                        dotAlpha = a
                    }
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .graphicsLayer { alpha = dotAlpha }
                            .clip(CircleShape)
                            .background(QingJiGreenDark)
                    )
                    Spacer(Modifier.width(7.dp))
                }
                Text(
                    text = statusLabel ?: persona.name,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        // 给压下来的胶囊留位，避免盖住下面第一条消息
        Spacer(Modifier.height(18.dp))
    }
}

/** 人格选择抽屉：预设横滑卡 + 自定义列表 + 新建入口。 */
@Composable
fun PersonaPickerSheet(
    currentId: String,
    currentName: String,
    customs: List<PersonaDefinition>,
    style: PersonaStyleSettings,
    onSelect: (PersonaDefinition) -> Unit,
    onStyleChange: (PersonaStyleSettings) -> Unit,
    onStyleProfile: (PersonaStyleProfile) -> Unit,
    onAddCustom: () -> Unit,
    onEditCustom: (PersonaDefinition) -> Unit,
    onDismiss: () -> Unit
) {
    AppBottomSheet(
        title = s("换个陪你记录的人物"),
        subtitle = s("只换说话风格，记录和确认规则不变"),
        onDismiss = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 640.dp)
                .qingJiVerticalScrollWithEdgeFade()
                .padding(bottom = 12.dp)
        ) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp)
            ) {
                items(PersonaRegistry.presets, key = { it.id }) { preset ->
                    PersonaCard(preset, selected = preset.id == currentId) { onSelect(preset) }
                }
            }
            if (customs.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                Text(
                    s("我的人物"),
                    fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                Spacer(Modifier.height(8.dp))
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp)
                ) {
                    items(customs, key = { it.id }) { custom ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            PersonaCard(custom, selected = custom.id == currentId) { onSelect(custom) }
                            Text(
                                s("编辑"),
                                fontSize = 11.sp, color = QingJiGreenDark,
                                modifier = Modifier.clickable { onEditCustom(custom) }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            PersonaStyleSection(
                currentId = currentId,
                currentName = currentName,
                style = style,
                onStyleChange = onStyleChange,
                onStyleProfile = onStyleProfile
            )
            Spacer(Modifier.height(14.dp))
            Box(
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(QingJiGreenLight)
                    .clickable { onAddCustom() }
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(s("+ 自定义人物（上传图片 + 写人设）"), fontSize = 13.sp, color = QingJiGreenDark)
            }
        }
    }
}

/**
 * v1.5.4 风格滑杆 B 版：温和/均衡/犀利快捷档一点全变，下面五根细调。
 * 拖动时只改本地草稿，松手才落盘，避免每帧写 DataStore；改完当前会话立刻生效。
 * 每个人格各记一份，标题带当前人物名避免调错人。
 */
@Composable
private fun PersonaStyleSection(
    currentId: String,
    currentName: String,
    style: PersonaStyleSettings,
    onStyleChange: (PersonaStyleSettings) -> Unit,
    onStyleProfile: (PersonaStyleProfile) -> Unit
) {
    var draft by remember(currentId, style) { mutableStateOf(style) }
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                s("说话风格") + " · " + currentName,
                fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                s("恢复默认"),
                fontSize = 11.sp, color = QingJiGreenDark,
                modifier = Modifier
                    .clickable { onStyleChange(PersonaRegistry.defaultStyleFor(currentId)) }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PersonaStyleProfile.entries.forEach { profile ->
                val selected = draft.matchingProfile() == profile
                Text(
                    s(profile.label),
                    fontSize = 13.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) QingJiGreenDark else TextSecondary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (selected) QingJiGreenLight else CardWhite)
                        .then(
                            if (selected) Modifier.border(1.dp, QingJiGreenDark, RoundedCornerShape(999.dp))
                            else Modifier
                        )
                        .clickable { draft = profile.settings; onStyleProfile(profile) }
                        .padding(horizontal = 18.dp, vertical = 7.dp)
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        StyleSliderRow(s("温暖"), draft.warmth, { draft = draft.copy(warmth = it) }) { onStyleChange(draft) }
        StyleSliderRow(s("幽默"), draft.humor, { draft = draft.copy(humor = it) }) { onStyleChange(draft) }
        StyleSliderRow(s("直接"), draft.directness, { draft = draft.copy(directness = it) }) { onStyleChange(draft) }
        StyleSliderRow(s("主动"), draft.proactivity, { draft = draft.copy(proactivity = it) }) { onStyleChange(draft) }
        StyleSliderRow(s("表达长度"), draft.verbosity, { draft = draft.copy(verbosity = it) }) { onStyleChange(draft) }
        Text(
            s("只改说话方式，不改记录、计算和确认规则；每个人物各记一份，改完立刻生效。"),
            fontSize = 11.sp, color = TextSecondary, lineHeight = 15.sp
        )
    }
}

@Composable
private fun StyleSliderRow(
    label: String,
    value: Int,
    onDraftChange: (Int) -> Unit,
    onFinished: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            label, fontSize = 13.sp, color = TextPrimary,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(64.dp)
        )
        com.qingji.app.ui.components.QingJiSlider(
            value = value.toFloat(),
            onValueChange = { onDraftChange(it.toInt().coerceIn(0, 100)) },
            onValueChangeFinished = onFinished,
            valueRange = 0f..100f,
            modifier = Modifier.weight(1f)
        )
        Text(
            value.toString(), fontSize = 12.sp, color = TextSecondary,
            maxLines = 1, modifier = Modifier.width(32.dp)
        )
    }
}

@Composable
private fun PersonaCard(
    definition: PersonaDefinition,
    selected: Boolean,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(92.dp)
            .clip(RoundedCornerShape(16.dp))
            .then(
                if (selected) Modifier.border(2.dp, QingJiGreenDark, RoundedCornerShape(16.dp))
                else Modifier
            )
            .background(if (selected) QingJiGreenLight else CardWhite)
            .clickable { onClick() }
            .padding(vertical = 10.dp, horizontal = 6.dp)
    ) {
        PersonaAvatar(
            imageKey = definition.imageKey,
            imagePath = definition.imagePath,
            modifier = Modifier.size(60.dp)
        )
        Spacer(Modifier.height(6.dp))
        Text(
            definition.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        Text(
            s(definition.label), fontSize = 11.sp, color = TextSecondary,
            maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        if (definition.example.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                definition.example, fontSize = 10.sp, color = TextSecondary,
                maxLines = 3, overflow = TextOverflow.Ellipsis, lineHeight = 13.sp
            )
        }
    }
}

/** 自定义人物编辑：名字 + 图片 + 整段人设；保存后立即切到这个人物。 */
@Composable
fun CustomPersonaEditorDialog(
    existing: PersonaDefinition?,
    pickedImagePath: String,
    onPickImage: () -> Unit,
    onSave: (name: String, prompt: String) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    var name by remember(existing?.id) { mutableStateOf(existing?.name.orEmpty()) }
    var prompt by remember(existing?.id) { mutableStateOf(existing?.customPrompt.orEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        containerColor = com.qingji.app.ui.theme.SurfaceDialog,
        onDismissRequest = onDismiss,
        title = { Text(s(if (existing == null) "自定义人物" else "编辑人物")) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .qingJiVerticalScrollWithEdgeFade()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PersonaAvatar(
                        imageKey = existing?.imageKey.orEmpty(),
                        imagePath = pickedImagePath.ifBlank { existing?.imagePath.orEmpty() },
                        modifier = Modifier.size(64.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        s("上传人物图片"),
                        fontSize = 13.sp, color = QingJiGreenDark,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(QingJiGreenLight)
                            .clickable { onPickImage() }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(PersonaRegistry.CUSTOM_NAME_MAX_CHARS) },
                    singleLine = true,
                    label = { Text(s("名字")) },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    label = { Text(s("人设（整段写：性格、说话方式、口头禅…）")) },
                    placeholder = { Text(s("例如：你是我多年的健身搭子，说话直来直去，爱用短句催我记录…")) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp)
                )
                Text(
                    "${prompt.length} / ${PersonaRegistry.CUSTOM_PROMPT_MAX_CHARS}",
                    fontSize = 11.sp, color = TextSecondary
                )
                Text(
                    s("人设只改变说话风格；最后还是陪你做减脂记录，数据和确认规则不会变。"),
                    fontSize = 11.sp, color = TextSecondary, lineHeight = 15.sp
                )
                error?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, fontSize = 12.sp, color = DangerRed)
                }
                if (onDelete != null) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        s("删除这个人物"),
                        fontSize = 13.sp, color = DangerRed,
                        modifier = Modifier.clickable { onDelete() }.padding(vertical = 6.dp)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val problem = PersonaRegistry.validateCustom(name, prompt)
                if (problem != null) error = problem else onSave(name.trim(), prompt.trim())
            }) { Text(s("保存并使用")) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(s("取消")) }
        }
    )
}
