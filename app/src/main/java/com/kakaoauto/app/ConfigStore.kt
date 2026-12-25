package com.kakaoauto.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class ScheduleItem(
    val id: String = UUID.randomUUID().toString().take(8),
    val time: String,
    val groups: List<String>,
    val enabled: Boolean = true,
    val oneShot: Boolean = true
)

data class AppConfig(
    val groups: List<String> = listOf(
        "AA", "BB", "CC", "DD", "EE", "FF", "GG", "HH", "II", "JJ",
        "KK", "LL", "MM", "NN", "OO", "PP", "QQ", "RR", "SS", "TT"
    ),
    val posts: List<String> = emptyList(),
    val imageUris: List<String> = emptyList(),
    val imageMode: String = "after_text", // after_text | before_text | only_image | random
    val postsPerGroup: Int = 1,
    val loopMinutes: Int = 10,
    val friendsX: Float = 13f,
    val friendsY: Float = 96f,
    val sendX: Float = 95f,
    val sendY: Float = 95f,
    val backX: Float = 8f,
    val backY: Float = 8f,
    val dndEnabled: Boolean = false,
    val schedules: List<ScheduleItem> = emptyList()
)

object ConfigStore {
    private const val PREF_NAME = "kakao_auto_prefs"
    private const val KEY_JSON = "config_json"

    fun load(context: Context): AppConfig {
        val raw = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_JSON, null) ?: return AppConfig()
        return try {
            val obj = JSONObject(raw)
            AppConfig(
                groups = obj.optJSONArray("groups")?.toStringList() ?: AppConfig().groups,
                posts = obj.optJSONArray("posts")?.toStringList() ?: emptyList(),
                imageUris = obj.optJSONArray("imageUris")?.toStringList() ?: emptyList(),
                imageMode = obj.optString("imageMode", "after_text"),
                postsPerGroup = obj.optInt("postsPerGroup", 1).coerceAtLeast(1),
                loopMinutes = obj.optInt("loopMinutes", 10).coerceAtLeast(1),
                friendsX = obj.optDouble("friendsX", 13.0).toFloat(),
                friendsY = obj.optDouble("friendsY", 96.0).toFloat(),
                sendX = obj.optDouble("sendX", 95.0).toFloat(),
                sendY = obj.optDouble("sendY", 95.0).toFloat(),
                backX = obj.optDouble("backX", 8.0).toFloat(),
                backY = obj.optDouble("backY", 8.0).toFloat(),
                dndEnabled = obj.optBoolean("dndEnabled", false),
                schedules = obj.optJSONArray("schedules")?.toScheduleList() ?: emptyList()
            )
        } catch (_: Exception) {
            AppConfig()
        }
    }

    fun save(context: Context, cfg: AppConfig) {
        val obj = JSONObject().apply {
            put("groups", JSONArray(cfg.groups))
            put("posts", JSONArray(cfg.posts))
            put("imageUris", JSONArray(cfg.imageUris))
            put("imageMode", cfg.imageMode)
            put("postsPerGroup", cfg.postsPerGroup)
            put("loopMinutes", cfg.loopMinutes)
            put("friendsX", cfg.friendsX.toDouble())
            put("friendsY", cfg.friendsY.toDouble())
            put("sendX", cfg.sendX.toDouble())
            put("sendY", cfg.sendY.toDouble())
            put("backX", cfg.backX.toDouble())
            put("backY", cfg.backY.toDouble())
            put("dndEnabled", cfg.dndEnabled)
            val sArr = JSONArray()
            cfg.schedules.forEach { s ->
                sArr.put(
                    JSONObject().apply {
                        put("id", s.id)
                        put("time", s.time)
                        put("groups", JSONArray(s.groups))
                        put("enabled", s.enabled)
                        put("oneShot", s.oneShot)
                    }
                )
            }
            put("schedules", sArr)
        }
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_JSON, obj.toString())
            .apply()
    }

    private fun JSONArray.toStringList(): List<String> {
        val out = mutableListOf<String>()
        for (i in 0 until length()) {
            val v = optString(i).trim()
            if (v.isNotEmpty()) out.add(v)
        }
        return out
    }

    private fun JSONArray.toScheduleList(): List<ScheduleItem> {
        val out = mutableListOf<ScheduleItem>()
        for (i in 0 until length()) {
            val o = optJSONObject(i) ?: continue
            out.add(
                ScheduleItem(
                    id = o.optString("id", UUID.randomUUID().toString().take(8)),
                    time = o.optString("time", "08:30"),
                    groups = o.optJSONArray("groups")?.toStringList() ?: emptyList(),
                    enabled = o.optBoolean("enabled", true),
                    oneShot = o.optBoolean("oneShot", true)
                )
            )
        }
        return out
    }
}
