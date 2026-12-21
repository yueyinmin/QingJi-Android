# Baseline Profile（v1.5.6 D批性能P1）

## 现在是什么状态

- 工程配置已接好：`androidx.baselineprofile` 插件 1.3.3（与 Macrobenchmark 同版，
  兼容 AGP 8.9.1 / Gradle 8.11.1 / Kotlin 2.0.21）、`:baselineprofile` 生成器模块、
  app 内 `androidx.profileinstaller:profileinstaller:1.4.1`。
- `app/src/main/generated/baselineProfiles/baseline-prof.txt` 里现在是**手工种子规则**：
  只有冷启动/首页/四 Tab/AI 页涉及的 16 个已核实存在的类级规则，
  不是设备实测生成的 profile。它的作用是让 AGP/R8 的 profile 合并链路先通、
  给 ART 一点启动类提示；收益未经实测，不要对外宣称提速了多少。
- **BLOCKED：真 profile 还没生成。** 生成需要 API 28+ 设备（API 33+ 免 root），
  本批环境没有真机/emulator。生成后插件会覆盖上面那份种子规则，
  并同时产出 `startup-prof.txt`（DEX 布局优化用）。

## 怎么生成（mulin 本机或 CI 有设备时）

先看警告：生成用的 profileable 包是 debug 签名，**盖不住正式签名包**，
在装有真实数据的手机上跑会装不上、甚至需要先卸载（数据会丢）。
优先用模拟器（API 33+，Google APIs 镜像）或备用机；
实在要用主力机，先在 App 内导出 `.qjbackup` 并确认能恢复，再跑。

```powershell
cd C:\qingji-git\QingJi-Android-phase2
git fetch
git checkout main
git pull --ff-only
# 连上设备（模拟器或真机，adb devices 能看到），且 App 已完成首次引导进到首页
.\gradlew.bat :app:generateReleaseBaselineProfile
```

- 旅程在 `BaselineProfileGenerator.kt`：冷启动 → 首页滚动 → 进展/日记/我的/首页
  四个 Tab → AI 管家 → 返回。找不到的入口会跳过不报错，
  所以生成后**必须人工核对** `baseline-prof.txt` 里有
  `HomeScreenKt`、`AiChatScreenKt`、`QingJiAppRootKt` 等类，
  没有就说明旅程没走到（多半是引导没完成或入口文案变了），修旅程重新生成。
- 生成结果写回 `app/src/main/generated/baselineProfiles/`，把
  `baseline-prof.txt` + `startup-prof.txt` 一起提交。
- 每个正式版发版前重新生成一次（代码变了，旧 profile 覆盖率会衰减）。

## 怎么验证真的生效（生成之后）

1. 打 release 包，解压 APK 看 `assets/dexopt/baseline.prof` 存在且非空。
2. 装到设备上首次启动后，ProfileInstaller 会把 profile 交给 ART；
   `adb shell cmd package dump-profiles com.qingji.app` 可看编译状态。
3. 冷启动对比要用 Macrobenchmark 或至少 `adb shell am start -W` 多次取中位数，
   并区分「首次启动（profile 刚装）」和「装后重启」两种口径，不要拿单次数据下结论。

## 包体积影响估算

- profileinstaller 1.4.1 本体约 30–60 KB（R8 后更小，估算，未实测）。
- 手工种子 profile 编译后 `baseline.prof` 只有几百字节量级；
  真生成后通常几十 KB（Compose 应用常见 20–80 KB，估算）。
- 合计对 APK 增量预计 < 150 KB，相对于现有包体积可忽略；
  发版时以实际 APK 大小差为准，不要把估算写进更新说明。
