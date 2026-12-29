package com.qingji.app.data.sticker

import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 一图多道菜贴纸分件的纯逻辑（无 Bitmap 依赖，单测直接覆盖）：
 * - [NormalizedRegion]：识别给的每道菜 bbox，归一化 0..1；
 * - [connectedComponents]：主体分割 alpha 掩码的连通域；
 * - [assignComponentsToDishes]：连通域按面积/位置分配给各道菜。
 */

/** 归一化区域（左/上/右/下，0..1，右下为排他边界语义）。 */
data class NormalizedRegion(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val area: Float get() = width * height
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f

    /** 落库格式 "l,t,r,b"（4 位小数，够裁切精度）。 */
    fun encode(): String =
        listOf(left, top, right, bottom).joinToString(",") {
            "%.4f".format(Locale.US, it)
        }

    /** 四边各外扩自身宽高的 [ratio]（bbox 紧贴菜品时先给抠图留边）。 */
    fun padded(ratio: Float): NormalizedRegion = NormalizedRegion(
        (left - width * ratio).coerceIn(0f, 1f),
        (top - height * ratio).coerceIn(0f, 1f),
        (right + width * ratio).coerceIn(0f, 1f),
        (bottom + height * ratio).coerceIn(0f, 1f)
    )

    /**
     * 只朝前景贴边的那几侧外扩（bbox 把菜切掉一半时，贴边侧就是切口侧）。
     * 已贴到原图边界的侧扩不动，返回与自身相等时调用方应接受现状。
     */
    fun expandedForEdgeTouch(touch: EdgeTouch, stepRatio: Float = 0.4f): NormalizedRegion =
        NormalizedRegion(
            if (touch.left) (left - width * stepRatio).coerceIn(0f, 1f) else left,
            if (touch.top) (top - height * stepRatio).coerceIn(0f, 1f) else top,
            if (touch.right) (right + width * stepRatio).coerceIn(0f, 1f) else right,
            if (touch.bottom) (bottom + height * stepRatio).coerceIn(0f, 1f) else bottom
        )

    fun iou(other: NormalizedRegion): Float {
        val l = max(left, other.left)
        val t = max(top, other.top)
        val r = min(right, other.right)
        val b = min(bottom, other.bottom)
        if (r <= l || b <= t) return 0f
        val inter = (r - l) * (b - t)
        val union = area + other.area - inter
        return if (union <= 0f) 0f else inter / union
    }

    companion object {
        /**
         * 清洗模型给的 bbox。接受两种口径：0..1 归一化，或 0..1000 千分比
         * （视觉模型常用）。太小（<3% 边长，多半是坐标编造）、几乎整图
         * （面积 >92%，对分件没信息量）、非有限/倒置一律判无效返回 null，
         * 调用方走连通域分件，不拿假框裁图。
         */
        fun sanitize(left: Double, top: Double, right: Double, bottom: Double): NormalizedRegion? {
            if (!listOf(left, top, right, bottom).all { it.isFinite() }) return null
            val scale = if (max(max(left, top), max(right, bottom)) > 1.5) 1000.0 else 1.0
            val l = (left / scale).toFloat().coerceIn(0f, 1f)
            val t = (top / scale).toFloat().coerceIn(0f, 1f)
            val r = (right / scale).toFloat().coerceIn(0f, 1f)
            val b = (bottom / scale).toFloat().coerceIn(0f, 1f)
            val region = NormalizedRegion(l, t, r, b)
            if (region.width < 0.03f || region.height < 0.03f) return null
            if (region.area > 0.92f) return null
            return region
        }

        fun decode(encoded: String?): NormalizedRegion? {
            if (encoded.isNullOrBlank()) return null
            val parts = encoded.split(",").map { it.trim().toDoubleOrNull() ?: return null }
            if (parts.size != 4) return null
            return sanitize(parts[0], parts[1], parts[2], parts[3])
        }

        /**
         * 一组 bbox 是否能用来分件：每道都有、且两两不高度重叠
         * （IoU ≥0.65 视为模型把同一区域复制给了多道菜，裁出来还是同图）。
         */
        fun usableForSplit(regions: List<NormalizedRegion?>): Boolean {
            if (regions.size < 2 || regions.any { it == null }) return false
            val list = regions.filterNotNull()
            for (i in list.indices) {
                for (j in i + 1 until list.size) {
                    if (list[i].iou(list[j]) >= 0.65f) return false
                }
            }
            return true
        }
    }
}

