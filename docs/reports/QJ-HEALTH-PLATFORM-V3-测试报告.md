# QJ-HEALTH-PLATFORM-V3 · 测试报告

日期：2026-12-07
分支：`feature/health-platform-v3`　代码 Commit：`5e5c652`　交付 HEAD：`ed9bbb1`

---

## 1. 结论

| 项 | 结果 |
|---|---|
| 单元测试 | **1416 tests / 0 failures / 0 errors / 0 skipped** |
| 其中本轮新增 | 48 例（健康平台 6 个测试类） |
| `assembleDebug` | 通过 |
| `assembleRelease` | 通过 |
| 签名校验 | `CN=QingJi`，证书 SHA-256 `07a2adf2…457136` |
| 版本 | versionName 1.4.7 / versionCode 147 / targetSdk 35 |
| 真机仪器测试 | **未执行**（`adb devices` 为空） |

统计来源：`app/build/test-results/testDebugUnitTest/TEST-*.xml` 全量累加（218 个结果文件）。

---

## 2. 新增测试明细

### 2.1 `HealthConnectRecordMapperTest`（10 例）
覆盖工单阶段 J 的「数据映射 / 单位转换 / 日期边界 / 幂等」。

| 用例 | 断言要点 |
|---|---|
| 步数映射为主值且单位是 count | `primaryValue=1234`、`unit=count`、`externalRecordId` 保留 |
| 同一条记录重复映射指纹一致 | 两次映射 fingerprint 相等（幂等基础） |
| 值变了指纹必须变 | 800 → 900 时 fingerprint 不同（源端编辑可识别） |
| 不同来源同数值指纹不同 | 指纹函数层验证 pkg 参与哈希 |
| 指纹是 64 位十六进制 | 长度与前缀字符集 |
| 睡眠归属起床日 | 上海时间 12-01 23:30 睡 → 12-02 07:30 起，`recordDate = 12-02`，480 分钟 |
| 普通记录归属起始日 | 12-02 09:00 开始 → `recordDate = 12-02` |
| 体重取公斤 | 68.4 kg，时间点记录 `start == end` |
| 营养换千卡并保留蛋白碳水 | 520 kcal / 30 g / 60 g / `extraJson` 含 fatG |
| 未知类型不伪造 | 指纹函数对未知输入仍稳定 |

### 2.2 `ExternalHealthAggregatorTest`（8 例）
覆盖工单 7.6「不得把多个应用的数据简单相加」。

| 用例 | 断言要点 |
|---|---|
| 两来源步数不相加 | 8000 + 7600 → 结果 **8000**（不是 15600），来源为 OPPO |
| 同来源多条相加 | 3000 + 4500 → 7500 |
| 体重不求和取最晚 | 68.0 / 67.4 → 67.4 |
| 睡眠取最长一段 | 60 分钟小睡 + 470 分钟主睡 → 470，并带深睡 95 / REM 80 |
| 心率取均值 | 70 / 90 → 80 |
| 软删记录不参与 | 只有一条已软删 → 0 步、`hasAny=false` |
| 空数据全零 | 无记录时值全零且 `hasAny=false` |
| 来源集合去重 | 两个来源 → Set 大小 2 |

### 2.3 `HealthConnectHistoryImporterTest`（8 例，Robolectric）
覆盖「历史同步 / 断点续传 / 日期边界」。

| 用例 | 断言要点 |
|---|---|
| 首次回填覆盖完整范围 | 90 天 → `today-89 ~ today` |
| 已覆盖则跳过 | 已到 120 天前 → 返回 null |
| 只补更早缺口 | 已有 10 天、目标 90 天 → 补 `-89 ~ -11` |
| 分块从新到旧且 ≤7 天 | 2 块，边界正确 |
| 分块无缝隙无重叠 | 相邻块 `newer.from - 1 == older.to` |
| 起止倒置返回空 | 空列表 |
| 单日范围一块 | 1 块，起止同日 |
| 默认与选项 | `DEFAULT_DAYS=90`，`RANGE_OPTIONS=[7,30,90,365]` |

