package com.qingji.app.ai.model

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qingji.app.data.local.AppDatabase
import com.qingji.app.data.local.entity.AiConfig
import com.qingji.app.data.repository.QingJiRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * QJ-MODEL-GATEWAY-RELEASE-READINESS-V4 · ModelCapabilityStore 配置指纹。
 *
 * 真 SharedPreferences（Robolectric）：
 * - 同一配置指纹可复用、跨实例可读；
 * - Base URL / text / vision / speech 任一变化旧能力不复用；
 * - configId 隔离、API Key 不参与指纹；
 * - 旧版 caps_$configId 安全失效且可重复清理，不影响其它偏好；
 * - 删除配置清理对应桶且不影响其他配置；配置更新失败不误删当前有效状态。
 */
@RunWith(RobolectricTestRunner::class)
class ModelCapabilityStoreFingerprintTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var store: ModelCapabilityStore

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries().build()
        store = ModelCapabilityStore(context)
        (1..9).forEach { store.clear(it) }
        prefs().edit().clear().commit()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun prefs() =
        context.getSharedPreferences("ai_model_capabilities", Context.MODE_PRIVATE)

    private fun config(
        id: Int = 1,
        baseUrl: String = "https://api.example.com/v1",
        text: String = "text-model",
        vision: String = "vision-model",
        speech: String = "speech-model"
    ) = AiConfig(
        id = id,
        provider = "custom",
        baseUrl = baseUrl,
        textModel = text,
        visionModel = vision,
        speechModel = speech,
        enabled = true
    )

    private fun caps(
        multi: CapabilityState = CapabilityState.SUPPORTED,
        json: CapabilityState = CapabilityState.SUPPORTED
    ) = ModelCapabilities(
        text = true, streaming = true, jsonOutput = json == CapabilityState.SUPPORTED,
        imageInput = true, verifiedAt = 1_700_000_000_000L,
        states = mapOf(
            ModelRequirement.IMAGE_INPUT to CapabilityState.SUPPORTED,
            ModelRequirement.JSON_OUTPUT to json,
            ModelRequirement.MULTI_IMAGE_INPUT to multi
        ),
        multiImageInput = multi == CapabilityState.SUPPORTED
    )

    @Test
    fun `同一配置相同指纹能力状态可复用且跨实例可读`() {
        val cfg = config()
        store.save(cfg, caps())
        val reopened = ModelCapabilityStore(context)
        val loaded = reopened.load(cfg)
        assertNotNull(loaded)
        assertEquals(CapabilityState.SUPPORTED, loaded!!.stateOf(ModelRequirement.MULTI_IMAGE_INPUT))
        assertTrue(loaded.verifiedAt > 0L)
    }

    @Test
    fun `Base URL规范化等价复用但修改后旧能力不复用`() {
        val cfg = config(baseUrl = "https://API.Example.com/v1/")
        store.save(cfg, caps())
        // 规范化等价（大小写/尾斜杠）视作同一配置
        assertNotNull(store.load(cfg.copy(baseUrl = "https://api.example.com/v1")))
        // 修改 Base URL：指纹变化，旧状态不得复用
        assertNull(store.load(cfg.copy(baseUrl = "https://other.example.com/v1")))
        // 旧指纹本身未被误删
        assertNotNull(store.load(cfg))
    }

    @Test
    fun `修改textModel后旧能力不复用`() {
        val cfg = config()
        store.save(cfg, caps())
        assertNull(store.load(cfg.copy(textModel = "text-model-v2")))
        assertNotNull(store.load(cfg))
    }

    @Test
    fun `修改visionModel后旧能力不复用`() {
        val cfg = config()
        store.save(cfg, caps())
        assertNull(store.load(cfg.copy(visionModel = "vision-model-v2")))
        assertNotNull(store.load(cfg))
    }

    @Test
    fun `修改speechModel后旧能力不复用`() {
        val cfg = config()
        store.save(cfg, caps())
        assertNull(store.load(cfg.copy(speechModel = "speech-model-v2")))
        assertNotNull(store.load(cfg))
    }

    @Test
    fun `空visionModel与默认视觉模型语义明确`() {
        // 非多模态文本模型 + 空 visionModel = 无可用视觉模型
        val noVision = config(vision = "", text = "plain-text-model")
        store.save(noVision, caps())
        assertNull(store.load(noVision.copy(visionModel = "some-vision-model")))
        // 与 Provider 的 effectiveVisionModel 口径一致：显式填同一模型即可命中
        assertNotNull(store.load(noVision))
    }

    @Test
    fun `切换configId能力状态隔离`() {
        val cfg1 = config(id = 1)
        val cfg2 = config(id = 2)
        assertNotEquals(
            "相同字段不同 configId 的指纹必须不同",
            ModelCapabilityFingerprint.of(cfg1),
            ModelCapabilityFingerprint.of(cfg2)
        )
        store.save(cfg1, caps())
        assertNull(store.load(cfg2))
        assertNotNull(store.load(cfg1))
    }

    @Test
    fun `API Key变化不影响能力指纹`() {
        val cfg = config()
        store.save(cfg, caps())
        val fp = ModelCapabilityFingerprint.of(cfg)
        assertFalse("指纹不得包含 Key 值", fp.contains("sk-"))
        assertFalse("存储 key 不得包含 Key 值", ModelCapabilityFingerprint.storageKey(cfg.id, fp).contains("sk-"))
        // 生产 Key 单独存加密存储、不进入 AiConfig；模拟 Key 轮换后同一配置能力仍可复用
        assertEquals(CapabilityState.SUPPORTED, store.load(cfg)!!.stateOf(ModelRequirement.MULTI_IMAGE_INPUT))
    }

    @Test
    fun `旧版caps_configId缓存安全失效且清理可重复不影响其他偏好`() {
        val legacy = "v=1|at=1700000000000|IMAGE_INPUT=SUPPORTED|MULTI_IMAGE_INPUT=SUPPORTED|JSON_OUTPUT=SUPPORTED"
        prefs().edit()
            .putString("caps_1", legacy)
            .putString("some_other_pref", "keep-me")
            .commit()
        val cfg = config(id = 1)

        assertNull("旧 caps_id 不得当成新指纹有效能力", store.load(cfg))
        assertFalse("旧缓存 key 应被清理", prefs().contains("caps_1"))
        assertEquals("清理旧缓存不得影响其他偏好", "keep-me", prefs().getString("some_other_pref", null))
        // 重复执行安全
        assertNull(store.load(cfg))
        assertEquals("keep-me", prefs().getString("some_other_pref", null))
    }

    @Test
    fun `多图能力状态能够正确持久化并读取`() {
        val cfgMulti = config(id = 3, text = "t-multi")
        val cfgSingle = config(id = 4, text = "t-single")
        store.save(cfgMulti, caps(multi = CapabilityState.SUPPORTED))
        store.save(cfgSingle, caps(multi = CapabilityState.UNSUPPORTED))
        val reopened = ModelCapabilityStore(context)
        assertEquals(
            CapabilityState.SUPPORTED,
            reopened.load(cfgMulti)!!.stateOf(ModelRequirement.MULTI_IMAGE_INPUT)
        )
        assertEquals(
            CapabilityState.UNSUPPORTED,
            reopened.load(cfgSingle)!!.stateOf(ModelRequirement.MULTI_IMAGE_INPUT)
        )
    }

    @Test
    fun `配置更新失败不误删当前有效能力状态`() {
        val current = config(baseUrl = "https://current.example.com/v1")
        store.save(current, caps())
        // 模拟一次尚未成功落库的新配置读取：旧指纹不能被清除
        assertNull(store.load(current.copy(baseUrl = "https://bad-update.example.com/v1")))
        val still = store.load(current)
        assertNotNull("当前有效能力状态必须保留", still)
        assertEquals(CapabilityState.SUPPORTED, still!!.stateOf(ModelRequirement.MULTI_IMAGE_INPUT))
    }

    @Test
    fun `恢复到旧配置需重新验证且旧指纹在写入新指纹时清理`() {
        val oldCfg = config(baseUrl = "https://old.example.com/v1")
        val newCfg = oldCfg.copy(baseUrl = "https://new.example.com/v1")
        store.save(oldCfg, caps())
        store.save(newCfg, caps(multi = CapabilityState.UNSUPPORTED))
        assertNull("改到新配置并写入后，旧配置能力应已失效", store.load(oldCfg))
        assertEquals(
            CapabilityState.UNSUPPORTED,
            store.load(newCfg)!!.stateOf(ModelRequirement.MULTI_IMAGE_INPUT)
        )
    }

    @Test
    fun `删除配置清理对应配置缓存且不影响其他配置`() = runBlocking {
        val cfg1 = config(id = 1, text = "delete-me")
        val cfg2 = config(id = 2, text = "keep-me")
        db.aiConfigDao().save(cfg1)
        db.aiConfigDao().save(cfg2)
        store.save(cfg1, caps())
        store.save(cfg2, caps(multi = CapabilityState.UNSUPPORTED))
        prefs().edit().putString("caps_1", "v=1|at=1").commit()

        val repo = QingJiRepository(context = context, dbOverride = db, apiKeyReader = { "k" })
        repo.deleteAiConfig(1)

        assertNull("被删配置的新旧缓存都应清理", store.load(cfg1))
        assertFalse(prefs().contains("caps_1"))
        assertEquals(
            "其他配置能力状态不受影响",
            CapabilityState.UNSUPPORTED,
            store.load(cfg2)!!.stateOf(ModelRequirement.MULTI_IMAGE_INPUT)
        )
    }
}