/** alpha 掩码里的一个连通域（像素坐标）。 */
data class StickerComponent(
    val id: Int,
    val areaPx: Int,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val centroidX: Float,
    val centroidY: Float
)

/**
 * 连通域标注结果：[label] 每像素所属连通域 id（-1 = 背景），
 * [components] 与 id 对齐。分配与掩码生成共用同一份标注，不重复扫图。
 */
class ComponentLabeling(
    val label: IntArray,
    val components: List<StickerComponent>,
    val width: Int,
    val height: Int
)

/** 4 连通标注（对角相接不算连通，分件更利落；盘子相切多为边相接仍会连成一块）。 */
fun connectedComponents(
    alpha: IntArray,
    width: Int,
    height: Int,
    alphaThreshold: Int = 16
): ComponentLabeling {
    val total = width * height
    val label = IntArray(total) { -1 }
    val components = ArrayList<StickerComponent>()
    if (width <= 0 || height <= 0 || alpha.size < total) {
        return ComponentLabeling(label, components, width, height)
    }
    val stack = IntArray(total)
    for (start in 0 until total) {
        if (alpha[start] <= alphaThreshold || label[start] >= 0) continue
        val id = components.size
        var sp = 0
        var area = 0
        var left = width
        var top = height
        var right = -1
        var bottom = -1
        var sumX = 0L
        var sumY = 0L
        label[start] = id
        stack[sp++] = start
        while (sp > 0) {
            val index = stack[--sp]
            val x = index % width
            val y = index / width
            area++
            sumX += x
            sumY += y
            if (x < left) left = x
            if (x > right) right = x
            if (y < top) top = y
            if (y > bottom) bottom = y
            fun visit(neighbor: Int) {
                if (alpha[neighbor] > alphaThreshold && label[neighbor] < 0) {
                    label[neighbor] = id
                    stack[sp++] = neighbor
                }
            }
            if (x > 0) visit(index - 1)
            if (x < width - 1) visit(index + 1)
            if (y > 0) visit(index - width)
            if (y < height - 1) visit(index + width)
        }
        components += StickerComponent(
            id = id,
            areaPx = area,
            left = left,
            top = top,
            right = right + 1,
            bottom = bottom + 1,
            centroidX = if (area == 0) 0f else sumX.toFloat() / area,
            centroidY = if (area == 0) 0f else sumY.toFloat() / area
        )
    }
    return ComponentLabeling(label, components, width, height)
}

/**
 * 把连通域分配给 [dishWeights] 道菜（下标即菜序，权重一般传克数）。
 *
 * 规则：
 * - 先滤噪点：面积 < 前景总面积 0.8% 的碎块（反光/桌面纹理）不参与，
 *   但若滤完不够分，放宽到只滤 <0.2% 再试一次；
 * - 有效连通域 < 菜数 → 分不开，返回 null（调用方回退整图并记日志）；
 * - 连通域多于菜数：最大的 N 块作种子，其余碎块按质心距离并入最近的种子
 *   （一道菜散成几块时仍归同一道）；
 * - 种子组与菜的对应：克数差异明显（最大/最小 ≥1.4）时按面积排名对克数
 *   排名（大份量多半占画面大）；克数接近时按阅读顺序（先上后下、同排
 *   先左后右）对识别输出顺序——模型列菜通常顺着画面扫。
 *
 * 返回每道菜分到的连通域 id 集合，下标与 [dishWeights] 对齐。
 */
