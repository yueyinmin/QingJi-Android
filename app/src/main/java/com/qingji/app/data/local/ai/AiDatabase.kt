package com.qingji.app.data.local.ai

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * 独立 AI 库。生产与正式业务库分离，避免 AI 功能影响主库可用性。
 *
 * 版本历史：
 * - v1：会话 / 消息 / 工具调用 / 提案展示 / Token 用量；
 * - v2（阶段 I）：新增 ai_memory 长期记忆表；
 * - v3（阶段 J）：新增 ai_nudge 主动提醒发送记录表；
 * - v4（V3.1）：ai_message 增加 clientMessageId 幂等键与图片附件字段。
 */
@Database(
    entities = [
        AiConversationEntity::class,
        AiMessageEntity::class,
        AiToolCallEntity::class,
        AiProposalEntity::class,
        AiTokenUsageEntity::class,
        AiMemoryEntity::class,
        AiNudgeEntity::class,
        AiAgentTaskEntity::class,
        AiAgentTaskProposalEntity::class
    ],
    version = AiDatabase.SCHEMA_VERSION,
    exportSchema = true
)
abstract class AiDatabase : RoomDatabase() {

    abstract fun aiChatDao(): AiChatDao

    abstract fun aiMemoryDao(): AiMemoryDao

    abstract fun aiNudgeDao(): AiNudgeDao

    /** V6：Agent 任务状态（不存业务数据） */
    abstract fun aiAgentTaskDao(): AiAgentTaskDao

    /** V6.1：任务与提案的真实关联（一个任务可对应多张卡） */
    abstract fun aiAgentTaskProposalDao(): AiAgentTaskProposalDao

