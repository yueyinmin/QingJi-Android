# QJ-OPPO-HEALTH-INTEGRATION · OPPO 健康数据通道

- 分支：`feature/health-agent-v6.1`
- 结论先行：**轻记没有、也不会直连 OPPO 私有接口。唯一链路是 `OPPO 健康 → Health Connect → 轻记`。本轮无 OPPO 真机（`adb devices` 空列表），所以 OPPO 侧 7 项验证全部为「未验证」，不写成通过。**

---

## 1. 链路与责任边界

```text
OPPO 手环/手表  →  OPPO 健康（com.oplus.healthservice / oplus.healthservice）
                        │  写入 Health Connect（系统组件）
                        ▼
                 Health Connect（androidx.health.connect）
                        │  DataOrigin.packageName 标记来源
                        ▼
    轻记 HealthConnectDataReader → external_health_record（sourcePackage 落库）
                        │
                        ▼
        统一健康数据中心 HealthDataRepository → Agent 工具 → 回答
```

| 层 | 轻记的责任 | 不属于轻记的责任 |
|---|---|---|
| 采集 | 通过标准 SDK 读取已授权类型 | OPPO 是否把数据写进 HC（由 OPPO 与系统决定） |
| 存储 | 幂等落库、软删、保留 `sourcePackage` | OPPO 的原始精度与采样频率 |
| 分析 | 同来源求和、跨来源取主导来源、不双计 | OPPO 健康 App 内的算法结论 |

**不成立的说法（禁止出现在对外文案里）**：轻记已接入 OPPO 健康 SDK / 轻记能读 OPPO 私有健康库 / 支持 OPPO 全量健康数据。

## 2. 代码事实（已核实，可复现）

| 事实 | 依据 |
|---|---|
| 依赖里只有 `androidx.health.connect:connect-client:1.1.0`，无 OPPO SDK | `app/build.gradle` |
| `healthconnect/` 19 个文件全部只依赖标准 HC API | `app/src/main/java/com/qingji/app/healthconnect/` |
| 来源包名按 `DataOrigin.packageName` 落库到 `external_health_record.sourcePackage` | `HealthConnectRecordMapper` |
| 数据来源在「健康数据」页真实展示（含记录数、最后写入时间、数据类型） | `health/data` 统一层 + `ExternalHealthRecordDao.sourceStats()` |
| 同一天多来源不相加，取主导来源 | `ExternalHealthAggregator.dominantTotal()` |
| 撤权后只清理非本 App 来源的记录 | `ExternalHealthRepository.cleanupRevokedTypes()` |

## 3. 与 V6.1 新增部分的关系

V6.1 没有改 HC 采集链路，改的是**数据进入 Agent 的那一段**：

| 之前 | V6.1 |
|---|---|
| Agent 通过 `get_external_health_data` 直接读 `ExternalHealthRepository` | 走 `HealthDataRepository.getExternalOverview()`，返回同一份聚合 + `source/quality/freshness` |
| 无法回答「这个数字是谁写的」 | 工具 envelope 带 `source`（`HEALTH_CONNECT` / `LOCAL_QINGJI`），回答可追溯到来源 |
| 未授权时可能显示 0 | 未授权返回 `unsupported(reason)`，绝不返回 0 |

## 4. OPPO 真机验证清单（本轮全部 BLOCKED）

`adb devices` 输出：

```text
List of devices attached
（空）
```

| # | 验证项 | 状态 | 未验证的后果 | 解除条件 |
|---|---|---|---|---|
| 1 | OPPO 健康是否安装 | **BLOCKED** | 无法确认用户侧是否有数据源 | 接入 OPPO 机型（Android 13+ 或装 HC） |
| 2 | Health Connect 是否可用 | **BLOCKED** | 可能误判「未安装」 | 同上，看「健康数据」页状态文案 |
| 3 | OPPO 是否写入对应数据类型 | **BLOCKED** | 步数/睡眠可能长期「暂无」 | 在 OPPO 健康里绑定设备并走一天 |
| 4 | 轻记是否拿到读取权限 | **BLOCKED** | 授权弹窗可能不含 OPPO 来源 | 授权后看「数据来源」是否出现 `oplus.healthservice` |
| 5 | 读到的数据是否真实 | **BLOCKED** | 可能出现「有行但数值异常」 | 与 OPPO 健康 App 内同名指标逐项对数 |
| 6 | 来源是否能识别 | **BLOCKED** | 无法区分手机与手表 | 看 `sourcePackage` 是否为 OPPO 包名 |
| 7 | 时间戳与单位是否正确 | **BLOCKED** | 跨时区/跨午夜可能错位一天 | 对比 OPPO 记录的起止时间与轻记 `recordDate` |

## 5. 已知待验证点（假设，不是结论）

| 假设 | 若不成立的后果 | 首选处置 |
|---|---|---|
| `getSdkStatus(context, "com.google.android.apps.healthdata")` 在 OPPO 上能正确返回 | 页面误报「未安装 Health Connect」 | 改为不带包名的 `getSdkStatus(context)` |
| OPPO 健康写入 HC 有数小时延迟 | 用户以为同步失败 | 页面已展示「最后写入时间」，文案提示存在延迟 |
| ColorOS 后台策略压制 WorkManager | 周期同步长期不执行 | 主路径是「进页面即同步」，不依赖后台 |
| OPPO 与第三方运动 App 同时写入同类型数据 | 用户疑惑「为什么不是相加」 | 页面已写明「多来源不相加，取主导来源」 |

## 6. 若 OPPO 缺少某类数据

按工单要求：**记录限制，保证其它数据正常工作**。

- 缺失类型在该域返回 `HealthDataResult(data = null, quality = MISSING/UNSUPPORTED, warnings = ["没有可用数据"])`。
- 不创建占位记录、不返回 0、不影响其它域的查询。
- 用户可见文案统一为「暂无数据」或「已关闭读取」，两者严格区分。

## 7. 复现命令

```bash
adb devices
grep -rn "oplus\|OPPO" app/src/main/java/com/qingji/app/healthconnect/   # 期望：无输出
grep -rn "health.connect" app/build.gradle
```
