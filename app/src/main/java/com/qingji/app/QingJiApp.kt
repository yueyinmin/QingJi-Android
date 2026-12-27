package com.qingji.app

import android.app.Application
import com.qingji.app.data.repository.QingJiRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * App 的总管家。
 * 启动时先跑这里，适合放「全局只创建一次」的东西，比如数据库。
 */
class QingJiApp : Application() {

    override fun onCreate() {
        super.onCreate()
        // U2Netp 推理子进程（:u2netp）只跑 ONNX Runtime，不做主进程的
        // 数据库/备份/小组件/识别对账初始化，避免子进程重复写库与抢资源；
        // 它崩掉时也不能拖出主进程的副作用。
        if (isSecondaryProcess()) return
        com.qingji.app.util.AppErrorLog.init(this)
        installCrashLogger()

        // --------------------------------------------------------
        // v1.0.4：食物库拆成两个数据库文件之后，启动时不再灌 654 条数据。
        //   · 标准食物库 food_catalog.db 由 Room 从 assets 自动拷出来（首次启动一次）
        //   · 运动库仍是 Kotlin 常量，按「表空才灌」的方式补齐
        // 放在后台线程是因为开库、拷文件是慢活，主线程做会卡启动甚至 ANR。
        // --------------------------------------------------------
        // 历史图片存储清理（删泄漏临时原图、重压历史大图）延后 15 秒单独跑
        // （v1.5.6 D批性能P1 审计）：它要扫 4 个图片目录并可能逐张重压，
        // 原先排在启动 IO 串行链中间，与首帧组合、首页 Room 查询抢 IO/CPU，
        // 还拖慢后面的识别任务对账/提案收尾。清理本身不影响任何界面与数据
        // 正确性、幂等可重跑，进程在 15 秒内被杀就下次启动再清。
        CoroutineScope(Dispatchers.IO).launch {
            delay(15_000)
            runCatching {
                val cleanup = com.qingji.app.data.remote.ImageRecorder
                    .cleanupStoredImages(this@QingJiApp)
                if (cleanup.savedBytes > 0) {
                    com.qingji.app.util.AppErrorLog.record(
                        this@QingJiApp, "图片存储清理",
                        "删除临时原图 ${cleanup.deletedTempFiles} 张、重压 " +
                            "${cleanup.recompressedFiles} 张，释放 ${cleanup.savedBytes / 1024} KB",
                        null
                    )
                }
            }.onFailure { e ->
                com.qingji.app.util.AppErrorLog.record(
                    this@QingJiApp, "图片存储清理", e.message, e
                )
            }
        }

        CoroutineScope(Dispatchers.IO).launch {
            try {
                // P1-05：在任何业务读取日期之前恢复记录时区。
                // 放后台协程 + 挂起读 DataStore，不在 onCreate 主线程同步读。
                com.qingji.app.domain.BusinessClock.restore(this@QingJiApp)

                // v1.5.7 每周自动备份：启动时按开关确保周期任务在（KEEP 不重置计时）。
                runCatching {
                    val enabled = com.qingji.app.data.prefs.SettingsStore
                        .observe(this@QingJiApp).first().weeklyAutoBackup
                    com.qingji.app.data.backup.WeeklyBackupScheduler
                        .ensureScheduled(this@QingJiApp, enabled)
                }

                // 小组件快照 SP 首次读取会同步加载 XML；在 IO 线程预热，
                // 避免用户添加小组件时在主线程碰到这段首次 I/O 而卡顿。
                com.qingji.app.widget.WidgetSnapshotRepo.warmUp(this@QingJiApp)
                // 工单 B2：小组件外观设置同样在 IO 线程预热，避免首次渲染主线程冷读 DataStore。
                com.qingji.app.widget.WidgetSettingsCache.warmUp(this@QingJiApp)

                // 冷启动主动刷一遍桌面小组件：装新版/系统回收后启动器可能
                // 没把更新广播送到，小组件就停在加载转圈；打开 App 即重绘，
                // 不用等 30 分钟周期刷新。没放小组件时 updateAll 是空操作。
                com.qingji.app.widget.WidgetRefresher.refresh(this@QingJiApp)

                // 识别占位阶段 2 启动对账：过期租约 RUNNING 回 QUEUED，
                // 有可认领任务就入队恢复 Worker（杀进程/强停后重开状态真实，
                // 已出结果的待确认任务不重跑、不重复扣额度）。
                runCatching {
                    val tasks = QingJiRepository(this@QingJiApp).recognitionTasks
                    tasks.expireLeases()
                    // 阶段 4 图片对账：孤儿上传图/失效 uploadPath 清理，
                    // 引用扫描失败整轮不删（见 ImageLifecycle）。
                    com.qingji.app.data.local.ImageLifecycle.reconcileRecognitionImages(
                        this@QingJiApp,
                        com.qingji.app.data.local.AppDatabase.get(this@QingJiApp),
                        com.qingji.app.data.local.ai.AiDatabase.get(this@QingJiApp)
                    )
                    if (tasks.hasClaimableWork()) {
                        com.qingji.app.notify.RecognitionRecoveryScheduler
                            .enqueue(this@QingJiApp)
                    }
                }.onFailure { e ->
                    com.qingji.app.util.AppErrorLog.record(
                        this@QingJiApp, "启动/识别任务对账", e.message, e
                    )
                }

                val repo = QingJiRepository(this@QingJiApp)
                // 只是确认标准库能打开、顺便把实例预热好，不再写任何标准食物
                repo.ensurePresetFoods()
                // 食物库去重（2026-12-26）一次性收藏迁移：品牌改名后
                // 旧名收藏展开到新名，只跑一次；失败进可导出日志、下次重试。
                runCatching { repo.migrateCatalogDedupFavorites() }
                    .onFailure { e ->
                        com.qingji.app.util.AppErrorLog.record(
                            this@QingJiApp, "启动/食物库去重收藏迁移", e.message, e
                        )
                    }
                repo.ensurePresetExercises()

                // 自适应 TDEE 每日刷新（v1.5.6）：预算只在进设置保存时
                // 更新的话反推值永远不会自己动；每天最多算一次，自定义
                // 热量启用/记录不够时不碰预算，失败日志留痕不拦启动。
                runCatching {
                    com.qingji.app.data.AdaptiveTdeeService.refreshIfDue(this@QingJiApp)
                }.onFailure { e ->
                    com.qingji.app.util.AppErrorLog.record(
                        this@QingJiApp, "启动/自适应TDEE刷新", e.message, e
                    )
                }

                // v2.8：默认档案不灌入——首次启动走引导页让用户填自己的数据。

                // --------------------------------------------------------
                // 阶段 L：异常恢复 —— 把上次卡在 EXECUTING 的提案收尾。
                // 进程被系统杀掉、断电、或执行到一半闪退时，台账会停在 EXECUTING；
                // 不处理的话这条记录永远「正在执行」，用户界面上也一直转圈。
                // 这里只做收尾（已落库标 EXECUTED，否则标 FAILED），不重试写入。
                // --------------------------------------------------------
                runCatching {
                    com.qingji.app.ai.proposal.ProposalManager(
                        mainDb = com.qingji.app.data.local.AppDatabase.get(this@QingJiApp),
                        aiDb = com.qingji.app.data.local.ai.AiDatabase.get(this@QingJiApp),
                        imageRoots = com.qingji.app.data.local.PhotoDirs.allowedImageRoots(this@QingJiApp),
                        executors = listOf(
                            com.qingji.app.ai.proposal.PlanProposalExecutor(
                                com.qingji.app.data.repository.TrainingRepository(this@QingJiApp)
                            ),
                            com.qingji.app.ai.proposal.FoodLibraryProposalExecutor(
                                com.qingji.app.data.repository.QingJiRepository(this@QingJiApp),
                                com.qingji.app.data.local.AppDatabase.get(this@QingJiApp).aiProposalDao()
                            ),
                            com.qingji.app.ai.proposal.FoodLogAddProposalExecutor(
                                com.qingji.app.data.repository.QingJiRepository(this@QingJiApp),
                                com.qingji.app.data.local.AppDatabase.get(this@QingJiApp).aiProposalDao()
                            ),
                            com.qingji.app.ai.proposal.TrainingPlanCreateProposalExecutor(
                                com.qingji.app.data.repository.TrainingRepository(this@QingJiApp),
                                com.qingji.app.data.local.AppDatabase.get(this@QingJiApp).aiProposalDao()
                            ),
                            com.qingji.app.ai.proposal.TrainingRecordCreateProposalExecutor(
                                com.qingji.app.data.repository.TrainingRepository(this@QingJiApp),
                                com.qingji.app.data.local.AppDatabase.get(this@QingJiApp).aiProposalDao()
                            ),
                            com.qingji.app.ai.proposal.BusinessProposalExecutor(
                                com.qingji.app.data.repository.QingJiRepository(this@QingJiApp),
                                com.qingji.app.data.repository.SelfDisciplineRepository(this@QingJiApp),
                                com.qingji.app.data.local.AppDatabase.get(this@QingJiApp).aiProposalDao()
                            ),
                            com.qingji.app.ai.proposal.CustomStrengthExerciseAddProposalExecutor(
                                com.qingji.app.data.repository.TrainingRepository(this@QingJiApp),
                                com.qingji.app.data.local.AppDatabase.get(this@QingJiApp).aiProposalDao()
                            ),
                            com.qingji.app.ai.proposal.CustomCardioExerciseAddProposalExecutor(
                                com.qingji.app.data.repository.TrainingRepository(this@QingJiApp),
                                com.qingji.app.data.local.AppDatabase.get(this@QingJiApp).aiProposalDao()
                            ),
                            com.qingji.app.ai.proposal.CustomCardioMetUpdateProposalExecutor(
                                com.qingji.app.data.repository.TrainingRepository(this@QingJiApp),
                                com.qingji.app.data.local.AppDatabase.get(this@QingJiApp).aiProposalDao()
                            )
                        )
                    ).recoverExecuting()
                }.onFailure { e ->
                    // 收尾失败不该拦着 App 启动，下次启动会再试一次
                    com.qingji.app.util.AppErrorLog.record(
                        this@QingJiApp, "启动/提案收尾", e.message, e
                    )
                }
            } catch (e: Exception) {
                // 以前这里是裸协程，一旦写库失败（磁盘满、数据库损坏）异常没人接，
                // 会直接抛到主线程把 App 干掉，表现就是「一打开就闪退」。
                // 现在吞掉异常：标准库没读到顶多搜索列表空，不该让整个 App 起不来。
                com.qingji.app.util.AppErrorLog.record(
                    this@QingJiApp, "启动/初始化", e.message, e
                )
            }
        }
    }

    /** 崩溃时把堆栈写到 files/crash/，便于用户回传；不拦截默认处理。 */
    private fun installCrashLogger() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            com.qingji.app.util.CrashLogStore.save(this@QingJiApp, thread, throwable)
            com.qingji.app.util.AppErrorLog.record(
                this@QingJiApp, "崩溃/${thread.name}", throwable.message, throwable
            )
            previous?.uncaughtException(thread, throwable)
        }
    }

    private fun isSecondaryProcess(): Boolean {
        val processName = if (android.os.Build.VERSION.SDK_INT >= 28) {
            getProcessName()
        } else {
            val am = getSystemService(android.app.ActivityManager::class.java)
            am?.runningAppProcesses
                ?.firstOrNull { it.pid == android.os.Process.myPid() }
                ?.processName
        }
        return processName != null && processName != packageName
    }
}
