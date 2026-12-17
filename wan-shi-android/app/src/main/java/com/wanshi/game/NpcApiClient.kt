package com.wanshi.game

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * P5.3 网络层与 Key 安全存储。
 *
 * - API Key 用 Android KeyStore 的 AES-GCM 密钥加密后存独立
 *   SharedPreferences（wanshi-api-secure），绝不进游戏存档、
 *   日志或仓库；界面可一键清除。
 * - 传输层是可替换接口 [NpcChatTransport]：默认直连玩家自备的
 *   OpenAI 兼容接口（Key 不上游戏服务器）；后端就绪后可换成
 *   经后端转发实现，规则层（NpcApi）不变。
 * - 超时 20 秒、响应长度上限、费用由玩家 API 账户承担
 *   （界面明示）。请求失败抛异常，调用方回退离线语料。
 */
interface NpcChatTransport {
    /** 返回模型原始文本；失败抛 Exception。 */
    fun chat(config: NpcApi.ApiConfig, apiKey: String, system: String, user: String): String
}

object OpenAiCompatibleTransport : NpcChatTransport {
    private const val TIMEOUT_MS = 20_000
    private const val MAX_RESPONSE_CHARS = 20_000

    override fun chat(
        config: NpcApi.ApiConfig, apiKey: String, system: String, user: String
    ): String {
        val base = config.baseUrl.trim().trimEnd('/')
        val url = URL(base + "/chat/completions")
        val connection = url.openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("Authorization", "Bearer " + apiKey)
            val body = buildString {
                append("{\"model\":").append(jsonString(config.model))
                append(",\"messages\":[{\"role\":\"system\",\"content\":")
                append(jsonString(system))
                append("},{\"role\":\"user\",\"content\":")
                append(jsonString(user))
                append("}],\"temperature\":0.8,\"max_tokens\":400}")
            }
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream
                else connection.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { reader ->
                val buffer = CharArray(4096)
                val out = StringBuilder()
                while (true) {
                    val read = reader.read(buffer)
                    if (read < 0) break
                    out.append(buffer, 0, read)
                    if (out.length > MAX_RESPONSE_CHARS) break
                }
                out.toString()
            } ?: ""
            if (code !in 200..299) {
                throw IllegalStateException("接口返回 HTTP " + code)
            }
            return extractContent(text)
                ?: throw IllegalStateException("接口响应无可用内容")
        } finally {
            connection.disconnect()
        }
    }

    private fun extractContent(json: String): String? {
        val marker = "\"content\""
        val index = json.indexOf(marker)
        if (index < 0) return null
        val colon = json.indexOf(':', index + marker.length)
        if (colon < 0) return null
        var i = colon + 1
        while (i < json.length && json[i].isWhitespace()) i++
        if (i >= json.length || json[i] != '"') return null
        i++
        val out = StringBuilder()
        while (i < json.length) {
            val c = json[i++]
            when (c) {
                '"' -> return out.toString()
                '\\' -> {
                    if (i >= json.length) break
                    when (val esc = json[i++]) {
                        '"' -> out.append('"')
                        '\\' -> out.append('\\')
                        '/' -> out.append('/')
                        'n' -> out.append('\n')
                        't' -> out.append('\t')
                        'r' -> out.append('\r')
                        'u' -> {
                            if (i + 4 <= json.length) {
                                json.substring(i, i + 4).toIntOrNull(16)
                                    ?.let { out.append(it.toChar()) }
                                i += 4
                            }
                        }
                        else -> out.append(esc)
                    }
                }
                else -> out.append(c)
            }
        }
        return null
    }

    private fun jsonString(value: String): String = buildString {
        append('"')
        for (c in value) {
            when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(c)
            }
        }
        append('"')
    }
}

/** API 配置与 Key 的本机安全存储（与游戏存档完全分离）。 */
object NpcApiSettings {
    private const val PREFS = "wanshi-api-secure"
    private const val KEY_ALIAS = "wanshi-npc-api-key"

    fun loadConfig(context: Context): NpcApi.ApiConfig {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return NpcApi.ApiConfig(
            baseUrl = prefs.getString("baseUrl", "") ?: "",
            model = prefs.getString("model", "") ?: "",
            hasKey = prefs.contains("apiKeyCipher")
        )
    }

    fun save(context: Context, baseUrl: String, model: String, apiKey: String) {
        val editor = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        editor.putString("baseUrl", baseUrl.trim())
        editor.putString("model", model.trim())
        if (apiKey.isNotBlank()) {
            val (iv, cipher) = encrypt(apiKey.trim())
            editor.putString("apiKeyIv", Base64.encodeToString(iv, Base64.NO_WRAP))
            editor.putString("apiKeyCipher", Base64.encodeToString(cipher, Base64.NO_WRAP))
        }
        editor.apply()
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }

    fun loadKey(context: Context): String? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ivText = prefs.getString("apiKeyIv", null) ?: return null
        val cipherText = prefs.getString("apiKeyCipher", null) ?: return null
        return try {
            decrypt(
                Base64.decode(ivText, Base64.NO_WRAP),
                Base64.decode(cipherText, Base64.NO_WRAP)
            )
        } catch (e: Exception) {
            null
        }
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)
            ?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore"
        )
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return generator.generateKey()
    }

    private fun encrypt(plain: String): Pair<ByteArray, ByteArray> {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        return cipher.iv to cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
    }

    private fun decrypt(iv: ByteArray, data: ByteArray): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(data), Charsets.UTF_8)
    }
}
