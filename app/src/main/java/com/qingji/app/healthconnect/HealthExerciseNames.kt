package com.qingji.app.healthconnect

import androidx.health.connect.client.records.ExerciseSessionRecord

/**
 * Health Connect 运动类型 → 中文名。
 *
 * 根因（2026-12-17 mulin 真机截图）：导入时无标题就拼
 * 「Health Connect 运动 ${exerciseType}」，exerciseType 是官方枚举编号
 * （0 = OTHER_WORKOUT 通用运动），编号直接露给用户，又和场次标题重复。
 * 现在按官方常量映射成人话；未知编号回落「其他运动」，永不露编号。
 * 英文展示走 L10n 按中文名查表。
 */
object HealthExerciseNames {

    fun nameForType(exerciseType: Int): String = when (exerciseType) {
        ExerciseSessionRecord.EXERCISE_TYPE_BADMINTON -> "羽毛球"
        ExerciseSessionRecord.EXERCISE_TYPE_BASEBALL -> "棒球"
        ExerciseSessionRecord.EXERCISE_TYPE_BASKETBALL -> "篮球"
        ExerciseSessionRecord.EXERCISE_TYPE_BIKING -> "骑行"
        ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY -> "室内骑行"
        ExerciseSessionRecord.EXERCISE_TYPE_BOOT_CAMP -> "体能训练营"
        ExerciseSessionRecord.EXERCISE_TYPE_BOXING -> "拳击"
        ExerciseSessionRecord.EXERCISE_TYPE_CALISTHENICS -> "自重训练"
        ExerciseSessionRecord.EXERCISE_TYPE_CRICKET -> "板球"
        ExerciseSessionRecord.EXERCISE_TYPE_DANCING -> "舞蹈"
        ExerciseSessionRecord.EXERCISE_TYPE_ELLIPTICAL -> "椭圆机"
        ExerciseSessionRecord.EXERCISE_TYPE_EXERCISE_CLASS -> "团课"
        ExerciseSessionRecord.EXERCISE_TYPE_FENCING -> "击剑"
        ExerciseSessionRecord.EXERCISE_TYPE_FOOTBALL_AMERICAN -> "美式橄榄球"
        ExerciseSessionRecord.EXERCISE_TYPE_FOOTBALL_AUSTRALIAN -> "澳式橄榄球"
        ExerciseSessionRecord.EXERCISE_TYPE_FRISBEE_DISC -> "飞盘"
        ExerciseSessionRecord.EXERCISE_TYPE_GOLF -> "高尔夫"
        ExerciseSessionRecord.EXERCISE_TYPE_GUIDED_BREATHING -> "呼吸训练"
        ExerciseSessionRecord.EXERCISE_TYPE_GYMNASTICS -> "体操"
        ExerciseSessionRecord.EXERCISE_TYPE_HANDBALL -> "手球"
        ExerciseSessionRecord.EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING -> "HIIT 间歇"
        ExerciseSessionRecord.EXERCISE_TYPE_HIKING -> "徒步"
        ExerciseSessionRecord.EXERCISE_TYPE_ICE_HOCKEY -> "冰球"
        ExerciseSessionRecord.EXERCISE_TYPE_ICE_SKATING -> "滑冰"
        ExerciseSessionRecord.EXERCISE_TYPE_MARTIAL_ARTS -> "武术"
        ExerciseSessionRecord.EXERCISE_TYPE_PADDLING -> "划桨"
        ExerciseSessionRecord.EXERCISE_TYPE_PARAGLIDING -> "滑翔伞"
        ExerciseSessionRecord.EXERCISE_TYPE_PILATES -> "普拉提"
        ExerciseSessionRecord.EXERCISE_TYPE_RACQUETBALL -> "短柄墙球"
        ExerciseSessionRecord.EXERCISE_TYPE_ROCK_CLIMBING -> "攀岩"
        ExerciseSessionRecord.EXERCISE_TYPE_ROLLER_HOCKEY -> "轮滑曲棍球"
        ExerciseSessionRecord.EXERCISE_TYPE_ROWING -> "划船"
        ExerciseSessionRecord.EXERCISE_TYPE_ROWING_MACHINE -> "划船机"
        ExerciseSessionRecord.EXERCISE_TYPE_RUGBY -> "橄榄球"
        ExerciseSessionRecord.EXERCISE_TYPE_RUNNING -> "跑步"
        ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL -> "跑步机跑步"
        ExerciseSessionRecord.EXERCISE_TYPE_SAILING -> "帆船"
        ExerciseSessionRecord.EXERCISE_TYPE_SCUBA_DIVING -> "潜水"
        ExerciseSessionRecord.EXERCISE_TYPE_SKATING -> "轮滑"
        ExerciseSessionRecord.EXERCISE_TYPE_SKIING -> "滑雪"
        ExerciseSessionRecord.EXERCISE_TYPE_SNOWBOARDING -> "单板滑雪"
        ExerciseSessionRecord.EXERCISE_TYPE_SNOWSHOEING -> "雪鞋徒步"
        ExerciseSessionRecord.EXERCISE_TYPE_SOCCER -> "足球"
        ExerciseSessionRecord.EXERCISE_TYPE_SOFTBALL -> "垒球"
        ExerciseSessionRecord.EXERCISE_TYPE_SQUASH -> "壁球"
        ExerciseSessionRecord.EXERCISE_TYPE_STAIR_CLIMBING -> "爬楼梯"
        ExerciseSessionRecord.EXERCISE_TYPE_STAIR_CLIMBING_MACHINE -> "登阶机"
        ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING -> "力量训练"
        ExerciseSessionRecord.EXERCISE_TYPE_STRETCHING -> "拉伸"
        ExerciseSessionRecord.EXERCISE_TYPE_SURFING -> "冲浪"
        ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_OPEN_WATER -> "公开水域游泳"
        ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL -> "游泳"
        ExerciseSessionRecord.EXERCISE_TYPE_TABLE_TENNIS -> "乒乓球"
        ExerciseSessionRecord.EXERCISE_TYPE_TENNIS -> "网球"
        ExerciseSessionRecord.EXERCISE_TYPE_VOLLEYBALL -> "排球"
        ExerciseSessionRecord.EXERCISE_TYPE_WALKING -> "步行"
        ExerciseSessionRecord.EXERCISE_TYPE_WATER_POLO -> "水球"
        ExerciseSessionRecord.EXERCISE_TYPE_WEIGHTLIFTING -> "举重"
        ExerciseSessionRecord.EXERCISE_TYPE_WHEELCHAIR -> "轮椅运动"
        ExerciseSessionRecord.EXERCISE_TYPE_YOGA -> "瑜伽"
        // OTHER_WORKOUT(0) 与未知新编号都回落通用名，不露编号
        else -> "其他运动"
    }

    private val legacyPattern = Regex("""^Health Connect 运动(?:\s+(\d+))?$""")

    /**
     * 已存老记录的展示清洗：旧版把「Health Connect 运动 0」写进了场次
     * 备注和有氧明细名，只改导入修不了存量。展示层统一过这里，
     * 编号按同一映射还原成人话；非旧格式原样返回（用户自己起的标题不动）。
     */
    /**
     * 周历/小组件两字到四字短标签：通用运动标「有氧」，不标「力量」；
     * 具体项目用项目名（跑步/步行/游泳…），长名收短防格宽截断。
     */
    fun shortLabel(raw: String): String = when (val name = displayName(raw.trim())) {
        "其他运动", "有氧运动", "" -> "有氧"
        "公开水域游泳" -> "游泳"
        "跑步机跑步" -> "跑步"
        "室内骑行" -> "骑行"
        else -> name.removeSuffix("训练").take(4)
    }

    fun displayName(raw: String): String {
        val match = legacyPattern.matchEntire(raw.trim()) ?: return raw
        val type = match.groupValues[1].toIntOrNull()
        return if (type == null) "其他运动" else nameForType(type)
    }
}
