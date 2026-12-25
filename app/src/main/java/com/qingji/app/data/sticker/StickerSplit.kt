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
fun regionsCoincide(a: NormalizedRegion, b: NormalizedRegion): Boolean =
    abs(a.centerX - b.centerX) < 0.02f && abs(a.centerY - b.centerY) < 0.02f
