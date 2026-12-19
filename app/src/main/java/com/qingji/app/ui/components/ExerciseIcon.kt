package com.qingji.app.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DirectionsBike
import androidx.compose.material.icons.automirrored.outlined.DirectionsRun
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.material.icons.outlined.AccessibilityNew
import androidx.compose.material.icons.outlined.DownhillSkiing
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.Hiking
import androidx.compose.material.icons.outlined.IceSkating
import androidx.compose.material.icons.outlined.Kayaking
import androidx.compose.material.icons.outlined.Paragliding
import androidx.compose.material.icons.outlined.Pool
import androidx.compose.material.icons.outlined.RollerSkating
import androidx.compose.material.icons.outlined.Rowing
import androidx.compose.material.icons.outlined.Sailing
import androidx.compose.material.icons.outlined.ScubaDiving
import androidx.compose.material.icons.outlined.SelfImprovement
import androidx.compose.material.icons.outlined.Snowboarding
import androidx.compose.material.icons.outlined.SportsBaseball
import androidx.compose.material.icons.outlined.SportsBasketball
import androidx.compose.material.icons.outlined.SportsCricket
import androidx.compose.material.icons.outlined.SportsFootball
import androidx.compose.material.icons.outlined.SportsGolf
import androidx.compose.material.icons.outlined.SportsHandball
import androidx.compose.material.icons.outlined.SportsHockey
import androidx.compose.material.icons.outlined.SportsMartialArts
import androidx.compose.material.icons.outlined.SportsRugby
import androidx.compose.material.icons.outlined.SportsSoccer
import androidx.compose.material.icons.outlined.SportsTennis
import androidx.compose.material.icons.outlined.SportsVolleyball
import androidx.compose.material.icons.outlined.Stairs
import androidx.compose.material.icons.outlined.Surfing
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * 运动名 → 矢量图标。
 *
 * 根因（2026-12-19 mulin 真机截图）：首页运动明细的图标只按「是不是训练
 * 场次」二选一给 🏋️/🏃，Health Connect 同步的步行场次就配了举重图标；
 * 线稿图又只认「快走」不认官方类型名「步行」，兜底也落空。
 * 现在按名称关键词映射，覆盖 Health Connect 61 种官方类型的中文名
 * （见 HealthExerciseNames），顺序先具体后笼统（单板滑雪先于滑雪、
 * 轮滑曲棍球先于轮滑、步行先于训练）；实在没对应的用通用运动图标，
 * 永不拿举重冒充别的运动。
 * 颜色由调用方取主题色，换主题色时会跟着变。
 */
object ExerciseIcon {
    fun of(name: String): ImageVector = when {
        // 步行类必须在「训练」等笼统词之前
        name.contains("步行") || name.contains("快走") || name.contains("散步") ->
            Icons.AutoMirrored.Outlined.DirectionsWalk
        name.contains("雪鞋") || name.contains("徒步") || name.contains("登山") ||
            name.contains("攀岩") || name.contains("爬") && !name.contains("楼") ->
            Icons.Outlined.Hiking
        name.contains("跑") -> Icons.AutoMirrored.Outlined.DirectionsRun
        name.contains("骑") || name.contains("单车") -> Icons.AutoMirrored.Outlined.DirectionsBike
        name.contains("泳") || name.contains("水球") -> Icons.Outlined.Pool
        name.contains("潜水") -> Icons.Outlined.ScubaDiving
        name.contains("冲浪") -> Icons.Outlined.Surfing
        name.contains("帆船") -> Icons.Outlined.Sailing
        name.contains("划桨") || name.contains("皮划艇") -> Icons.Outlined.Kayaking
        name.contains("划船") || name.contains("赛艇") -> Icons.Outlined.Rowing
        name.contains("滑翔伞") -> Icons.Outlined.Paragliding
        name.contains("单板") -> Icons.Outlined.Snowboarding
        name.contains("滑雪") -> Icons.Outlined.DownhillSkiing
        name.contains("滑冰") || name.contains("冰球") -> Icons.Outlined.IceSkating
        name.contains("曲棍球") -> Icons.Outlined.SportsHockey
        name.contains("轮滑") || name.contains("滑轮") -> Icons.Outlined.RollerSkating
        name.contains("楼梯") || name.contains("登阶") || name.contains("椭圆机") ->
            Icons.Outlined.Stairs
        name.contains("篮球") -> Icons.Outlined.SportsBasketball
        name.contains("足球") -> Icons.Outlined.SportsSoccer
        name.contains("橄榄球") && name.contains("美式") -> Icons.Outlined.SportsFootball
        name.contains("橄榄球") -> Icons.Outlined.SportsRugby
        name.contains("棒球") || name.contains("垒球") -> Icons.Outlined.SportsBaseball
        name.contains("板球") -> Icons.Outlined.SportsCricket
        name.contains("手球") -> Icons.Outlined.SportsHandball
        name.contains("排球") -> Icons.Outlined.SportsVolleyball
        name.contains("高尔夫") -> Icons.Outlined.SportsGolf
        name.contains("网球") || name.contains("羽毛球") || name.contains("乒乓球") ||
            name.contains("壁球") || name.contains("墙球") -> Icons.Outlined.SportsTennis
        name.contains("拳击") || name.contains("武术") || name.contains("击剑") ||
            name.contains("格斗") -> Icons.Outlined.SportsMartialArts
        name.contains("瑜伽") || name.contains("拉伸") || name.contains("普拉提") ||
            name.contains("柔韧") || name.contains("呼吸") -> Icons.Outlined.SelfImprovement
        name.contains("力量") || name.contains("举重") || name.contains("俯卧撑") ||
            name.contains("深蹲") || name.contains("平板") || name.contains("自重") ||
            name.contains("体能") || name.contains("团课") || name.contains("体操") ||
            name.contains("HIIT") || name.contains("间歇") || name.contains("训练") ->
            Icons.Outlined.FitnessCenter
        name.contains("走") || name.contains("步") -> Icons.AutoMirrored.Outlined.DirectionsWalk
        // 舞蹈/飞盘/轮椅运动/其他运动等无对应图标：通用运动图标，不冒充
        else -> Icons.Outlined.AccessibilityNew
    }
}
