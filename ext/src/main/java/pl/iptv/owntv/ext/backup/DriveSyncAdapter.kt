package pl.iptv.owntv.ext.backup

import androidx.room.useReaderConnection
import androidx.room.useWriterConnection
import org.json.JSONArray
import org.json.JSONObject
import pl.iptv.owntv.ext.player.FailoverAndArchiveRouter
import pl.iptv.owntv.ext.security.KeystoreCredentialVault
import tv.own.owntv.core.database.OwnTVDatabase

/**
 * `.own-ext.json` sidecar backup + Google Drive transport adapter (following NuvioFork's
 * `reshaped/sync` contract), keeping all credentials/tokens Keystore AES-256-GCM encrypted.
 */
class DriveSyncAdapter(
    private val dbProvider: () -> OwnTVDatabase?,
    private val vault: KeystoreCredentialVault,
    private val router: FailoverAndArchiveRouter,
) {
    interface DriveTransport {
        suspend fun uploadBackup(fileName: String, payloadUtf8: String): Result<String>
        suspend fun downloadLatestBackup(fileName: String): Result<String?>
    }

    suspend fun exportSidecarJson(driveAccountEmail: String? = null): String {
        val db = dbProvider()
        val root = JSONObject().apply {
            put("schema", 1)
            put("app", "pl.iptv.owntv")
            put("exportedAtMs", System.currentTimeMillis())
            put("tidyView", router.isTidyViewEnabled())
            driveAccountEmail?.takeIf { it.isNotBlank() }?.let {
                put("encryptedAccount", vault.encrypt(it))
            }
        }
        val aliasesArr = JSONArray()
        if (db != null) {
            runCatching {
                db.useReaderConnection { conn ->
                    conn.usePrepared("SELECT alias_key, target_key, epg_id FROM ext_alias") { stmt ->
                        while (stmt.step()) {
                            aliasesArr.put(
                                JSONObject().apply {
                                    put("alias", stmt.getText(0))
                                    put("target", stmt.getText(1))
                                    put("epgId", if (stmt.isNull(2)) JSONObject.NULL else stmt.getText(2))
                                },
                            )
                        }
                    }
                }
            }
        }
        root.put("aliases", aliasesArr)
        return root.toString(2)
    }

    suspend fun importSidecarJson(jsonText: String): Int {
        val obj = JSONObject(jsonText)
        if (obj.has("tidyView")) {
            router.setTidyViewEnabled(obj.optBoolean("tidyView", true))
        }
        val arr = obj.optJSONArray("aliases") ?: return 0
        val db = dbProvider() ?: return arr.length()
        var imported = 0
        db.useWriterConnection { conn ->
            conn.usePrepared(
                "INSERT OR REPLACE INTO ext_alias(alias_key, target_key, epg_id, source_hint) VALUES (?, ?, ?, 'sidecar')",
            ) { stmt ->
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val alias = item.optString("alias")
                    val target = item.optString("target")
                    if (alias.isBlank() || target.isBlank()) continue
                    stmt.bindText(1, alias)
                    stmt.bindText(2, target)
                    val epgId = item.optString("epgId", "")
                    if (epgId.isBlank() || epgId == "null") stmt.bindNull(3) else stmt.bindText(3, epgId)
                    stmt.step(); stmt.reset()
                    imported++
                }
            }
        }
        return imported
    }

    suspend fun pushToDrive(transport: DriveTransport, fileName: String = DEFAULT_FILE_NAME): Result<String> {
        val payload = exportSidecarJson()
        return transport.uploadBackup(fileName, payload)
    }

    suspend fun pullFromDrive(transport: DriveTransport, fileName: String = DEFAULT_FILE_NAME): Result<Int> {
        val dl = transport.downloadLatestBackup(fileName)
        return dl.mapCatching { text -> if (text.isNullOrBlank()) 0 else importSidecarJson(text) }
    }

    companion object {
        const val DEFAULT_FILE_NAME = "owntv_ext_sidecar.own.json"
    }
}