    companion object {
        /** Room schema 版本单一事实源：@Database 与备份 manifest 共用，升版只改这里。 */
        const val SCHEMA_VERSION = 7

        /**
         * v1 → v2：只加一张记忆表与三个索引，不动老表。
         * 字段名与 AiMemoryEntity 保持一致，Room 运行时校验靠它。
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `ai_memory` (" +
                        "`id` TEXT NOT NULL, " +
                        "`category` TEXT NOT NULL, " +
                        "`content` TEXT NOT NULL, " +
                        "`truthType` TEXT NOT NULL, " +
                        "`source` TEXT NOT NULL, " +
                        "`sourceRef` TEXT NOT NULL, " +
                        "`confidence` REAL, " +
                        "`status` TEXT NOT NULL, " +
                        "`expiresAt` INTEGER NOT NULL, " +
                        "`dedupeKey` TEXT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, " +
                        "`updatedAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`id`))"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_memory_category` ON `ai_memory` (`category`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_memory_status` ON `ai_memory` (`status`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_ai_memory_dedupeKey` ON `ai_memory` (`dedupeKey`)")
            }
        }

        /**
         * v2 → v3：只加主动提醒记录表与三个索引。
         *
         * (kind, dateKey) 是唯一索引，「一天同一种提醒只发一次」靠它兜底，
         * 不依赖调用方加锁；另外两个单列索引给「按类看历史」「按日期统计额度」用。
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `ai_nudge` (" +
                        "`id` TEXT NOT NULL, " +
                        "`kind` TEXT NOT NULL, " +
                        "`reason` TEXT NOT NULL, " +
                        "`dateKey` TEXT NOT NULL, " +
                        "`title` TEXT NOT NULL, " +
                        "`body` TEXT NOT NULL, " +
                        "`factsJson` TEXT NOT NULL, " +
                        "`needsAnalysis` INTEGER NOT NULL, " +
                        "`outcome` TEXT NOT NULL, " +
                        "`shownAt` INTEGER NOT NULL, " +
                        "`updatedAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`id`))"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_nudge_kind` ON `ai_nudge` (`kind`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_nudge_dateKey` ON `ai_nudge` (`dateKey`)")
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_ai_nudge_kind_dateKey` " +
                        "ON `ai_nudge` (`kind`, `dateKey`)"
                )
            }
        }

        /** V3.1：消息幂等键与附件字段。旧消息用自身 id 回填 clientMessageId。 */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `ai_message` ADD COLUMN `clientMessageId` TEXT")
                db.execSQL("ALTER TABLE `ai_message` ADD COLUMN `imagePath` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `ai_message` ADD COLUMN `imageMime` TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_ai_message_conversationId_clientMessageId` " +
                        "ON `ai_message` (`conversationId`, `clientMessageId`)"
                )
            }
        }

        /**
         * v4 → v5（V6）：新增 ai_agent_task。
         * 只 CREATE，不动任何老表；三个索引与实体声明逐字对应，Room 启动校验靠它。
         */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `ai_agent_task` (" +
                        "`id` TEXT NOT NULL, " +
                        "`conversationId` TEXT NOT NULL, " +
                        "`userMessageId` TEXT NOT NULL, " +
                        "`question` TEXT NOT NULL, " +
                        "`status` TEXT NOT NULL, " +
                        "`domains` TEXT NOT NULL DEFAULT '', " +
                        "`toolsPlanned` INTEGER NOT NULL DEFAULT 0, " +
                        "`toolsExecuted` INTEGER NOT NULL DEFAULT 0, " +
                        "`lastStep` TEXT NOT NULL DEFAULT '', " +
                        "`proposalId` TEXT NOT NULL DEFAULT '', " +
                        "`errorCode` TEXT NOT NULL DEFAULT '', " +
                        "`createdAt` INTEGER NOT NULL, " +
                        "`updatedAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`id`))"
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_ai_agent_task_userMessageId` ON `ai_agent_task` (`userMessageId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_agent_task_conversationId` ON `ai_agent_task` (`conversationId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_agent_task_status` ON `ai_agent_task` (`status`)")
            }
        }

        /**
         * v5 → v6（V6.1）：任务表补 hash/字数（隐私），新增任务↔提案关联表。
         *
         * 只 ADD COLUMN / CREATE，不重建 ai_agent_task。
         * 顺手把历史任务的明文问题清空：任务表不该长期保存原话。
         */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `ai_agent_task` ADD COLUMN `questionHash` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `ai_agent_task` ADD COLUMN `questionLength` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE `ai_agent_task` SET `question` = '' WHERE `question` != ''")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `ai_agent_task_proposal` (" +
                        "`id` TEXT NOT NULL, " +
                        "`taskId` TEXT NOT NULL, " +
                        "`proposalId` TEXT NOT NULL, " +
                        "`conversationId` TEXT NOT NULL, " +
                        "`userMessageId` TEXT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, " +
                        "`updatedAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`id`))"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_ai_agent_task_proposal_taskId_proposalId` " +
                        "ON `ai_agent_task_proposal` (`taskId`, `proposalId`)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_agent_task_proposal_proposalId` ON `ai_agent_task_proposal` (`proposalId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_agent_task_proposal_taskId` ON `ai_agent_task_proposal` (`taskId`)")
            }
        }

        /**
         * v6 → v7（v1.5.4 人格）：会话加人格快照列、消息加发送时人格身份列。
         * 只 ADD COLUMN 带默认值，旧会话/旧消息原样保留，空快照读取时回退默认大肥鱼。
         */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                listOf(
                    "personaId", "personaName", "personaLabel",
                    "personaImageKey", "personaImagePath", "personaPrompt"
                ).forEach { col ->
                    db.execSQL("ALTER TABLE `ai_conversation` ADD COLUMN `$col` TEXT NOT NULL DEFAULT ''")
                }
                db.execSQL("ALTER TABLE `ai_message` ADD COLUMN `personaId` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `ai_message` ADD COLUMN `personaName` TEXT NOT NULL DEFAULT ''")
            }
        }

        @Volatile
        private var INSTANCE: AiDatabase? = null

        fun get(context: Context): AiDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AiDatabase::class.java,
                    "qingji_ai.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