### 2.4 `HealthSyncErrorTest`（7 例）
覆盖工单 6.6「禁止统一 catch 返回空列表」。

| 用例 | 断言要点 |
|---|---|
| 没数据是独立一类 | 标签「暂无数据」 |
| 未授权 ≠ 不可用 | 两个标签与文案都不同 |
| 部分授权带已授与缺失 | 标签「部分授权」，携带集合 |
| Token 失效不算失败 | 标签「已重建游标」 |
| 读失败 ≠ 保存失败 | 「读取失败」/「保存失败」 |
| 解析失败带类型名 | 文案含 recordType 与细节 |
| 所有分类都有非空标签 | 8 类遍历断言 |

### 2.5 `HealthContextProviderTest`（9 例）
覆盖工单阶段 H「按需读取，不无条件读全量」。

| 用例 | 断言要点 |
|---|---|
| 问运动只读运动层 | 含 ACTIVITY，不含 SLEEP/WEIGHT |
| 问睡眠只读睡眠层 | 含 SLEEP，不含 ACTIVITY |
| 问体重组合三层 | WEIGHT + NUTRITION + ACTIVITY |
| 问心率只读心率 | 含 HEART |
| 问饮食只读营养 | 含 NUTRITION |
| 无关键词只给概览 | 恰好 `{OVERVIEW}` |
| 一句话两领域 | ACTIVITY + SLEEP 同时命中 |
| 大小写不影响 | `BPM` 命中心率 |
| 窗口与字数上限 | 7 天 / 1200 字 |

### 2.6 `AppDatabaseMigration26To27Test`（4 例，Robolectric）
覆盖工单「数据迁移和兼容」。

| 用例 | 断言要点 |
|---|---|
| 新表存在且 16 列齐全 | `PRAGMA table_info` 顺序与实体逐字一致 |
| 4 个索引且指纹唯一 | `PRAGMA index_list` 检查 unique 标记 |
| 不动旧表数据 | 迁移前插入 food_log / snapshot，迁移后值不变 |
| 新表默认值符合契约 | startTime/endTime=0、unit=''、deletedAt IS NULL 等 |

---

## 3. 未能自动化的部分（如实标注）

| 项 | 原因 | 替代验证 |
|---|---|---|
| Changes API 真实往返 | 需要 Provider 进程 | 代码按官方示例签名实现，token 生命周期逻辑已审阅；真机验收第 10 项 |
| 权限弹窗、部分授权 | 需要系统 UI | 真机验收第 2/3 项 |
| 后台 Worker 实际执行 | 需要真机 + 时间 | 真机验收第 16 项 |
| 幂等在真实数据上的表现 | 需要真机重复同步 | 真机验收第 11/12 项 |
| 深色模式视觉 | Robolectric 下 Compose `Color.value` 恒为 0 | 真机验收第 19 项 |
| OPPO 数据共享 | 无设备 | OPPO 兼容性报告第 5 节 7 步 |

---

## 4. 回归风险说明

| 风险点 | 处置 |
|---|---|
| 旧 `HealthConnectDataReader` 语义改变 | 全仓搜索确认**零调用方**，改为抛错不影响任何现有路径 |
| `HealthDataCenterViewModel` 公开 API 变化 | 全仓搜索确认只有 `HealthDataCenterScreen` 使用，已同步重写 |
| Room 版本升级 | 迁移测试 4 例 + schema 27.json 已入库；未使用破坏性迁移 |
| AI 上下文注入 | `runCatching` 包裹，读失败返回 null，不影响回答主流程；既有 AI 测试全绿 |
| 主题系统 | 未改动 |

---

## 5. 构建产物

| 项 | 值 |
|---|---|
| Release APK | `安装包/轻记-v1.4.7-147-健康数据增量同步-正式版.apk` |
| SHA-256 | `9375d9f72e042e46f5202a0007423a594b967ed07fe490dfcbe16b3c946cdf1d` |
| 大小 | 20,488,381 字节 |
| 构建时间 | 2026-12-07 22:35 |
