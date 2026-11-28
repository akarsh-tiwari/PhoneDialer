package com.phonedialer.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.phonedialer.app.data.model.CallLogItem
import com.phonedialer.app.data.model.CallLogType
import com.phonedialer.app.data.model.RecordingItem
import com.phonedialer.app.data.preferences.RecordingPreferences
import com.phonedialer.app.data.repository.ContactsRepository
import com.phonedialer.app.ui.components.ContactAvatar
import com.phonedialer.app.ui.theme.IncomingBlue
import com.phonedialer.app.ui.theme.MissedCallRed
import com.phonedialer.app.ui.theme.OutgoingGreen
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private enum class RecentsFilter(val label: String) {
    ALL("All"),
    MISSED("Missed"),
    RECORDED("Recorded")
}

@Composable
fun RecentsScreen(
    recentCalls: List<CallLogItem>,
    recordings: List<RecordingItem>,
    onCallNumber: (String) -> Unit,
    onDeleteEntry: (String) -> Unit,
    onOpenRecordings: () -> Unit,
    modifier: Modifier = Modifier
) {
    var expandedId by remember { mutableStateOf<String?>(null) }
    var activeFilter by remember { mutableStateOf(RecentsFilter.ALL) }
    val context = LocalContext.current

    val recordedNormalizedNumbers = remember(recordings) {
        recordings.map { RecordingPreferences.normalizePhone(it.phoneNumber) }
            .filter { it.isNotBlank() }
            .toSet()
    }

    fun hasRecordingFor(number: String): Boolean {
        val norm = RecordingPreferences.normalizePhone(number)
        if (norm.isBlank()) return false
        return recordedNormalizedNumbers.any { recNum ->
            recNum == norm || (norm.length >= 10 && recNum.endsWith(norm.takeLast(10)))
        }
    }

    val filteredCalls = remember(recentCalls, activeFilter, recordedNormalizedNumbers) {
        when (activeFilter) {
            RecentsFilter.ALL -> recentCalls
            RecentsFilter.MISSED -> recentCalls.filter {
                it.type == CallLogType.MISSED || it.type == CallLogType.REJECTED
            }
            RecentsFilter.RECORDED -> recentCalls.filter { hasRecordingFor(it.number) }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Google Pixel Dialer Filter Chips Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            RecentsFilter.entries.forEach { filter ->
                FilterChip(
                    selected = activeFilter == filter,
                    onClick = { activeFilter = filter },
                    label = { Text(filter.label) }
                )
            }
        }

        if (filteredCalls.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Default.History,
                        contentDescription = null,
                        modifier = Modifier.size(64.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = when (activeFilter) {
                            RecentsFilter.ALL -> "No recent calls"
                            RecentsFilter.MISSED -> "No missed calls"
                            RecentsFilter.RECORDED -> "No recorded calls yet"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            return
        }

        val grouped = remember(filteredCalls) {
            filteredCalls.groupBy { bucketLabel(it.dateMillis) }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            grouped.forEach { (sectionTitle, calls) ->
                item(key = "header_$sectionTitle") {
                    Text(
                        text = sectionTitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 12.dp, top = 12.dp, bottom = 6.dp)
                    )
                }

                items(calls, key = { it.id }) { call ->
                    val isExpanded = expandedId == call.id
                    val hasRec = hasRecordingFor(call.number)

                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = if (isExpanded) {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                        } else {
                            MaterialTheme.colorScheme.surface
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                expandedId = if (isExpanded) null else call.id
                            }
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                ContactAvatar(name = call.displayName, size = 44.dp)
                                Spacer(modifier = Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = call.displayName,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = if (call.type == CallLogType.MISSED) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (call.type == CallLogType.MISSED) MissedCallRed else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        val (icon, tint) = when (call.type) {
                                            CallLogType.INCOMING -> Icons.AutoMirrored.Filled.CallReceived to IncomingBlue
                                            CallLogType.OUTGOING -> Icons.AutoMirrored.Filled.CallMade to OutgoingGreen
                                            CallLogType.MISSED, CallLogType.REJECTED -> Icons.AutoMirrored.Filled.CallMissed to MissedCallRed
                                            CallLogType.UNKNOWN -> Icons.AutoMirrored.Filled.CallReceived to MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = null,
                                            tint = tint,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = formatCallTime(call.dateMillis),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        if (hasRec) {
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Icon(
                                                imageVector = Icons.Default.GraphicEq,
                                                contentDescription = "Recorded",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }
                                IconButton(onClick = { onCallNumber(call.number) }) {
                                    Icon(
                                        imageVector = Icons.Default.Call,
                                        contentDescription = "Call",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            AnimatedVisibility(visible = isExpanded) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceEvenly
                                ) {
                                    if (call.cachedName.isNullOrBlank() && call.number.isNotBlank()) {
                                        TextButton(onClick = {
                                            ContactsRepository.openCreateContact(context, call.number)
                                        }) {
                                            Icon(Icons.Default.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Save")
                                        }
                                    }
                                    if (hasRec) {
                                        TextButton(onClick = onOpenRecordings) {
                                            Icon(Icons.Default.GraphicEq, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Listen")
                                        }
                                    }
                                    TextButton(onClick = {
                                        val smsIntent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${call.number}"))
                                        runCatching { context.startActivity(smsIntent) }
                                    }) {
                                        Icon(Icons.Outlined.Sms, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("SMS")
                                    }
                                    TextButton(onClick = { onDeleteEntry(call.id) }) {
                                        Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Delete")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun bucketLabel(timeMillis: Long): String {
    val now = Calendar.getInstance()
    val target = Calendar.getInstance().apply { timeInMillis = timeMillis }
    val sameYear = now.get(Calendar.YEAR) == target.get(Calendar.YEAR)
    val dayDiff = now.get(Calendar.DAY_OF_YEAR) - target.get(Calendar.DAY_OF_YEAR)
    return when {
        sameYear && dayDiff == 0 -> "Today"
        sameYear && dayDiff == 1 -> "Yesterday"
        else -> "Older"
    }
}

private fun formatCallTime(timeMillis: Long): String {
    val formatter = SimpleDateFormat("EEE, h:mm a", Locale.getDefault())
    return formatter.format(Date(timeMillis))
}
