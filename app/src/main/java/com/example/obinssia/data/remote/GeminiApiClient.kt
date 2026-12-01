package com.example.obinssia.data.remote

import android.util.Log
import com.example.BuildConfig
import com.example.obinssia.data.model.AiMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class GeminiApiClient {
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun generateResponse(
        prompt: String,
        mode: AiMode,
        conversationHistory: List<Pair<String, String>> = emptyList(),
        attachedDocumentContext: String? = null
    ): String = withContext(Dispatchers.IO) {
        val apiKey = BuildConfig.GEMINI_API_KEY.trim()

        if (apiKey.isBlank() || apiKey == "MY_GEMINI_API_KEY" || apiKey == "null") {
            return@withContext "⚙️ **Configuration IA requise**\n\nOBIN’SS IA est installé, mais la connexion à Gemini n'est pas encore configurée. Ajoutez une clé Gemini valide dans le secret GEMINI_API_KEY du processus de compilation, puis générez une nouvelle version de l'application."
        }

        try {
            callGeminiApi(apiKey, prompt, mode, conversationHistory, attachedDocumentContext)
        } catch (e: GeminiApiException) {
            Log.w("GeminiApiClient", "Gemini API returned HTTP ${e.statusCode}")
            when (e.statusCode) {
                400 -> "La requête envoyée à Gemini n'a pas été acceptée. Reformulez votre demande ou réduisez la taille du document joint."
                401, 403 -> "La connexion à Gemini est refusée. Vérifiez la clé API et les autorisations du projet Google AI Studio."
                429 -> "La limite d'utilisation de Gemini est atteinte. Patientez quelques instants avant de réessayer."
                in 500..599 -> "Le service Gemini rencontre actuellement une difficulté. Réessayez dans quelques instants."
                else -> "La réponse de Gemini n'a pas pu être obtenue (erreur HTTP ${e.statusCode})."
            }
        } catch (e: Exception) {
            Log.e("GeminiApiClient", "Gemini request failed: ${e.javaClass.simpleName}")
            "La connexion à Gemini n'a pas abouti. Vérifiez votre accès Internet, puis réessayez."
        }
    }

    private fun callGeminiApi(
        apiKey: String,
        prompt: String,
        mode: AiMode,
        history: List<Pair<String, String>>,
        documentContext: String?
    ): String {
        val url = "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash:generateContent"

        val systemInstructionText = when (mode) {
            AiMode.RAPIDE -> "Tu es OBIN’SS IA en mode ⚡ RAPIDE. Réponds de manière concise, directe et factuelle, sans fioritures."
            AiMode.EXPERT -> "Tu es OBIN’SS IA en mode 🧠 EXPERT. Fournis des analyses approfondies, exhaustives, rigoureuses et professionnelles avec une grande finesse de raisonnement."
            AiMode.ETUDE -> "Tu es OBIN’SS IA en mode 📚 ÉTUDE. Explique les concepts de façon progressive et pédagogique. Utilise des analogies claires, des résumés en points clés et termine par une courte question de compréhension."
            AiMode.CODE -> "Tu es OBIN’SS IA en mode 💻 CODE. Tu es un architecte logiciel de premier rang. Rédige du code propre, robuste et bien commenté avec coloration Markdown. Explique la complexité temporelle/spatiale et les bonnes pratiques."
            AiMode.CREATEUR -> "Tu es OBIN’SS IA en mode ✍️ CRÉATEUR. Adopte un style captivant, percutant, avec du storytelling, des hooks puissants et une tonalité adaptée aux créateurs de contenu et aux médias sociaux."
            AiMode.BUSINESS -> "Tu es OBIN’SS IA en mode 💼 BUSINESS. Tu es un consultant en stratégie et entrepreneuriat. Adopte une vision ROIste, analyse les marchés (PME, Afrique, international), utilise des matrices (SWOT, 4P) et propose des plans d'action concrets."
        }

        val requestJson = JSONObject()
        val sysInst = JSONObject().apply {
            put("parts", JSONArray().put(JSONObject().put(
                "text",
                "$systemInstructionText L'utilisateur utilise l'application OBIN’SS IA (Votre intelligence. Votre assistant. Votre avenir). Réponds en français sauf demande contraire."
            )))
        }
        requestJson.put("systemInstruction", sysInst)

        val contentsArray = JSONArray()
        history.takeLast(8).forEach { (role, text) ->
            contentsArray.put(JSONObject().apply {
                put("role", if (role == "assistant") "model" else "user")
                put("parts", JSONArray().put(JSONObject().put("text", text)))
            })
        }

        val finalPrompt = if (!documentContext.isNullOrBlank()) {
            "[DOCUMENT JOINT]\n$documentContext\n\nQUESTION DE L'UTILISATEUR\n$prompt"
        } else {
            prompt
        }
        contentsArray.put(JSONObject().apply {
            put("role", "user")
            put("parts", JSONArray().put(JSONObject().put("text", finalPrompt)))
        })
        requestJson.put("contents", contentsArray)

        requestJson.put("generationConfig", JSONObject().apply {
            put("temperature", if (mode == AiMode.RAPIDE || mode == AiMode.CODE) 0.3 else 0.7)
            put("maxOutputTokens", 4096)
        })

        val request = Request.Builder()
            .url(url)
            .header("x-goog-api-key", apiKey)
            .header("Content-Type", "application/json")
            .post(requestJson.toString().toRequestBody(jsonMediaType))
            .build()

        return client.newCall(request).execute().use { response ->
            val responseBody = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw GeminiApiException(response.code)
            }

            val responseJson = JSONObject(responseBody)
            val candidates = responseJson.optJSONArray("candidates")
            val candidate = candidates?.optJSONObject(0)
                ?: return@use "Gemini n'a pas retourné de réponse exploitable. Vérifiez la demande et réessayez."

            val content = candidate.optJSONObject("content")
            val parts = content?.optJSONArray("parts")
            val answer = if (parts == null) "" else buildString {
                for (index in 0 until parts.length()) {
                    val partText = parts.optJSONObject(index)?.optString("text").orEmpty()
                    if (partText.isNotBlank()) {
                        if (isNotEmpty()) append("\n")
                        append(partText)
                    }
                }
            }

            if (answer.isNotBlank()) return@use answer
            val finishReason = candidate.optString("finishReason")
            if (finishReason == "SAFETY") {
                return@use "Je ne peux pas fournir cette réponse, car la demande a été bloquée par les règles de sécurité de Gemini."
            }
            "Gemini n'a pas généré de texte pour cette demande. Reformulez-la et réessayez."
        }
    }

    private class GeminiApiException(val statusCode: Int) : Exception()
}
