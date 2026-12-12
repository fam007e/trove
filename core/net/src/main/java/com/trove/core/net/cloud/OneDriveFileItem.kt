package com.trove.core.net.cloud

import com.trove.core.fs.FileItem
import com.trove.core.fs.PosixPermissions
import com.trove.core.fs.Result
import com.trove.core.fs.copyThroughStreams
import com.trove.core.fs.moveThroughStreams
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.utils.io.jvm.javaio.toInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream

/**
 * Microsoft OneDrive file/folder backed by Microsoft Graph API v1.0.
 * Uses OAuth 2.0 PKCE authentication.
 */
class OneDriveFileItem(
    private val tokenEngine: OAuthTokenEngine,
    val itemId: String,
    override val name: String,
    override val path: String,
    override val size: Long,
    override val lastModified: Long,
    override val isDirectory: Boolean,
    override val mimeType: String = if (isDirectory) "inode/directory" else "application/octet-stream"
) : FileItem {

    companion object {
        /** Graph simple upload (PUT .../content) is limited to 250 MB. */
        private const val MAX_SIMPLE_UPLOAD = 250L * 1024 * 1024

        private const val GRAPH_BASE = "https://graph.microsoft.com/v1.0/me/drive"

        fun root(tokenEngine: OAuthTokenEngine): OneDriveFileItem {
            return OneDriveFileItem(
                tokenEngine = tokenEngine,
                itemId = "root",
                name = "OneDrive",
                path = "/",
                size = 0,
                lastModified = System.currentTimeMillis(),
                isDirectory = true,
                mimeType = "inode/directory"
            )
        }
    }

    private val httpClient get() = CloudHttp.client

    override val permissions: PosixPermissions =
        if (isDirectory) PosixPermissions.DIRECTORY_DEFAULT else PosixPermissions.DEFAULT

    private suspend fun authHeader(): String {
        val token = tokenEngine.getValidAccessToken()
            ?: throw OAuthException("Not authenticated to OneDrive")
        return "Bearer $token"
    }

    override suspend fun listFiles(): Result<List<FileItem>> = withContext(Dispatchers.IO) {
        try {
            val items = mutableListOf<FileItem>()
            var nextUrl: String? = "$GRAPH_BASE/items/$itemId/children?\$top=100"

            while (nextUrl != null) {
                val response = httpClient.get(nextUrl) {
                    header("Authorization", authHeader())
                }
                val json = JSONObject(response.bodyAsText())
                val value = json.optJSONArray("value") ?: JSONArray()
                for (i in 0 until value.length()) {
                    val entry = value.getJSONObject(i)
                    items.add(fromJson(entry))
                }
                nextUrl = if (json.has("@odata.nextLink")) json.getString("@odata.nextLink") else null
            }

            Result.Success(items)
        } catch (e: Exception) {
            Result.Failure(e)
        }
    }

    override suspend fun openInputStream(): Result<InputStream> = withContext(Dispatchers.IO) {
        try {
            if (isDirectory) {
                return@withContext Result.Failure(IllegalStateException("Cannot read a directory"))
            }

            val response = httpClient.get("$GRAPH_BASE/items/$itemId/content") {
                header("Authorization", authHeader())
            }
            Result.Success(response.bodyAsChannel().toInputStream())
        } catch (e: Exception) {
            Result.Failure(e)
        }
    }

    override suspend fun openOutputStream(append: Boolean): Result<OutputStream> {
        if (isDirectory) return Result.Failure(UnsupportedOperationException("$name is a folder"))
        if (append) return Result.Failure(UnsupportedOperationException("OneDrive cannot append to a file"))
        val id = itemId
        return Result.Success(
            BufferedUploadStream(MAX_SIMPLE_UPLOAD, "OneDrive") { file -> uploadContent(id, file) }
        )
    }

    /** Replaces the contents of an existing item (the empty placeholder made by createFile). */
    private suspend fun uploadContent(id: String, file: java.io.File) = withContext(Dispatchers.IO) {
        httpClient.put("$GRAPH_BASE/items/$id/content") {
            header("Authorization", authHeader())
            setBody(fileBody(file))
        }
        Unit
    }

    override suspend fun createFile(name: String): Result<FileItem> = withContext(Dispatchers.IO) {
        try {
            // URLEncoder is for forms: it writes a space as "+", which in a URL path is a literal
            // plus sign, so "my file.txt" used to be created as "my+file.txt".
            val encodedName = java.net.URLEncoder.encode(name, "UTF-8").replace("+", "%20")
            // PUT replaces an existing item by default; fail instead of overwriting.
            val response = httpClient.put("$GRAPH_BASE/items/$itemId:/$encodedName:/content?@microsoft.graph.conflictBehavior=fail") {
                header("Authorization", authHeader())
                contentType(ContentType.Application.OctetStream)
                setBody(ByteArray(0))
            }
            val json = JSONObject(response.bodyAsText())
            Result.Success(fromJson(json))
        } catch (e: Exception) {
            Result.Failure(e)
        }
    }

    override suspend fun createDirectory(name: String): Result<FileItem> = withContext(Dispatchers.IO) {
        try {
            val body = JSONObject().apply {
                put("name", name)
                put("folder", JSONObject())
                put("@microsoft.graph.conflictBehavior", "rename")
            }

            val response = httpClient.post("$GRAPH_BASE/items/$itemId/children") {
                header("Authorization", authHeader())
                contentType(ContentType.Application.Json)
                setBody(body.toString())
            }
            val json = JSONObject(response.bodyAsText())
            Result.Success(fromJson(json))
        } catch (e: Exception) {
            Result.Failure(e)
        }
    }

    override suspend fun delete(): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            httpClient.delete("$GRAPH_BASE/items/$itemId") {
                header("Authorization", authHeader())
            }
            Result.Success(Unit)
        } catch (e: Exception) {
            Result.Failure(e)
        }
    }

    override suspend fun rename(newName: String): Result<FileItem> = withContext(Dispatchers.IO) {
        try {
            val body = JSONObject().apply { put("name", newName) }
            val response = httpClient.patch("$GRAPH_BASE/items/$itemId") {
                header("Authorization", authHeader())
                contentType(ContentType.Application.Json)
                setBody(body.toString())
            }
            val json = JSONObject(response.bodyAsText())
            Result.Success(fromJson(json))
        } catch (e: Exception) {
            Result.Failure(e)
        }
    }

    override suspend fun copyTo(dest: FileItem): Result<FileItem> = withContext(Dispatchers.IO) {
        try {
            if (dest !is OneDriveFileItem) {
                return@withContext copyThroughStreams(dest)
            }

            val body = JSONObject().apply {
                put("parentReference", JSONObject().apply { put("id", dest.itemId) })
                put("name", name)
            }
            val response = httpClient.post("$GRAPH_BASE/items/$itemId/copy") {
                header("Authorization", authHeader())
                contentType(ContentType.Application.Json)
                setBody(body.toString())
            }
            if (response.status.value in 200..299) {
                // Returns 202 Accepted with monitor URL in async copy; construct target placeholder
                Result.Success(
                    OneDriveFileItem(
                        tokenEngine = tokenEngine,
                        itemId = itemId,
                        name = name,
                        path = "${dest.path}/$name",
                        size = size,
                        lastModified = System.currentTimeMillis(),
                        isDirectory = isDirectory
                    )
                )
            } else {
                Result.Failure(Exception("Copy failed with HTTP ${response.status.value}"))
            }
        } catch (e: Exception) {
            Result.Failure(e)
        }
    }

    override suspend fun moveTo(destDir: FileItem, newName: String): Result<FileItem> = withContext(Dispatchers.IO) {
        try {
            if (destDir !is OneDriveFileItem) {
                return@withContext moveThroughStreams(destDir, newName)
            }

            val body = JSONObject().apply {
                put("parentReference", JSONObject().apply { put("id", destDir.itemId) })
                put("name", newName)
            }
            val response = httpClient.patch("$GRAPH_BASE/items/$itemId") {
                header("Authorization", authHeader())
                contentType(ContentType.Application.Json)
                setBody(body.toString())
            }
            val json = JSONObject(response.bodyAsText())
            Result.Success(fromJson(json))
        } catch (e: Exception) {
            Result.Failure(e)
        }
    }

    override suspend fun findChild(name: String): Result<FileItem> = withContext(Dispatchers.IO) {
        try {
            val encoded = java.net.URLEncoder.encode(name, "UTF-8")
            val response = httpClient.get("$GRAPH_BASE/items/$itemId:/$encoded") {
                header("Authorization", authHeader())
            }
            val json = JSONObject(response.bodyAsText())
            Result.Success(fromJson(json))
        } catch (e: Exception) {
            Result.Failure(e)
        }
    }

    override suspend fun getParent(): Result<FileItem?> {
        return Result.Success(null)
    }

    override suspend fun exists(): Boolean {
        return try {
            val response = httpClient.get("$GRAPH_BASE/items/$itemId?\$select=id") {
                header("Authorization", authHeader())
            }
            response.status.value in 200..299
        } catch (_: Exception) {
            false
        }
    }

    private fun fromJson(json: JSONObject): OneDriveFileItem {
        val id = json.getString("id")
        val itemName = json.getString("name")
        val isDir = json.has("folder")
        val itemSize = json.optLong("size", 0L)
        val modifiedStr = json.optString("lastModifiedDateTime", "")
        val modified = try {
            java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US)
                .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
                .parse(modifiedStr)?.time ?: 0L
        } catch (_: Exception) { 0L }

        val mime = if (isDir) "inode/directory" else json.optJSONObject("file")?.optString("mimeType", "application/octet-stream") ?: "application/octet-stream"

        return OneDriveFileItem(
            tokenEngine = tokenEngine,
            itemId = id,
            name = itemName,
            path = "$path$itemName${if (isDir) "/" else ""}",
            size = itemSize,
            lastModified = modified,
            isDirectory = isDir,
            mimeType = mime
        )
    }
}
