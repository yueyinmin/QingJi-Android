package com.qingji.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.LocalDate

/**
 * ============================================================
 * QJ-HEALTH-PLATFORM-V3 · 外部健康记录表（Room 26 → 27）
 * ------------------------------------------------------------
 * 只做一件事：把 Health Connect 里的**每一条记录**忠实存下来。
 *
 * 为什么不用 health_connect_daily_snapshot：
 * 快照只回答「今天多少步」，回答不了「这一步是谁写的」「源端把它删了没有」。
 * 没有记录级存储，幂等去重和删除同步都无从谈起。
 *
 * 幂等键是 fingerprint（SHA-256），不按日期去重 ——
 * 同一天本来就可以有多条合法记录（多段睡眠、多次运动、多来源步数）。
 *
 * 日期归属：睡眠算起床日（和 sleep_record 的既有规则一致），其余算起始日。
 *
 * 规矩沿用健康体系 P0：
 * 1. 全新表，MIGRATION_26_27 只有 CREATE TABLE / CREATE INDEX，一行旧数据不碰；
 * 2. 每个带默认的非主键列都写 @ColumnInfo(defaultValue = ...)，
 *    迁移 SQL 的 DEFAULT 必须和这里逐字一致，否则 Room 打开时校验不过。
 * ============================================================
 */
@Entity(
    tableName = "external_health_record",
    indices = [
        Index(value = ["fingerprint"], unique = true),
        Index(value = ["recordDate", "recordType"]),
        Index(value = ["recordType", "sourcePackage", "externalRecordId"]),
        Index(value = ["deletedAt"])
    ]
)
data class ExternalHealthRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** 类型常量，取值见 HealthConnectDataTypes（steps / sleep / weight / nutrition / ...） */
    val recordType: String,
    /** 归属日期：睡眠=起床日，其余=起始日 */
    val recordDate: LocalDate,
    /** 写入方包名（DataOrigin），来源追踪的根 */
    val sourcePackage: String,
    /** Health Connect 的 metadata.id */
    val externalRecordId: String,
    /** SHA-256 幂等键 */
    val fingerprint: String,
    @ColumnInfo(defaultValue = "0") val startTime: Long = 0,
    @ColumnInfo(defaultValue = "0") val endTime: Long = 0,
    /** 主值：步数=步；睡眠=分钟；体重=kg；营养=kcal；饮水=ml；心率=bpm */
    @ColumnInfo(defaultValue = "0.0") val primaryValue: Double = 0.0,
    /** 次值：睡眠=深睡分钟；体重=体脂%；营养=蛋白质 g */
    val secondaryValue: Double? = null,
    /** 第三值：营养=碳水 g；睡眠=REM 分钟 */
    val tertiaryValue: Double? = null,
    /** 单位标识：count / min / kg / kcal / ml / bpm / percent */
    @ColumnInfo(defaultValue = "") val unit: String = "",
    /** 扩展信息（阶段明细、运动类型等），不塞进固定列 */
    @ColumnInfo(defaultValue = "") val extraJson: String = "",
    @ColumnInfo(defaultValue = "0") val lastModifiedTime: Long = 0,
    /** 源端删除时间（软删，可审计，不物理删） */
    val deletedAt: Long? = null,
    @ColumnInfo(defaultValue = "0") val importedAt: Long = 0
) {
    companion object {
        const val UNIT_COUNT = "count"
        const val UNIT_MINUTES = "min"
        const val UNIT_KG = "kg"
        const val UNIT_KCAL = "kcal"
        const val UNIT_ML = "ml"
        const val UNIT_BPM = "bpm"
        const val UNIT_PERCENT = "percent"
    }
}
