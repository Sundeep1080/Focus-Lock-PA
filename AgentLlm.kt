package com.focuslock.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * One call to Gemini per message, using function calling. The app runs the chosen functions itself,
 * so there is no second AI call (cheaper and faster). Uses your own key, or a proxy that holds the key.
 */
object AgentLlm {
    class Result(val text: String, val calls: List<Pair<String, JSONObject>>, val error: String?)

    private fun systemPrompt(): String {
        val now = ZonedDateTime.now()
        val f = DateTimeFormatter.ofPattern("EEEE, yyyy-MM-dd HH:mm", Locale.ENGLISH)
        return "You are the user's personal assistant, living inside their Android phone launcher. " +
            "Be brief and friendly. Reply in the language the user writes in (English, Hindi, Kannada or Marathi; Roman script is fine). " +
            "Right now it is " + now.format(f) + " (" + now.zone + "). " +
            "When the user wants something done on the phone, call the matching function. " +
            "Date and time arguments must be local time written as YYYY-MM-DDTHH:MM in 24-hour format. " +
            "If the user gives only a time, use the next time that occurs. If a date has no time, use 09:00. " +
            "If something needed is missing or unclear, ask one short question instead of calling a function. " +
            "Never invent contacts, phone numbers or amounts. Amounts are Indian rupees. " +
            "Birthdays and anniversaries are yearly reminders (repeat 1y); daily medicines are repeat 1d. " +
            "If no function fits, just answer in one or two sentences."
    }

    /** history holds alternating (user, model) text turns. */
    fun ask(c: Context, history: List<Pair<String, String>>, user: String): Result {
        val key = AgentPrefs.apiKey(c)
        val proxy = AgentPrefs.proxyUrl(c)
        if (key.isEmpty() && proxy.isEmpty()) return Result("", emptyList(), "no_key")
        val model = AgentPrefs.model(c)
        try {
            val body = JSONObject()
            body.put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt()))))
            val contents = JSONArray()
            for (h in history.takeLast(8)) {
                contents.put(JSONObject().put("role", h.first).put("parts", JSONArray().put(JSONObject().put("text", h.second))))
            }
            contents.put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", user))))
            body.put("contents", contents)
            body.put("tools", JSONArray().put(JSONObject().put("functionDeclarations", AgentTools.declarations(user))))

            val url = if (proxy.isNotEmpty()) "$proxy/gemini?model=$model"
            else "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.connectTimeout = 10000
            conn.readTimeout = 30000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            if (proxy.isNotEmpty()) conn.setRequestProperty("X-Install-Token", AgentPrefs.proxyToken(c))
            else conn.setRequestProperty("x-goog-api-key", key)
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val resp = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                var msg = resp.take(200)
                try {
                    msg = JSONObject(resp).getJSONObject("error").optString("message", msg)
                } catch (e: Exception) {
                }
                return Result("", emptyList(), "HTTP $code: $msg")
            }
            val parts = JSONObject(resp).getJSONArray("candidates").getJSONObject(0)
                .getJSONObject("content").optJSONArray("parts") ?: JSONArray()
            val sb = StringBuilder()
            val calls = ArrayList<Pair<String, JSONObject>>()
            for (i in 0 until parts.length()) {
                val p = parts.getJSONObject(i)
                if (p.has("functionCall")) {
                    val fc = p.getJSONObject("functionCall")
                    calls.add(Pair(fc.getString("name"), fc.optJSONObject("args") ?: JSONObject()))
                } else if (p.has("text") && !p.optBoolean("thought", false)) {
                    sb.append(p.getString("text"))
                }
            }
            return Result(sb.toString().trim(), calls, null)
        } catch (e: Exception) {
            return Result("", emptyList(), "network: " + (e.message ?: e.javaClass.simpleName))
        }
    }

    /** Asks Gemini to read a picture and answer in JSON. Returns (json text, error message). */
    fun vision(c: Context, prompt: String, b64: String): Pair<String?, String?> {
        val key = AgentPrefs.apiKey(c)
        val proxy = AgentPrefs.proxyUrl(c)
        if (key.isEmpty() && proxy.isEmpty()) return Pair(null, "add your Gemini key in settings first.")
        val model = AgentPrefs.model(c)
        try {
            val parts = JSONArray()
            parts.put(JSONObject().put("text", prompt))
            parts.put(JSONObject().put("inline_data", JSONObject().put("mime_type", "image/jpeg").put("data", b64)))
            val body = JSONObject()
            body.put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            body.put("generationConfig", JSONObject().put("responseMimeType", "application/json"))
            val url = if (proxy.isNotEmpty()) "$proxy/gemini?model=$model"
            else "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.connectTimeout = 10000
            conn.readTimeout = 45000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            if (proxy.isNotEmpty()) conn.setRequestProperty("X-Install-Token", AgentPrefs.proxyToken(c))
            else conn.setRequestProperty("x-goog-api-key", key)
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val resp = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) return Pair(null, "HTTP $code")
            val ps = JSONObject(resp).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")
            val sb = StringBuilder()
            for (i in 0 until ps.length()) sb.append(ps.getJSONObject(i).optString("text", ""))
            return Pair(sb.toString(), null)
        } catch (e: Exception) {
            return Pair(null, e.message ?: "network problem")
        }
    }
}