fun assignComponentsToDishes(
    labeling: ComponentLabeling,
    dishWeights: List<Double>
): List<Set<Int>>? {
    val dishCount = dishWeights.size
    if (dishCount < 2) return null
    val foregroundPx = labeling.components.sumOf { it.areaPx }
    if (foregroundPx <= 0) return null

    fun significant(minRatio: Double): List<StickerComponent> =
        labeling.components
            .filter { it.areaPx >= foregroundPx * minRatio }
            .sortedWith(compareByDescending<StickerComponent> { it.areaPx }.thenBy { it.id })

    var pool = significant(0.008)
    if (pool.size < dishCount) pool = significant(0.002)
    if (pool.size < dishCount) return null

    // 种子 + 碎块就近并入
    val seeds = pool.take(dishCount)
    val groups = seeds.map { mutableSetOf(it.id) }.toMutableList()
    val groupArea = seeds.map { it.areaPx }.toMutableList()
    for (extra in pool.drop(dishCount)) {
        var best = 0
        var bestDist = Float.MAX_VALUE
        seeds.forEachIndexed { index, seed ->
            val dx = extra.centroidX - seed.centroidX
            val dy = extra.centroidY - seed.centroidY
            val dist = dx * dx + dy * dy
            if (dist < bestDist) {
                bestDist = dist
                best = index
            }
        }
        groups[best] += extra.id
        groupArea[best] += extra.areaPx
    }

    // 组 → 菜 的对应顺序
    val weightsValid = dishWeights.all { it.isFinite() && it > 0 }
    val weightSpread = if (weightsValid) {
        dishWeights.max() / dishWeights.min()
    } else {
        1.0
    }
    val groupOrder: List<Int> = if (weightsValid && weightSpread >= 1.4) {
        // 面积排名：groupOrder[k] = 面积第 k 大的组下标
        groups.indices.sortedWith(
            compareByDescending<Int> { groupArea[it] }.thenBy { seeds[it].id }
        )
    } else {
        // 阅读顺序：质心纵坐标分 4 排，同排按横坐标
        groups.indices.sortedWith(
            compareBy<Int> { (seeds[it].centroidY / max(1, labeling.height) * 4).toInt() }
                .thenBy { seeds[it].centroidX }
                .thenBy { seeds[it].id }
        )
    }
    val dishOrder: List<Int> = if (weightsValid && weightSpread >= 1.4) {
        dishWeights.indices.sortedWith(
            compareByDescending<Int> { dishWeights[it] }.thenBy { it }
        )
    } else {
        dishWeights.indices.toList()
    }

    val result = MutableList<Set<Int>>(dishCount) { emptySet() }
    for (rank in 0 until dishCount) {
        result[dishOrder[rank]] = groups[groupOrder[rank]].toSet()
    }
    // 防御：每道菜必须真分到东西，且互不重叠
    if (result.any { it.isEmpty() }) return null
    val seen = HashSet<Int>()
    for (set in result) {
        for (id in set) if (!seen.add(id)) return null
    }
    return result
}

/** 两组 bbox 中心是否近到像同一道菜（旧记录重抠去重判断用，预留纯函数）。 */
/** 前景 alpha 是否大面积贴住裁切框的某条边（贴边 = bbox 多半把菜切了）。 */
data class EdgeTouch(
    val left: Boolean = false,
    val top: Boolean = false,
    val right: Boolean = false,
    val bottom: Boolean = false
) {
    val any: Boolean get() = left || top || right || bottom

    override fun toString(): String = buildString {
        if (left) append("左")
        if (top) append("上")
        if (right) append("右")
        if (bottom) append("下")
    }
}

/**
 * 检测前景是否贴住裁切框边缘：某条边上前景像素占比 ≥ [minRatio] 判贴边。
 * bbox 准确时外扩留边后前景不该碰边；碰边且占比大，说明框把菜切掉了一截
 * （2026-12-27 牛肉炊饭贴纸右半被 bbox 竖切，右缘笔直）。
 * 阈值 2026-12-28 由 20% 降到 12%：浅色碗沿被判背景时贴边段只剩
 * 食物部分，占比常在 12%–20% 之间，旧阈值不触发扩框、直边落卡。
 * 邻菜探进框内一小条占比通常远低于 12%，不会误触发扩框。
 */
fun foregroundEdgeTouch(
    alpha: IntArray,
    width: Int,
    height: Int,
    alphaThreshold: Int = 16,
    minRatio: Float = 0.12f
): EdgeTouch {
    if (width <= 0 || height <= 0 || alpha.size < width * height) return EdgeTouch()
    var leftCount = 0
    var rightCount = 0
    for (y in 0 until height) {
        if (alpha[y * width] > alphaThreshold) leftCount++
        if (alpha[y * width + width - 1] > alphaThreshold) rightCount++
    }
    var topCount = 0
    var bottomCount = 0
    for (x in 0 until width) {
        if (alpha[x] > alphaThreshold) topCount++
        if (alpha[(height - 1) * width + x] > alphaThreshold) bottomCount++
    }
    return EdgeTouch(
        left = leftCount >= height * minRatio,
        top = topCount >= width * minRatio,
        right = rightCount >= height * minRatio,
        bottom = bottomCount >= width * minRatio
    )
}

