package com.example.data.sync

import android.util.Log
import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

enum class OperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write"),
}

fun handleFirestoreError(exception: Throwable, operationType: OperationType, path: String?): String {
    val causes = generateSequence(exception) { it.cause }
    val rootError = causes.firstOrNull { it is FirebaseFirestoreException }
        ?: causes.firstOrNull { it !is CancellationException }
        ?: exception

    val auth = FirebaseAuth.getInstance()
    val currentUser = auth.currentUser

    val providerInfoList = currentUser?.providerData?.map { provider ->
        JSONObject().apply {
            put("providerId", provider.providerId)
            put("email", provider.email)
        }
    } ?: emptyList()

    val authInfoJson = JSONObject().apply {
        put("userId", currentUser?.uid)
        put("email", currentUser?.email)
        put("emailVerified", currentUser?.isEmailVerified)
        put("tenantId", currentUser?.tenantId)
        put("providerInfo", JSONArray(providerInfoList))
    }

    val errorInfoJson = JSONObject().apply {
        put("error", rootError.message ?: rootError.toString())
        put("operationType", operationType.value)
        put("path", path)
        put("authInfo", authInfoJson)
    }

    val jsonString = errorInfoJson.toString()
    Log.e("FirestoreError", "Firestore Error: $jsonString")
    return jsonString
}

fun firestoreSafeKey(prefix: String, raw: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
    val hex = digest.take(20).joinToString("") { "%02x".format(it) }
    return "${prefix}_$hex"
}

@Keep
@IgnoreExtraProperties
data class SyncedTrackDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val uriKey: String = "",
    val trackId: Long = 0L,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val albumArtUrl: String? = null,
    val mimeType: String = "audio/*",
    val formatLabel: String = "AAC",
    val sampleRateHz: Long = 44100L,
    val bitDepth: Long = 16L,
    val bitrateKbps: Long = 320L,
    val channels: Long = 2L,
    val durationMs: Long = 0L,
    val fileSizeBytes: Long = 0L,
    val sourceType: String = "STREAM",
    val streamSourceLabel: String? = null,
    val liked: Boolean = false,
    val downloaded: Boolean = false,
    val uploaded: Boolean = false,
    val remoteStream: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class SyncedAlbumDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val artist: String = "",
    val artUrl: String? = null,
    val trackCount: Long = 0L,
    val totalDurationMs: Long = 0L,
    val hiRes: Boolean = false,
    val saved: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class SyncedPlaylistDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val trackKeys: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class SyncedEqPresetDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val preampDb: Double = 0.0,
    val bassBoostStrength: Long = 0L,
    val bandsDb: List<Double> = List(30) { 0.0 },
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)
