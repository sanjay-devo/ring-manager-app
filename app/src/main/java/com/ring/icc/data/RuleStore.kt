package com.ring.icc.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * A custom rule: a window that repeats every day in which the phone Rings, overriding the daily
 * Silent schedule (e.g. Lunch 1:40 pm to 2:10 pm). [startMinutes] may be after [endMinutes] for a
 * window that crosses midnight.
 */
data class SilentRule(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val startMinutes: Int,
    val endMinutes: Int,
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
                    val rule = SilentRule(
                        id = item.optString("id", UUID.randomUUID().toString()),
                        name = item.optString("name", "Custom rule"),
                        // Stored keys keep their pre-1.0.6 names so saved rules survive the upgrade;
                        // any old "days" value is ignored because every rule now repeats daily.
                        startMinutes = item.optInt("silent", 600).coerceIn(0, 1439),
                        endMinutes = item.optInt("ring", 645).coerceIn(0, 1439),
                        enabled = item.optBoolean("enabled", true),
                    )
                    if (rule.name.isNotBlank() && rule.startMinutes != rule.endMinutes) add(rule)
                }
            }
        }.getOrDefault(emptyList())
    }

    fun save(rules: List<SilentRule>) {
        val json = JSONArray()
        rules.forEach { rule ->
            json.put(JSONObject().put("id", rule.id).put("name", rule.name)
                .put("silent", rule.startMinutes).put("ring", rule.endMinutes)
                .put("enabled", rule.enabled))
        }
        prefs.edit().putString(KEY_RULES, json.toString()).apply()
    }

    companion object { private const val KEY_RULES = "rules_v1" }
}
