package com.phonedialer.app.data.repository

import android.content.Context
import android.provider.CallLog
import com.phonedialer.app.data.model.CallLogItem
import com.phonedialer.app.data.model.CallLogType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class CallLogRepository(private val context: Context) {

    suspend fun getRecentCalls(limit: Int = 150): List<CallLogItem> = withContext(Dispatchers.IO) {
        val result = mutableListOf<CallLogItem>()
        val projection = arrayOf(
            CallLog.Calls._ID,
            CallLog.Calls.NUMBER,
            CallLog.Calls.CACHED_NAME,
            CallLog.Calls.TYPE,
            CallLog.Calls.DATE,
            CallLog.Calls.DURATION
        )

        runCatching {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                projection,
                null,
                null,
                "${CallLog.Calls.DATE} DESC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(CallLog.Calls._ID)
                val numIdx = cursor.getColumnIndexOrThrow(CallLog.Calls.NUMBER)
                val nameIdx = cursor.getColumnIndexOrThrow(CallLog.Calls.CACHED_NAME)
                val typeIdx = cursor.getColumnIndexOrThrow(CallLog.Calls.TYPE)
                val dateIdx = cursor.getColumnIndexOrThrow(CallLog.Calls.DATE)
                val durIdx = cursor.getColumnIndexOrThrow(CallLog.Calls.DURATION)

                var count = 0
                while (cursor.moveToNext() && count < limit) {
                    val rawType = cursor.getInt(typeIdx)
                    val type = when (rawType) {
                        CallLog.Calls.INCOMING_TYPE -> CallLogType.INCOMING
                        CallLog.Calls.OUTGOING_TYPE -> CallLogType.OUTGOING
                        CallLog.Calls.MISSED_TYPE -> CallLogType.MISSED
                        CallLog.Calls.REJECTED_TYPE -> CallLogType.REJECTED
                        else -> CallLogType.UNKNOWN
                    }
                    result.add(
                        CallLogItem(
                            id = cursor.getString(idIdx) ?: count.toString(),
                            number = cursor.getString(numIdx).orEmpty(),
                            cachedName = cursor.getString(nameIdx),
                            type = type,
                            dateMillis = cursor.getLong(dateIdx),
                            durationSec = cursor.getLong(durIdx)
                        )
                    )
                    count++
                }
            }
        }
        result
    }

    suspend fun deleteCallLogEntry(id: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val rows = context.contentResolver.delete(
                CallLog.Calls.CONTENT_URI,
                "${CallLog.Calls._ID} = ?",
                arrayOf(id)
            )
            rows > 0
        }.getOrDefault(false)
    }
}