enum class StickerSide { LEFT, TOP, RIGHT, BOTTOM }

/**
 * 已生成贴纸是否带「直边切口」：恰好一侧的 alpha 边界在 ≥40% 的行/列上
 * 落在同一坐标（笔直竖/横切），其余侧是自然轮廓。
 * 正常抠图轮廓弯曲不会命中（完整圆盘同坐标占比约两成）；包装盒等
 * 矩形物多侧笔直也不命中（不误判重抠）。阈值 2026-12-28 由 62%
 * 降到 40%：带勺子的碗直边只占四成行，旧阈值漏判、直边贴纸不重抠。
 */
fun straightCutSide(
    alpha: IntArray,
    width: Int,
    height: Int,
    alphaThreshold: Int = 16
): StickerSide? {
    if (width < 24 || height < 24 || alpha.size < width * height) return null
    val leftBounds = ArrayList<Int>()
    val rightBounds = ArrayList<Int>()
    for (y in 0 until height) {
        var l = -1
        var r = -1
        for (x in 0 until width) {
            if (alpha[y * width + x] > alphaThreshold) {
                if (l < 0) l = x
                r = x
            }
        }
        if (l >= 0) {
            leftBounds += l
            rightBounds += r
        }
    }
    val topBounds = ArrayList<Int>()
    val bottomBounds = ArrayList<Int>()
    for (x in 0 until width) {
        var t = -1
        var b = -1
        for (y in 0 until height) {
            if (alpha[y * width + x] > alphaThreshold) {
                if (t < 0) t = y
                b = y
            }
        }
        if (t >= 0) {
            topBounds += t
            bottomBounds += b
        }
    }
    fun straightRatio(bounds: List<Int>): Float {
        if (bounds.isEmpty()) return 0f
        // 容忍描边抗锯齿 ±2px：取出现最多的坐标邻域占比
        val counts = HashMap<Int, Int>()
        for (b in bounds) counts[b] = (counts[b] ?: 0) + 1
        var best = 0
        for ((coord, _) in counts) {
            var sum = 0
            for (d in -2..2) sum += counts[coord + d] ?: 0
            if (sum > best) best = sum
        }
        return best.toFloat() / bounds.size
    }
    val candidates = ArrayList<StickerSide>()
    if (leftBounds.size >= height * 0.45f && straightRatio(leftBounds) >= 0.40f) {
        candidates += StickerSide.LEFT
    }
    if (rightBounds.size >= height * 0.45f && straightRatio(rightBounds) >= 0.40f) {
        candidates += StickerSide.RIGHT
    }
    if (topBounds.size >= width * 0.45f && straightRatio(topBounds) >= 0.40f) {
        candidates += StickerSide.TOP
    }
    if (bottomBounds.size >= width * 0.45f && straightRatio(bottomBounds) >= 0.40f) {
        candidates += StickerSide.BOTTOM
    }
    return candidates.singleOrNull()
}

fun regionsCoincide(a: NormalizedRegion, b: NormalizedRegion): Boolean =
    abs(a.centerX - b.centerX) < 0.02f && abs(a.centerY - b.centerY) < 0.02f

/**
 * 描边前清理孤立碎块（2026-12-28 浮空弧条/小圆环）：回收逻辑
 * 咬断碗沿后会留下脱离主体的细弧条与小碎点，白描边沿剪影
 * 膨胀会把每块残渣单独勾成一圈白边。保留最大主连通域与
 * 面积 >= 最大域 [keepShareOfLargest] 的块（真双拼的第二块
 * 通常 >=25%，更不会被误删），其余核心像素 alpha 清零。
 * 只动 alpha 形状，不碰任何颜色规则；生成端与渲染层共用，
 * 存量贴纸靠渲染层直接生效。回收量异常（>前景 35%）时
 * 回退原 alpha，宁留碎点不毁主体。
 */
