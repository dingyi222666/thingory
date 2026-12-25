package com.thingory.core.network

import com.thingory.shared.repository.AppUpdateChecker
import com.thingory.shared.repository.AppUpdateInfo
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private const val GITHUB_LATEST_RELEASE_URL =
    "https://api.github.com/repos/dingyi222666/thingory/releases/latest"
private const val GITHUB_RELEASES_FALLBACK_URL =
    "https://github.com/dingyi222666/thingory/releases"
private const val GITHUB_API_ACCEPT = "application/vnd.github+json"
private const val GITHUB_API_VERSION = "2022-11-28"
private const val THINGORY_USER_AGENT = "Thingory-App"
private const val REQUEST_TIMEOUT_MS = 12_000L

/**
 * 通过 GitHub Releases API 查询最新版本与平台安装包资产。
 */
class GitHubReleaseUpdateChecker(
    private val httpClient: HttpClient,
) : AppUpdateChecker {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    override suspend fun fetchLatestRelease(): Result<AppUpdateInfo> = try {
        val response = httpClient.get(GITHUB_LATEST_RELEASE_URL) {
            timeout {
                connectTimeoutMillis = REQUEST_TIMEOUT_MS
                requestTimeoutMillis = REQUEST_TIMEOUT_MS
                socketTimeoutMillis = REQUEST_TIMEOUT_MS
            }
            header(HttpHeaders.Accept, GITHUB_API_ACCEPT)
            header(HttpHeaders.UserAgent, THINGORY_USER_AGENT)
            header("X-GitHub-Api-Version", GITHUB_API_VERSION)
        }

        if (!response.status.isSuccess()) {
            val errorMessage = when (response.status) {
                HttpStatusCode.NotFound -> "暂无已发布版本"
                HttpStatusCode.Forbidden,
                HttpStatusCode.TooManyRequests,
                -> "GitHub 请求受限，请稍后再试"
                else -> "检查更新失败（HTTP ${response.status.value}）"
            }
            Result.failure(IllegalStateException(errorMessage))
        } else {
            val rawBody = response.bodyAsText()
            val dto = json.decodeFromString<GitHubReleaseDto>(rawBody)
            val tagName = dto.tagName.trim()
            val versionName = stripVersionPrefix(tagName)
            if (tagName.isEmpty() || versionName.isEmpty()) {
                Result.failure(IllegalStateException("版本信息无效"))
            } else {
                val androidAsset = pickPlatformAsset(dto.assets, extension = ".apk")
                val iosAsset = pickPlatformAsset(dto.assets, extension = ".ipa")
                Result.success(
                    AppUpdateInfo(
                        tagName = tagName,
                        versionName = versionName,
                        releaseName = dto.name?.trim().orEmpty().ifEmpty { tagName },
                        releaseNotes = dto.body?.trim().orEmpty(),
                        releasePageUrl = dto.htmlUrl.trim().ifEmpty { GITHUB_RELEASES_FALLBACK_URL },
                        androidApkUrl = androidAsset?.browserDownloadUrl?.trim()?.takeIf { it.isNotEmpty() },
                        androidApkSizeBytes = androidAsset?.size?.takeIf { it > 0L },
                        iosIpaUrl = iosAsset?.browserDownloadUrl?.trim()?.takeIf { it.isNotEmpty() },
                        iosIpaSizeBytes = iosAsset?.size?.takeIf { it > 0L },
                        publishedAt = dto.publishedAt?.trim()?.takeIf { it.isNotEmpty() },
                    ),
                )
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        val message = e.message?.trim()?.takeIf { it.isNotEmpty() } ?: "网络请求失败"
        Result.failure(IllegalStateException(message, e))
    }

    private fun pickPlatformAsset(
        assets: List<GitHubReleaseAssetDto>,
        extension: String,
    ): GitHubReleaseAssetDto? {
        val candidates = assets.filter { asset ->
            asset.name.trim().lowercase().endsWith(extension) &&
                asset.browserDownloadUrl.trim().isNotEmpty()
        }
        if (candidates.isEmpty()) return null
        return candidates.firstOrNull { !it.name.lowercase().contains("debug") }
            ?: candidates.first()
    }

    private fun stripVersionPrefix(rawTag: String): String =
        rawTag.trim().removePrefix("v").removePrefix("V").trim()
}

@Serializable
private data class GitHubReleaseDto(
    @SerialName("tag_name")
    val tagName: String = "",
    val name: String? = null,
    val body: String? = null,
    @SerialName("html_url")
    val htmlUrl: String = "",
    @SerialName("published_at")
    val publishedAt: String? = null,
    val assets: List<GitHubReleaseAssetDto> = emptyList(),
)

@Serializable
private data class GitHubReleaseAssetDto(
    val name: String = "",
    @SerialName("browser_download_url")
    val browserDownloadUrl: String = "",
    val size: Long? = null,
)
