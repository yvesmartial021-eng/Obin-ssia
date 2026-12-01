package com.example.obinssia.data.remote

import android.util.Log
import com.example.BuildConfig
import com.example.obinssia.data.model.AiMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/**
 * Client Gemini d'OBIN'SS IA.
 *
 * La clé est fournie par la configuration de build (jamais écrite en dur
 * dans le dépôt). Pour une diffusion publique, elle doit être déplacée derrière
 * un service serveur authentifié : une clé intégrée à un APK peut être extraite.
 */
class GeminiApiClient {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(100, TimeUnit.SECONDS)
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
            return@withContext "Le service IA d'OBIN’SS IA n'est pas encore configuré. La clé Gemini doit être ajoutée de manière sécurisée à l'environnement de compilation."
        }

        try {
            callGeminiApi(
                apiKey = apiKey,
                prompt = prompt,
                mode = mode,
                history = conversationHistory,
                documentContext = attachedDocumentContext
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: UnknownHostException) {
            Log.w(TAG, "Gemini indisponible : réseau ou DNS inaccessible.")
            "Je n'arrive pas à joindre le service IA. Vérifiez votre connexion Internet puis réessayez."
        } catch (e: SocketTimeoutException) {
            Log.w(TAG, "Délai d'attente Gemini dépassé.")
            "La réponse prend trop de temps. Réessayez dans quelques instants."
        } catch (e: Exception) {
            Log.e(TAG, "Échec de la requête Gemini (${e.javaClass.simpleName}).")
            "Le service IA a rencontré un problème. Vérifiez la configuration Gemini ou réessayez plus tard."
        }
    }

    private fun callGeminiApi(
        apiKey: String,
        prompt: String,
        mode: AiMode,
        history: List<Pair<String, String>>,
        documentContext: String?
    ): String {
        val modeInstruction = when (mode) {
            AiMode.RAPIDE -> "Mode RAPIDE : réponds de façon concise, directe et factuelle."
            AiMode.EXPERT -> "Mode EXPERT : fournis une analyse approfondie, structurée, rigoureuse et professionnelle."
            AiMode.ETUDE -> "Mode ÉTUDE : enseigne progressivement, avec exemples, analogies, points clés et une question de vérification."
            AiMode.CODE -> "Mode CODE : propose du code correct, maintenable, sécurisé et expliqué. Signale les hypothèses et les limites."
            AiMode.CREATEUR -> "Mode CRÉATEUR : produis des contenus originaux, engageants et adaptés au public et au canal visés."
            AiMode.BUSINESS -> "Mode BUSINESS : raisonne comme un consultant en stratégie, vente et entrepreneuriat, avec des actions concrètes et des indicateurs."
        }

        val systemInstructionText = """
            Tu es OBIN’SS IA, un assistant d'intelligence artificielle personnel polyvalent, fiable et utile.
            Tu aides l'utilisateur à réfléchir, apprendre, écrire, créer, organiser son quotidien, résoudre des problèmes et développer ses projets.
            Réponds en français par défaut, sauf si l'utilisateur demande une autre langue.
            Sois clair, honnête et précis. N'invente jamais une recherche, une action, une donnée ou une capacité.
            Distingue les faits, les hypothèses et les recommandations. Si une information manque ou est incertaine, dis-le simplement.
            Respecte le contexte de la conversation sans prétendre disposer d'une mémoire permanente qui n'a pas été fournie.
            ${modeInstruction}
            L'application est OBIN’SS IA. Sa devise est : Votre intelligence. Votre assistant. Votre avenir.
        """.trimIndent()

        val requestJson = JSONObject().apply {
            put("systemInstruction", JSONObject().apply {
                put("parts", JSONArray().put(JSONObject().put("text", systemInstructionText)))
            })

            val contents = JSONArray()
            history.takeLast(12).forEach { (role, messageText) ->
                if (messageText.isNotBlank()) {
                    contents.put(JSONObject().apply {
                        put("role", if (role.equals("assistant", ignoreCase = true) || role.equals("model", ignoreCase = true)) "model" else "user")
                        put("parts", JSONArray().put(JSONObject().put("text", messageText)))
                    })
                }
            }

            val finalPrompt = if (!documentContext.isNullOrBlank()) {
                "CONTEXTE DU DOCUMENT JOINT :\n${documentContext}\n\nDEMANDE DE L'UTILISATEUR :\n${prompt}"
            } else {
                prompt
            }
            contents.put(JSONObject().apply {
                put("role", "user")
                put("parts", JSONArray().put(JSONObject().put("text", finalPrompt)))
            })
            put("contents", contents)

            put("generationConfig", JSONObject().apply {
                put("temperature", if (mode == AiMode.RAPIDE || mode == AiMode.CODE) 0.3 else 0.65)
                put("maxOutputTokens", 4096)
                put("candidateCount", 1)
            })
        }

        val request = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/${MODEL_ID}:generateContent")
            .header("x-goog-api-key", apiKey)
            .header("Accept", "application/json")
            .post(requestJson.toString().toRequestBody(jsonMediaType))
            .build()

        return client.newCall(request).execute().use { response ->
            val responseBody = response.body?.string().orEmpty()

            if (!response.isSuccessful) {
                val providerMessage = runCatching {
                    JSONObject(responseBody).optJSONObject("error")?.optString("message")
                }.getOrNull().orEmpty()
                val safeMessage = providerMessage.take(240)
                throw IOException(
                    if (safeMessage.isNotBlank()) "Gemini HTTP ${response.code}: $safeMessage"
                    else "Gemini HTTP ${response.code}"
                )
            }

            val responseJson = JSONObject(responseBody)
            val candidates = responseJson.optJSONArray("candidates")
            val firstCandidate = candidates?.optJSONObject(0)
            val parts = firstCandidate?.optJSONObject("content")?.optJSONArray("parts")
            val generatedText = buildString {
                if (parts != null) {
                    for (index in 0 until parts.length()) {
                        val partText = parts.optJSONObject(index)?.optString("text").orEmpty()
                        if (partText.isNotBlank()) {
                            if (isNotEmpty()) append("\n")
                            append(partText)
                        }
                    }
                }
            }.trim()

            if (generatedText.isNotBlank()) {
                generatedText
            } else {
                val blockReason = responseJson.optJSONObject("promptFeedback")?.optString("blockReason").orEmpty()
                if (blockReason.isNotBlank()) {
                    "Je ne peux pas traiter cette demande telle quelle (motif : $blockReason). Reformulez-la et réessayez."
                } else {
                    "OBIN’SS IA n'a pas reçu de réponse exploitable. Veuillez réessayer."
                }
            }
        }
    }

    private companion object {
        const val TAG = "GeminiApiClient"
        const val MODEL_ID = "gemini-3.8-flash"
    }
}