fun pruneSmallComponents(
    alpha: IntArray,
    width: Int,
    height: Int,
    keepShareOfLargest: Float = 0.08f
): IntArray {
    val total = width * height
    if (width <= 0 || height <= 0 || alpha.size < total) return alpha
    val labeling = connectedComponents(alpha, width, height, alphaThreshold = 128)
    if (labeling.components.size <= 1) return alpha
    val largest = labeling.components.maxOf { it.areaPx }
    val foreground = labeling.components.sumOf { it.areaPx }
    if (largest <= 0 || foreground <= 0) return alpha
    val keep = BooleanArray(labeling.components.size) {
        labeling.components[it].areaPx >= largest * keepShareOfLargest
    }
    if (keep.all { it }) return alpha
    var removed = 0
    for (component in labeling.components) {
        if (!keep[component.id]) removed += component.areaPx
    }
    if (removed > foreground * 0.35f) return alpha
    val out = alpha.copyOf()
    for (i in 0 until total) {
        val id = labeling.label[i]
        if (id >= 0 && !keep[id]) out[i] = 0
    }
    return out
}

/** 可分离二值腐蚀（水平+垂直滑动窗口），画布外按背景算。 */
private fun erodeBinary(
    foreground: BooleanArray,
    width: Int,
    height: Int,
    radius: Int
): BooleanArray {
    val window = radius * 2 + 1
    val horizontal = BooleanArray(width * height)
    for (y in 0 until height) {
        val row = y * width
        var sum = 0
        for (x in 0..min(radius, width - 1)) if (foreground[row + x]) sum++
        for (x in 0 until width) {
            horizontal[row + x] = sum >= window
            if (x - radius >= 0 && foreground[row + x - radius]) sum--
            if (x + radius + 1 < width && foreground[row + x + radius + 1]) sum++
        }
    }
    val out = BooleanArray(width * height)
    for (x in 0 until width) {
        var sum = 0
        for (y in 0..min(radius, height - 1)) if (horizontal[y * width + x]) sum++
        for (y in 0 until height) {
            out[y * width + x] = sum >= window
            if (y - radius >= 0 && horizontal[(y - radius) * width + x]) sum--
            if (y + radius + 1 < height && horizontal[(y + radius + 1) * width + x]) sum++
        }
    }
    return out
}

/**
 * 几何圆/椭圆硬裁（2026-12-28 同色碎渣与伸出勺柄）：与碗沿
 * 同色的灰渣、黑点、勺柄靠 RGB 色差永远切不干净，改用形状：
 * 先腐蚀剥掉细长勺柄与窄颈粘连的碎渣（只用于拟合，不动原图
 * 内部细节），对核心主体最大连通域做二阶矩椭圆拟合；门控
 * 全部满足（长短轴比 1.0..1.35、椭圆内前景填充率 >=80%、
 * 前景 >=78% 落在椭圆内、裁掉量 <=22%）才把椭圆外 alpha
 * 清零。非圆菜（烤虾串/生菜叶/杯饮）门控不过、原样返回，
 * 绝不硬切圆。无改动时返回入参本身，调用方据此记日志。
 */
