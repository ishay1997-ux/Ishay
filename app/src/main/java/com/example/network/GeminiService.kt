package com.example.network

import com.example.data.Song
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.Body
import retrofit2.http.POST
import retrofit2.http.Query
import java.util.concurrent.TimeUnit
import com.example.BuildConfig

@JsonClass(generateAdapter = true)
data class GeminiRequest(
    val contents: List<Content>,
    val generationConfig: GenerationConfig? = null
)

@JsonClass(generateAdapter = true)
data class Content(
    val parts: List<Part>
)

@JsonClass(generateAdapter = true)
data class Part(
    val text: String
)

@JsonClass(generateAdapter = true)
data class GenerationConfig(
    val responseMimeType: String? = null,
    val temperature: Float? = null
)

@JsonClass(generateAdapter = true)
data class GeminiResponse(
    val candidates: List<Candidate>?
)

@JsonClass(generateAdapter = true)
data class Candidate(
    val content: Content?
)

@JsonClass(generateAdapter = true)
data class SongJson(
    val title: String,
    val artist: String,
    val lyrics: String,
    val bpm: Int,
    val cajonTips: String,
    val tags: String
)

interface GeminiApiService {
    @POST("v1beta/models/gemini-3.5-flash:generateContent")
    suspend fun generateContent(
        @Query("key") apiKey: String,
        @Body request: GeminiRequest
    ): GeminiResponse
}

object GeminiApiClient {
    private val moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val okHttpClient = OkHttpClient.Builder()
        .connectTimeout(60, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    private val retrofit = Retrofit.Builder()
        .baseUrl("https://generativelanguage.googleapis.com/")
        .client(okHttpClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()

    private val service = retrofit.create(GeminiApiService::class.java)

    suspend fun fetchSongFromAI(songTitle: String, artistName: String?): SongJson? {
        val apiKey = BuildConfig.GEMINI_API_KEY
        if (apiKey.isEmpty() || apiKey == "MY_GEMINI_API_KEY") {
            throw Exception("מפתח API של Gemini חסר. הגדר אותו בלוח הסודות (Secrets).")
        }

        val prompt = """
            מצא בבקשה את המילים, המקצב והמידע עבור השיר הבא: "$songTitle" מאת "${artistName ?: "כל אמן"}".
            ספק את התוצאה אך ורק כאובייקט JSON תקני עם השדות הבאים (ללא סימוני markdown חיצוניים, רק ה-JSON עצמו):
            {
              "title": "שם השיר",
              "artist": "שם האמן",
              "lyrics": "המילים השלמות של השיר, מעוצבות יפה עם כותרות בתוך סוגריים מרובעים כגון [Intro], [Verse 1], [Chorus], [Verse 2], [סולו] וכו'",
              "bpm": 90,
              "cajonTips": "פירוט מקצועי, מעמיק וספציפי בעברית עבור נגן קחון שגם שר את השיר הזה בו-זמנית. חלק את הטיפים לפי סעיפים לכל מקטע בשיר (הקדמה, בתים, פזמון) והסבר בדיוק היכן לנגן מכת בס (Bass) נמוכה ועמוקה במרכז, היכן לנגן מכת סנר קחון (Snare/Slap) גבוהה וחדה, היכן להשתמש במכות חישוק (Rim shots) או מכות רפאים חלשות (Ghost Notes) כדי לשמור קצב.",
              "tags": "תגי עידן וסגנון קצרים מופרדים בפסיקים, כגון: '90s, English' או 'Israeli, 70s' או '60s, Rock'"
            }
            הקפד שהטיפים לנגינת הקחון (cajonTips) ייכתבו בעברית רהוטה ומקצועית בלבד!
        """.trimIndent()

        val requestBody = GeminiRequest(
            contents = listOf(Content(parts = listOf(Part(text = prompt)))),
            generationConfig = GenerationConfig(
                responseMimeType = "application/json",
                temperature = 0.2f
            )
        )

        val response = service.generateContent(apiKey, requestBody)
        val textValue = response.candidates?.firstOrNull()?.content?.parts?.firstOrNull()?.text
            ?: throw Exception("לא התקבלה תשובה מ-Gemini API")

        // Clean any potential ```json starting mark or similar
        val cleanJson = textValue.trim()
            .removePrefix("```json")
            .removeSuffix("```")
            .trim()

        return try {
            val adapter = moshi.adapter(SongJson::class.java)
            adapter.fromJson(cleanJson)
        } catch (e: Exception) {
            throw Exception("שגיאה בפענוח נתוני השיר מה-AI: ${e.localizedMessage}")
        }
    }
}
