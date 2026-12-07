# QJ-HEALTH-PLATFORM-V3 · OPPO 兼容性报告

**结论先行：本轮没有 OPPO 真机，所有真机项均未验证。以下内容分「已核实的代码事实」与「待真机确认的假设」两部分，不把假设当结论。**

---

## 1. 本机环境核实

| 项 | 结果 |
|---|---|
| `adb devices` | **空列表**，无连接设备 |
| 设备系统版本 | 未知（无法读取） |
| OPPO 健康版本 | 未知 |
| Health Connect 是否可用 | 未知（设备侧） |

因此本报告**不包含任何 OPPO 实测数据**。

---

## 2. 已核实：代码层面的兼容性事实

| 事实 | 依据 |
|---|---|
| Health Connect 在 Android 14+ 是系统组件；Android 13 及以下需单独安装 | 官方 SDK 行为，`HealthConnectClient.getSdkStatus` 返回 `SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED` / 其它 |
| 轻记对 5 种状态分别给出文案 | `HealthConnectAvailability` + `statusText()` |
| 轻记只通过标准 Health Connect 读取，**不使用任何 OPPO 私有接口** | `healthconnect/` 全部代码只依赖 `androidx.health.connect.client` |
| 数据来源按 `DataOrigin.packageName` 记录 | `HealthConnectRecordMapper` 写 `sourcePackage` |
| 撤权后只清理「非本 App」来源的记录 | `ExternalHealthRepository.cleanupRevokedTypes()` |
| Provider 包名硬编码为 `com.google.android.apps.healthdata` | `HealthConnectManager.PROVIDER_PACKAGE_NAME`；这是各厂商通用包名（OPPO 也用它），但**未在 OPPO 上验证** |

> 说明：`PROVIDER_PACKAGE_NAME` 只用于 `getSdkStatus(context, packageName)` 的可用性判断。部分系统版本上该参数可省略，若 OPPO 机型上误判为「未安装」，第一处置手段是改为不带包名的 `getSdkStatus(context)`。此为**已知待验证点**。

---

## 3. 待真机确认（假设，不是结论）

| 假设 | 若假设不成立的后果 | 验证方法 |
|---|---|---|
| OPPO 健康会把步数/睡眠/体重写入 Health Connect | 数据中心这些项长期显示「暂无」 | 在 OPPO 健康里绑定设备并走一天，看 HC 里是否有对应记录；再回轻记同步 |
| OPPO 健康的数据会有延迟（数小时） | 用户以为同步失败 | 连续两天对比「HC 里的最新记录时间」与「实际活动时间」 |
| 「读取健康数据」权限弹窗包含 OPPO 来源 | 授权后仍读不到 | 授权后看数据中心「数据来源」是否出现 `oplus.healthservice` 之类包名 |
| 部分授权在 OPPO 上表现一致 | 只授一部分时读不全 | 只勾选「活动与步数」，看睡眠是否显示「已关闭读取」而不是「暂无」 |
| 后台同步在 OPPO 省电策略下能跑 | 周期同步长期不执行 | 开启写回后放置 6 小时以上，看「上次同步」时间是否推进 |

---

## 4. OPPO 机型上最容易踩的三个坑（经验假设，标注来源）

1. **ColorOS 的「自启动/后台冻结」**：WorkManager 周期任务可能被系统压制。轻记的对策是「打开页面即同步」，不依赖后台。真机上要确认「进页面 → 立即同步」这条主路径始终可用。
2. **HC 里出现两个来源写同一种数据**（OPPO 健康 + 小米运动等）：轻记已按「主导来源」取值，不会相加；但用户会疑惑「为什么显示 8 000 而不是 15 000」，需要数据中心把「数据来源」写清楚（已实现）。
3. **权限被系统静默回收**（长时间不用）：轻记每次同步都重新查 `getGrantedPermissions()`，未授权时显示「未授权」而不是「0 步」；撤权清理只删外部来源记录，不碰轻记自己写的。

---

## 5. 需要用户在 OPPO 上执行的最小验证集

1. 安装 APK → 打开「健康数据」→ 看顶部状态是「Health Connect 可用」还是「未安装/需要更新」。
2. 点「授权」→ 只勾选「活动与步数」→ 返回 → 看「授权状态」里该组是否显示「已授权 5 项」，其余组是否显示「未授权」。
3. 点「立即同步」→ 看「今日概览」步数是否与你手机上看到的步数接近（允许误差，因为口径不同）。
4. 看「数据来源」是否出现你手机上的健康 App 包名。
5. 选「90 天」点「回填 90 天」→ 看进度百分比推进、结束后「共 N 条记录」是否明显增加。
6. 再点一次「立即同步」→ 记录数不应异常翻倍（幂等验证）。
7. 到系统设置里撤销「睡眠」权限 → 回轻记刷新 → 睡眠应显示「已关闭读取」，且历史睡眠记录仍在。

以上 7 步对应验收清单的第 2/3/4/5/6/7/8 项，实测结果请回填到验收清单表格。