fun geometricRoundCrop(
    alpha: IntArray,
    width: Int,
    height: Int,
    offlineStrict: Boolean = false
): IntArray {
    val total = width * height
    if (width <= 0 || height <= 0 || alpha.size < total) return alpha
    val foreground = BooleanArray(total) { alpha[it] > 128 }
    val foregroundCount = foreground.count { it }
    if (foregroundCount < total * 0.05f) return alpha
    val radius = (min(width, height) / 64).coerceIn(2, 6)
    val eroded = erodeBinary(foreground, width, height, radius)
    val erodedAlpha = IntArray(total) { if (eroded[it]) 255 else 0 }
    val labeling = connectedComponents(erodedAlpha, width, height, alphaThreshold = 128)
    val core = labeling.components.maxByOrNull { it.areaPx } ?: return alpha
    if (core.areaPx < foregroundCount * 0.35f) return alpha
    var sumX = 0L
    var sumY = 0L
    var sumX2 = 0L
    var sumY2 = 0L
    for (y in core.top until core.bottom) for (x in core.left until core.right) {
        if (labeling.label[y * width + x] != core.id) continue
        sumX += x
        sumY += y
        sumX2 += x.toLong() * x
        sumY2 += y.toLong() * y
    }
    val cx = sumX.toDouble() / core.areaPx
    val cy = sumY.toDouble() / core.areaPx
    val varX = sumX2.toDouble() / core.areaPx - cx * cx
    val varY = sumY2.toDouble() / core.areaPx - cy * cy
    if (varX <= 0.0 || varY <= 0.0) return alpha
    // 腐蚀把半轴各缩了 radius，拟合时加回；再放宽 1% 防啃碗沿
    val rx = (2.0 * kotlin.math.sqrt(varX) + radius) * 1.01
    val ry = (2.0 * kotlin.math.sqrt(varY) + radius) * 1.01
    if (max(rx, ry) / min(rx, ry) !in 1.0..1.35) return alpha
    // 离线 U2/洪泛路收紧（2026-12-29 砂锅虾粥真机）：深色砂锅
    // 被判背景时只剩粥面竖椭圆，几何硬裁会把它收成蛋形。
    // 俯拍圆碗/蒸笼应横宽或近圆；明显竖长椭圆不硬裁，交给
    // 离线质量门控决定降级拍立得。ML 路不传此开关，口径不变。
    if (offlineStrict && ry > rx * 1.08) return alpha
    fun q(x: Int, y: Int): Double {
        val dx = x - cx
        val dy = y - cy
        return dx * dx / (rx * rx) + dy * dy / (ry * ry)
    }
    var inside = 0
    var ellipsePixels = 0
    val boxX0 = max(0, (cx - rx).toInt() - 1)
    val boxX1 = min(width - 1, (cx + rx).toInt() + 1)
    val boxY0 = max(0, (cy - ry).toInt() - 1)
    val boxY1 = min(height - 1, (cy + ry).toInt() + 1)
    for (y in boxY0..boxY1) for (x in boxX0..boxX1) {
        if (q(x, y) <= 1.0) {
            ellipsePixels++
            if (foreground[y * width + x]) inside++
        }
    }
    if (ellipsePixels == 0) return alpha
    if (inside < ellipsePixels * 0.80f) return alpha
    if (inside < foregroundCount * 0.78f) return alpha
    val removed = foregroundCount - inside
    if (removed == 0 || removed > foregroundCount * 0.22f) return alpha
    val out = alpha.copyOf()
    for (y in 0 until height) for (x in 0 until width) {
        val i = y * width + x
        if (out[i] <= 0) continue
        val value = q(x, y)
        when {
            value > 1.0 -> out[i] = 0
            value > 0.98 && out[i] > 200 -> out[i] = 200
        }
    }
    return out
}

/**
 * 整图 mask 按 bbox 裁件时选主体连通域：以 bbox 中心为准，
 * 中心落在某块内就取那块，否则取质心离中心最近的显著块；
 * 再保留质心在 bbox 内且面积 >= 主块 25% 的真双拼/散块。
 * 邻菜被 bbox 竖切一半探进框内时，它既不含中心、质心也
 * 多半在框外，不会被选进来。选不出返回空集，调用方回退
 * 单件重抠。
 */
fun selectDishComponentIds(
    labeling: ComponentLabeling,
    centerX: Float,
    centerY: Float,
    boxLeft: Float,
    boxTop: Float,
    boxRight: Float,
    boxBottom: Float
): Set<Int> {
    if (labeling.components.isEmpty()) return emptySet()
    val largest = labeling.components.maxOf { it.areaPx }
    val significant = labeling.components.filter { it.areaPx >= largest * 0.02f }
    if (significant.isEmpty()) return emptySet()
    val primary = significant.firstOrNull { component ->
        centerX >= component.left && centerX < component.right &&
            centerY >= component.top && centerY < component.bottom
    } ?: significant.minByOrNull { component ->
        val dx = component.centroidX - centerX
        val dy = component.centroidY - centerY
        dx * dx + dy * dy
    } ?: return emptySet()
    val result = mutableSetOf(primary.id)
    for (component in significant) {
        if (component.id == primary.id) continue
        if (component.areaPx >= primary.areaPx * 0.25f &&
            component.centroidX in boxLeft..boxRight &&
            component.centroidY in boxTop..boxBottom
        ) {
            result += component.id
        }
    }
    return result
}
