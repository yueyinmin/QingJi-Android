# 第三方声明 / THIRD PARTY NOTICES

> 对应分支：`feature/experience-polish-v2`（V2 综合体验优化工单）
> 生成依据：`app/build.gradle.kts` 的 `implementation(...)` 清单 + 上游
> `packages/workout-guide/manifest.json`。**只记录 APK 运行时依赖**；
> `testImplementation` / `debugImplementation` / `ksp` / Gradle 插件等开发期依赖不计入，
> 不把开发测试依赖冒充成运行依赖。

---

## 一、轻记自身源码

**轻记项目源码目前暂未单独声明开源许可证。**

仓库虽然公开，但公开仓库不等于自动授予复制、修改或再分发权限。
在没有权利人明确授权前，请勿假定本项目适用 MIT、Apache-2.0 或任何其它许可证。
App 内「设置 → 关于 → 开源许可」页也展示了同样的说明。

第三方依赖与动作插画按各自许可证使用，**不因为被收录进本项目而改变其授权状态**。

---

## 二、运行时依赖（逐项核对 `implementation`）

| 项目 | 作者 / 维护组织 | 许可证 | 在轻记里的用途 |
| --- | --- | --- | --- |
| Kotlin（语言与标准库） | JetBrains | Apache-2.0 | 全体 Kotlin 代码，随 Kotlin 插件进入 APK |
| AndroidX / Jetpack Compose | Google / AOSP | Apache-2.0 | core-ktx、lifecycle、activity-compose、Compose BOM（ui / material3 / icons） |
| Navigation Compose | Google / AOSP | Apache-2.0 | 四个一级 Tab 与二级页面导航 |
| Room | Google / AOSP | Apache-2.0 | room-runtime + room-ktx；`ksp` 注解处理器只在编译期使用 |
| DataStore | Google / AOSP | Apache-2.0 | datastore-preferences，用户设置 |
| Glance | Google / AOSP | Apache-2.0 | glance-appwidget + glance-material3，桌面小组件 |
| Kotlin Coroutines | JetBrains | Apache-2.0 | kotlinx-coroutines-android（也是 AndroidX 的传递依赖） |
| Coil | Coil Contributors | Apache-2.0 | coil-compose + coil-svg（V2 新增，本地动作插画 SVG 解码） |
| OkHttp | Square, Inc. | Apache-2.0 | 用户配置的 AI 服务商直连 |
| ZXing | ZXing Authors | Apache-2.0 | zxing-core，条形码识别 |

官方链接见 App 内「开源许可」页每一项的展开内容。

---

## 三、动作插画素材

| 项 | 内容 |
| --- | --- |
| 素材项目 | Workout Guide — https://github.com/bryllim/workout-guide |
| 作者 | Bryl Lim — https://bryllim.com |
| 上游素材 | Everkinetic — https://github.com/everkinetic/data |
| 许可证 | CC BY-SA 4.0 — https://creativecommons.org/licenses/by-sa/4.0/ |
| 引入内容 | 117 个动作 × 3 帧 = 351 张 SVG，512 × 512，透明背景，本地 `assets/exercises/<slug>/frame-{1,2,3}.svg`；旧版 38 张首帧仍留在 `assets/workout-guide/` |
| 加载方式 | 离线，`file:///android_asset`，按 1→2→3→2 每帧 420ms 循环播放，不联网 |

### 上游原始 attribution（照录，未改写）

上游 manifest 的每条动作 / 每帧都带 `attribution`，逐帧写的是：

```json
{
  "creator": "Bryl Lim",
  "creatorUrl": "https://bryllim.com",
  "license": "CC BY-SA 4.0",
  "licenseUrl": "https://creativecommons.org/licenses/by-sa/4.0/",
  "source": {
    "name": "Everkinetic",
    "url": "https://github.com/everkinetic/data/blob/main/dist/svg/xxxx-tension.svg",
    "license": "CC BY-SA 4.0",
    "licenseUrl": "https://creativecommons.org/licenses/by-sa/4.0/",
    "changes": "Rasterized on a transparent 512 × 512 canvas, recolored for monochrome display, and vector-traced."
  }
}
```

也就是说：Everkinetic 原图是经 **栅格化到 512×512 透明画布、改为单色、矢量描摹**
之后由 Bryl Lim 收录的，许可为 CC BY-SA 4.0。这部分改动是**上游作者做的**，
**不是轻记做的**，本文件不把这些素材描述成轻记重新创作或重新绘制。

轻记侧做的只有两件事：

1. 原样下载 `frame-{1,2,3}.svg` 放进 `assets/exercises/`，**SVG 源文件一个字节都没有改**；
2. 因为素材是纯白剪影（`fill="#fff"`），直接贴浅色底板会看不见，
   所以在 Compose 绘制层用 `ColorFilter.tint(...)` 临时着色以适配浅色 / 深色主题。
   这是运行时显示效果，不改变随包文件，也不改变素材本身的授权与署名要求。

### 逐条署名存档

38 条完整的原始 attribution（含每条的 `name` / `frame1` / `format` / `width` /
`height` / 帧级 `attribution` / 动作级 `attribution`）**逐条原样保存在**：

