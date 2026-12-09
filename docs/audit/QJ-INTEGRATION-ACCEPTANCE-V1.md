# QJ-INTEGRATION-ACCEPTANCE-V1 · 集成验收与 main 合入评估

- 时间：2026-12-09 13:57
- 仓库：`C:/qingji-git/QingJi-Android-phase2`
- 分支：`feature/qj-next-f-stability`（UI V3 / AI V2 均在此工作区串行完成）
- 结论：**PASS WITH RISKS**；仅输出建议，不执行 commit / push / merge。

## 1. 开始前状态

| 项 | 值 |
| :--- | :--- |
| HEAD | `8f5bb520f6211baf538e7fd0e83d578100477f18`（用户确认的 UI V3 基线） |
| `git fetch origin` | 成功，无新提交 |
| `origin/main` | `5e8ada3685ef96cb35c6f9dfdaa1668cb2fe7ec5` |
| merge-base | `5e8ada3685ef96cb35c6f9dfdaa1668cb2fe7ec5` |
| ahead / behind | `0 24`：功能分支领先 24 提交，远端无独占提交 |
| 合并预检 | `git merge-tree` 未发现冲突标记；**未执行合并** |
| 工作区结尾状态 | 7 个源码/测试文件修改 + 3 份新报告未跟踪（本轮产物，未提交） |

## 2. A–F 完整性矩阵（只验收，不重做）

| 阶段 | 状态 | 依据 |
| :--- | :--- | :--- |
| A 数据安全 | `PRESENT & VERIFIED`（JVM）/ 真机 `BLOCKED` | 备份 V2 + 睡眠/外部健康 v10 + 旧附件清理；`BackupArchiveTest` 6 例、迁移链测试；真机跨设备未验 |
| B 健康数据 | `PRESENT & VERIFIED`（JVM）/ HC、OPPO `BLOCKED` | 生命体征、按频率完整度、结构化冲突、权限三态；`HealthDataV62Test` 7 例；无设备 |
| C AI 管家 | `PARTIAL → PRESENT & VERIFIED`（JVM） | 按需快照 + 状态机 + 记忆门禁已接链；重试/规则层为纯函数参考实现；真实模型 `BLOCKED` |
| D 饮食训练 | `PRESENT & VERIFIED`（JVM）/ 视觉 `BLOCKED` | 食物可信度、种子保护、多菜品解析已接 AI 识别；三源去重与训练统计纯函数；真实视觉模型未验 |
| E 首页体验 | `PRESENT & VERIFIED`（静态+JVM）/ 真机 `BLOCKED` | FULL/SIMPLE、ExerciseWeekCard、今日数据中心三源去重；`HomeDualModeTest`；真机交互未验 |
| F 工程稳定化 | `PRESENT & VERIFIED` / 性能 `BLOCKED` | README 已同步真实版本/测试规模；domain 边界干净；性能 8 项无设备 |

未发现 `NOT FOUND` 或本轮造成的 `REGRESSION`。

## 3. UI V3 集成回归

| 项 | 结果 |
| :--- | :--- |
| 深色页面背景 | `Color.Black` → `hsl(base,0.10,0.055)` 深炭灰；页面/普通卡片/抬升卡片三级亮度 |
| 20 套主题 | `ThemePaletteTest` 语义断言全绿：亮度区间、层级、主文字对比度 ≥7 |
| 浅色主题 | 未改浅色 token；测试通过 |
| PageTopBar | 仍与页面共用背景 token；`TopBarSeamlessTest` 改为语义断言，未删测试 |
| 首页 FULL/SIMPLE | 设置持久化与数据同源未改；`HomeDualModeTest` 通过 |
| ExerciseWeekCard / 今日数据面板 | 未重做；E 阶段三源去重保留 |
| 导航 / Motion | 未发现可复现缺陷，未做无关改动；真机黑块/残影 `NOT VERIFIED` |
| AboutScreen 等页面 | 统一使用 `PageBackground`，主题修复后无旧背景残留 |

## 4. AI V2 集成回归

| 项 | 结果 |
| :--- | :--- |
| 真实调用链 | 已审计：输入 → ImageRecorder → Provider → Parser → Sanitizer → NutritionMatch → RecordConfirm → AiSaveGate |
| NutritionMatch 60 分保底 | 已移除；单字重叠 0 分；括号修饰剥离；默认阈值 55 → 75 |
| AiError | 404 → `ModelUnavailable`，408 → `Timeout`；其余分类保留；日志脱敏未改 |
| 用户编辑保护 | `FoodRefinePatch.userEdited/editedFields` 与 `AiPrompts` 规则确认存在，未破坏 |
| 确认写入边界 | `RecordConfirm` + `AiSaveGate` 未改；候选不自动写入 |
| 多菜品 / 结构化 dishes | 8 项不截断；`AiRecognitionQualityTest` 通过 |
| 语音 / 真实图片 / 真实模型 | `NOT VERIFIED`（无设备/无 Key） |

## 5. 自动化验证

| 命令 | 结果 |
| :--- | :--- |
| `./gradlew testDebugUnitTest` | **1601 / 0 失败 / 0 错误 / 0 跳过** |
| `./gradlew assembleDebug` | 通过 |
| `./gradlew assembleRelease` | 通过 |
| Release APK | 20,619,453 B，SHA-256 `e09c147971a721ede23c4b489556748d0023abb4195125406597558cb9c7a805` |
| `TrainingViewModelB112Test` | 本轮全量未出现失败；历史 flaky 记录仍保留，不因单次通过宣称消失 |

## 6. 真机验收矩阵

| 项 | 状态 |
| :--- | :--- |
| FULL/SIMPLE 切换与重启持久化 | BLOCKED（无设备） |
| 深色/浅色主题观感、天青主题 | BLOCKED |
| PageTopBar / 状态栏连续性 | BLOCKED |
| AI 拍照/相册识别、确认页编辑、reSplit | BLOCKED |
| 网络/401/429/模型错误提示真机呈现 | BLOCKED |
| 确认前不写入真机验证 | BLOCKED（JVM 边界测试通过） |
| OPPO / Health Connect / 真实模型 | BLOCKED（无设备/账号/Key） |

## 7. 跨模块检查

- UI V3 只改主题 token / 测试 / 注释，未触碰 AI 识别与确认页业务逻辑。
- AI V2 只改 `NutritionMatch` 与 Provider 错误映射，未触碰主题 token、导航或首页双模式。
- 本轮无 Entity / DAO / AppDatabase / Migration 改动；无重复 Repository、数据源或权限申请。
- 用户确认写入边界仍有效。

## 8. main 合入评估与建议

| 评估项 | 结论 |
| :--- | :--- |
| 功能分支是否包含所有改动 | **否**：当前 7 个源码/测试修改未提交，3 份报告未跟踪 |
| `origin/main` 是否变化 | 否，`5e8ada3` 未变 |
| ahead / behind | 0 / 24 |
| 冲突预检 | 未发现冲突标记 |
| 测试 / Release 构建 | 通过 |
| P0/P1 阻塞 | 代码层无 P0；真机验收与真实模型为 P1 未验证 |
| 是否建议直接合入 main | **暂不建议** |

**推荐方案**：先由用户批准把当前工作区改动提交到功能分支 → 推送功能分支供 CI → 完成真机验收矩阵后再开 PR 合入 main。未获批准前不执行 commit/push/merge。

## 9. 最终结论

`PASS WITH RISKS`。代码层集成验收通过、无回归；真机与真实模型项保留 BLOCKED，当前改动尚未提交，因此不具备直接合入 main 条件。
