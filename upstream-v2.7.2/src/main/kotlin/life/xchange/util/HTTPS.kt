package life.xchange.util

import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.InputStream
import java.io.InputStreamReader
import java.net.URL
import javax.net.ssl.HttpsURLConnection

object HTTPS {
  val httpClient = OkHttpClient()
  val json = Json { ignoreUnknownKeys = true }

  fun openConnection(url: String, requestMethod: String = "GET", connectTimeout: Int = 5_000, readTimeout: Int = 5_000): HttpsURLConnection =
    (URL(url).openConnection() as HttpsURLConnection).also {
      it.requestMethod = requestMethod

      it.connectTimeout = connectTimeout
      it.readTimeout = readTimeout
    }

  inline fun <T> useConnectionInputStream(url: String, block: (InputStream) -> T): T = with(openConnection(url)) {
    try {
      inputStream.use(block)
    } finally {
      disconnect()
    }
  }

  fun getStringResponse(url: String) = useConnectionInputStream(url) {
    InputStreamReader(it).use(InputStreamReader::readText)
  }

  inline fun <reified T> getJsonResponse(url: String): T =
    json.decodeFromString<T>(getStringResponse(url))

  inline fun <reified T> getOkJsonResponse(url: String): T =
    json.decodeFromString<T>(httpClient.newCall(Request.Builder().url(url).build()).execute().use { response ->
      if (!response.isSuccessful) error("HTTP ${response.code} loading $url") else response.body?.string() ?: ""
    })
}