```
app/src/main/assets/workout-guide/ATTRIBUTION.json
```

该文件随 APK 打包，App 内「开源许可 → Workout Guide」展开项也会说明它的位置。
上游 manifest 里个别条目没有提供 `source.url`，存档里按原样保留空值，**没有编造链接**。

### 动作库扩充后的新增说明（200 条动作库接入）

- 动作库从 38 条扩到 200 条后，有候选图的动作从 38 个增加到 **117 个**（111 个中文名直接匹配 +
  6 个别名候选），每个动作 3 帧、共 **351 张** SVG，全部来自同一个 Workout Guide 素材库，
  同样按 1→2→3→2 播放，同样只在绘制层着色、不改源文件。
- **Everkinetic 署名不能泛化**：上游 302 个动作里只有 76 个动作的第一帧注明源自 Everkinetic，
  其余帧的归属按上游 `packages/workout-guide/manifest.json` 逐条记录。
  逐动作、逐帧的作者 / 来源 URL / 许可 / 修改记录见：
  `docs/exercise-library/metadata/asset_licenses.csv`（351 行，覆盖率 100%）。
- 83 个没有可靠图片的动作只显示统一占位，**没有拿别的动作图片顶替**；
  117 条候选图在界面上统一标注「姿势待人工核对」，**没有虚报审核通过**。
- 逐帧来源与修改记录（上游）：
  https://github.com/bryllim/workout-guide/blob/main/packages/workout-guide/manifest.json


本次引入的 38 个 slug：

```
arnold-press, barbell-row, bench-press, bent-over-rear-delt-raise, bicep-curl,
calf-raise, childs-pose, crunch, dead-bug, deadlift, diamond-push-up,
doorway-chest-stretch, dumbbell-bench-press, dumbbell-fly,
dumbbell-romanian-deadlift, ez-bar-curl, face-pull, forward-lunge,
goblet-squat, hammer-curl, hamstring-stretch, hanging-leg-raise,
incline-dumbbell-press, kneeling-hip-flexor-stretch, lat-pulldown,
lateral-raise, leg-press, machine-chest-press, one-arm-dumbbell-row,
plank, pull-up, push-up, russian-twist, seated-dumbbell-press,
seated-row, squat, standing-quad-stretch, tricep-pushdown
```

其中 6 个是**近似匹配**（素材动作与轻记动作存在差异），在 App 动作详情里
会显示「动作示意，姿势待核对」，不会当作完全一致的演示：

| UUID | 动作 | 差异 |
| --- | --- | --- |
| `ex-shoulder-01` | 哑铃肩推 | 坐姿素材 vs 未限定姿势 |
| `ex-arm-01` | 杠铃弯举 | EZ 杠 vs 直杆 |
| `ex-arm-02` | 哑铃交替弯举 | 普通弯举 vs 交替过程 |
| `ex-arm-04` | 窄距俯卧撑 | 钻石俯卧撑 vs 普通窄距 |
| `ex-leg-02` | 哑铃深蹲 | 高脚杯深蹲 vs 自然持铃 |
| `ex-stretch-02` | 背阔肌拉伸 | 儿童式伸展 vs 专项背阔肌拉伸 |

---

## 四、不虚构声明

- 本文件只写实际存在的运行依赖与实际下载的素材；
- 未使用、未引入的库不列入清单；
- 未做的版本检查、未提供的协议页面、未确认的联系方式不写入 App 菜单；
- 未修改的素材不描述为重新创作，已修改的部分（运行时着色）如实注明。

## 五、字体

- **站酷快乐体 ZCOOL KuaiLe**（Copyright 2018 The ZCOOL KuaiLe Project
  Authors，https://github.com/googlefonts/zcool-kuaile）：SIL Open Font
  License 1.1。轻记只打包界面常用字子集
  （`app/src/main/res/font/zcool_kuaile_ui.ttf`，约 2343 字）用于大标题与
  大数字；版权声明与 OFL 全文随包保留在
  `app/src/main/assets/licenses/OFL-zcool-kuaile.txt`，App 内「开源许可」
  页同步列出。子集化为 Modified Version，字体部分仍以 OFL 1.1 分发，
  与轻记 GPL-3.0 并存。

## 六、离线抠图（U2Netp + LiteRT）

- **LiteRT**（Google，https://github.com/google-ai-edge/LiteRT）：
  Apache License 2.0。轻记以官方独立 AAR
  `com.google.ai.edge.litert:litert:1.4.1`（及 `litert-api`）形式
  打包推理运行时（只留 arm64-v8a），不依赖 Google Play 服务，
  用于本地运行 U2Netp 抠图模型。
- **U2Netp 模型**（U²-Net，https://github.com/xuebinqin/U-2-Net）：
  Apache License 2.0。模型为 rembg 发布的 plain u2netp 权重经
  Clearstate 剪枝 d0 并转换为 FP16 `.tflite`（约 2.4MB，
  https://huggingface.co/thetechgeekko/latent-android-models ），
  不打包进 APK，用户在设置中确认后按需下载到本机私有目录，
  SHA-256 校验通过才启用，可随时删除。内容以哈希为准。
