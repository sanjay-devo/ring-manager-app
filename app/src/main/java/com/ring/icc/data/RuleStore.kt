package com.ring.icc.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** A recurring daily silent window. Days use java.util.Calendar values (Sunday=1 ... Saturday=7). */
data class SilentRule(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val silentMinutes: Int,
    val ringMinutes: Int,
    val days: Set<Int> = (1..7).toSet(),
    val enabled: Boolean = true,
)

class RuleStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("silent_rules", Context.MODE_PRIVATE)

    fun all(): List<SilentRule> {
        val raw = prefs.getString(KEY_RULES, null) ?: return emptyList()
        return runCatching {
            val json = JSONArray(raw)
            buildList {
                for (i in 0 until json.length()) {
                    val item = json.getJSONObject(i)
                    val daysJson = item.optJSONArray("days") ?: JSONArray()
                    val days = buildSet { for (j in 0 until daysJson.length()) add(daysJson.getInt(j)) }
                    val rule = SilentRule(
                        id = item.optString("id", UUID.randomUUID().toString()),
                        name = item.optString("name", "Custom rule"),
                        silentMinutes = item.optInt("silent", 600).coerceIn(0, 1439),
                        ringMinutes = item.optInt("ring", 645).coerceIn(0, 1439),
                        days = days.filter { it in 1..7 }.toSet(),
                        enabled = item.optBoolean("enabled", true),
                    )
                    if (rule.name.isNotBlank() && rule.days.isNotEmpty() && rule.silentMinutes != rule.ringMinutes) add(rule)
                }
            }
        }.getOrDefault(emptyList())
    }

    fun save(rules: List<SilentRule>) {
        val json = JSONArray()
        rules.forEach { rule ->
            val days = JSONArray()
            rule.days.sorted().forEach(days::put)
            json.put(JSONObject().put("id", rule.id).put("name", rule.name)
                .put("silent", rule.silentMinutes).put("ring", rule.ringMinutes)
                .put("days", days).put("enabled", rule.enabled))
        }
        prefs.edit().putString(KEY_RULES, json.toString()).apply()
    }

    companion object { private const val KEY_RULES = "rules_v1" }
}
