package com.deliverproof.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Local, on-device SQLite persistence for evidence records.
 * No cloud sync, no backups (allowBackup=false in the manifest).
 */
class EvidenceDatabase(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    companion object {
        private const val DB_NAME = "deliverproof.db"
        private const val DB_VERSION = 3
        const val TABLE = "evidence"
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE $TABLE (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                captured_at_ms INTEGER NOT NULL,
                captured_at_iso TEXT NOT NULL,
                timezone TEXT NOT NULL,
                elapsed_realtime_ms INTEGER NOT NULL,
                uptime_ms INTEGER NOT NULL,
                latitude REAL,
                longitude REAL,
                altitude_m REAL,
                accuracy_m REAL,
                location_provider TEXT,
                photo_path TEXT NOT NULL,
                photo_sha256 TEXT NOT NULL,
                extra_photo_path TEXT,
                extra_photo_sha256 TEXT,
                note TEXT,
                device_model TEXT NOT NULL,
                device_manufacturer TEXT NOT NULL,
                os_version TEXT NOT NULL,
                app_version TEXT NOT NULL,
                address_text TEXT,
                address_lookup_ms INTEGER,
                address_provider TEXT,
                overlay_photo_sha256 TEXT,
                overlay_stamp_ms INTEGER,
                overlay_stamp_reason TEXT
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_evidence_time ON $TABLE (captured_at_ms DESC)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            // v2: optional online address-lookup results (derived, non-authoritative).
            db.execSQL("ALTER TABLE $TABLE ADD COLUMN address_text TEXT")
            db.execSQL("ALTER TABLE $TABLE ADD COLUMN address_lookup_ms INTEGER")
            db.execSQL("ALTER TABLE $TABLE ADD COLUMN address_provider TEXT")
        }
        if (oldVersion < 3) {
            // v3: pixel-overlay stamping audit trail. The capture-time hash
            // stays as the anchor; these record the latest file hash whenever
            // the overlay was written/refreshed (address lookup, export).
            db.execSQL("ALTER TABLE $TABLE ADD COLUMN overlay_photo_sha256 TEXT")
            db.execSQL("ALTER TABLE $TABLE ADD COLUMN overlay_stamp_ms INTEGER")
            db.execSQL("ALTER TABLE $TABLE ADD COLUMN overlay_stamp_reason TEXT")
        }
    }

    fun updateOverlayStamp(id: Long, sha256: String, stampedAtMs: Long, reason: String) {
        writableDatabase.update(
            TABLE,
            ContentValues().apply {
                put("overlay_photo_sha256", sha256)
                put("overlay_stamp_ms", stampedAtMs)
                put("overlay_stamp_reason", reason)
            },
            "id = ?",
            arrayOf(id.toString())
        )
    }

    fun updateAddress(id: Long, addressText: String, lookupMs: Long, provider: String) {
        writableDatabase.update(
            TABLE,
            ContentValues().apply {
                put("address_text", addressText)
                put("address_lookup_ms", lookupMs)
                put("address_provider", provider)
            },
            "id = ?",
            arrayOf(id.toString())
        )
    }

    fun insert(record: EvidenceRecord): Long = writableDatabase.insert(
        TABLE,
        null,
        ContentValues().apply {
            put("captured_at_ms", record.capturedAtMs)
            put("captured_at_iso", record.capturedAtIso)
            put("timezone", record.timezone)
            put("elapsed_realtime_ms", record.elapsedRealtimeMs)
            put("uptime_ms", record.uptimeMs)
            record.latitude?.let { put("latitude", it) }
            record.longitude?.let { put("longitude", it) }
            record.altitudeM?.let { put("altitude_m", it) }
            record.accuracyM?.let { put("accuracy_m", it.toDouble()) }
            record.locationProvider?.let { put("location_provider", it) }
            put("photo_path", record.photoPath)
            put("photo_sha256", record.photoSha256)
            record.extraPhotoPath?.let { put("extra_photo_path", it) }
            record.extraPhotoSha256?.let { put("extra_photo_sha256", it) }
            record.note?.let { put("note", it) }
            put("device_model", record.deviceModel)
            put("device_manufacturer", record.deviceManufacturer)
            put("os_version", record.osVersion)
            put("app_version", record.appVersion)
        }
    )

    fun getAll(): List<EvidenceRecord> = readableDatabase.query(
        TABLE, null, null, null, null, null, "captured_at_ms DESC"
    ).useCursor { c ->
        buildList {
            while (c.moveToNext()) {
                add(cursorToRecord(c))
            }
        }
    }

    fun getById(id: Long): EvidenceRecord? = readableDatabase.query(
        TABLE, null, "id = ?", arrayOf(id.toString()), null, null, null
    ).useCursor { c ->
        if (c.moveToFirst()) cursorToRecord(c) else null
    }

    fun updateExtraPhoto(id: Long, path: String, sha256: String) {
        writableDatabase.update(
            TABLE,
            ContentValues().apply {
                put("extra_photo_path", path)
                put("extra_photo_sha256", sha256)
            },
            "id = ?",
            arrayOf(id.toString())
        )
    }

    fun delete(id: Long) {
        writableDatabase.delete(TABLE, "id = ?", arrayOf(id.toString()))
    }

    private inline fun <T> android.database.Cursor.useCursor(block: (android.database.Cursor) -> T): T {
        try {
            return block(this)
        } finally {
            close()
        }
    }

    private fun cursorToRecord(c: android.database.Cursor): EvidenceRecord {
        fun col(name: String): String? =
            if (c.isNull(c.getColumnIndexOrThrow(name))) null else c.getString(c.getColumnIndexOrThrow(name))

        fun colDouble(name: String): Double? =
            if (c.isNull(c.getColumnIndexOrThrow(name))) null else c.getDouble(c.getColumnIndexOrThrow(name))

        // Tolerates columns missing on very old databases that predate a migration.
        fun colOrNull(name: String): String? {
            val idx = c.getColumnIndex(name)
            return if (idx < 0 || c.isNull(idx)) null else c.getString(idx)
        }

        fun colLongOrNull(name: String): Long? {
            val idx = c.getColumnIndex(name)
            return if (idx < 0 || c.isNull(idx)) null else c.getLong(idx)
        }

        return EvidenceRecord(
            id = c.getLong(c.getColumnIndexOrThrow("id")),
            capturedAtMs = c.getLong(c.getColumnIndexOrThrow("captured_at_ms")),
            capturedAtIso = c.getString(c.getColumnIndexOrThrow("captured_at_iso")),
            timezone = c.getString(c.getColumnIndexOrThrow("timezone")),
            elapsedRealtimeMs = c.getLong(c.getColumnIndexOrThrow("elapsed_realtime_ms")),
            uptimeMs = c.getLong(c.getColumnIndexOrThrow("uptime_ms")),
            latitude = colDouble("latitude"),
            longitude = colDouble("longitude"),
            altitudeM = colDouble("altitude_m"),
            accuracyM = colDouble("accuracy_m")?.toFloat(),
            locationProvider = col("location_provider"),
            photoPath = c.getString(c.getColumnIndexOrThrow("photo_path")),
            photoSha256 = c.getString(c.getColumnIndexOrThrow("photo_sha256")),
            extraPhotoPath = col("extra_photo_path"),
            extraPhotoSha256 = col("extra_photo_sha256"),
            note = col("note"),
            deviceModel = c.getString(c.getColumnIndexOrThrow("device_model")),
            deviceManufacturer = c.getString(c.getColumnIndexOrThrow("device_manufacturer")),
            osVersion = c.getString(c.getColumnIndexOrThrow("os_version")),
            appVersion = c.getString(c.getColumnIndexOrThrow("app_version")),
            addressText = colOrNull("address_text"),
            addressLookupMs = colLongOrNull("address_lookup_ms"),
            addressProvider = colOrNull("address_provider"),
            overlayPhotoSha256 = colOrNull("overlay_photo_sha256"),
            overlayStampMs = colLongOrNull("overlay_stamp_ms"),
            overlayStampReason = colOrNull("overlay_stamp_reason")
        )
    }
}
