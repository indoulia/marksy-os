package com.marksy.os.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.marksy.os.data.LocalDataWipe
import com.marksy.os.gateway.AccountDeletion
import kotlinx.coroutines.launch

/** What Clear All Data and Delete my account remove, one picture and one line each; keep in step with docs/privacy-policy.md §5. */
internal object DataControlCopy {
    val CLEAR: List<PrivacyItem> = LocalDataWipe.Part.entries.map { part ->
        when (part) {
            LocalDataWipe.Part.CAPTURES -> PrivacyItem(Icons.Outlined.Notifications, "Captured tips", "Notifications and screenshot tips")
            LocalDataWipe.Part.WATCHLISTS -> PrivacyItem(Icons.Default.Bookmarks, "Watchlists and alerts", "Your lists, price and IPO alerts")
            LocalDataWipe.Part.UPSTOX -> PrivacyItem(Icons.Outlined.SwapHoriz, "Upstox connection", "Keys, token and holdings")
            LocalDataWipe.Part.SIGN_IN -> PrivacyItem(Icons.Outlined.AccountCircle, "Marksy sign-in", "Session and saved password")
            LocalDataWipe.Part.PRACTICE -> PrivacyItem(Icons.Default.Tune, "Practice mode", "Back to Practice")
            LocalDataWipe.Part.SETTINGS -> PrivacyItem(Icons.Outlined.Smartphone, "Everything else here", "Rules and what Marksy learned")
        }
    }
    val SERVER_STAYS = PrivacyItem(Icons.Outlined.CloudOff, "Not your server data", "Practice account and your account go only with Delete my account")

    /** From marksy-api docs/account-deletion.md. */
    val DELETED = listOf(
        PrivacyItem(Icons.Outlined.AccountCircle, "Your account", "Login, profile and every sign-in"),
        PrivacyItem(Icons.Default.Payments, "Practice account", "Money, holdings, orders, daily value history and strategy follows"),
        PrivacyItem(Icons.Default.Bookmarks, "Follows and alerts", "Sources you follow, your alerts and read marks"),
        PrivacyItem(Icons.Default.Tune, "Your settings", "Preferences, journal and tracked IPOs"),
        PrivacyItem(Icons.Outlined.SwapHoriz, "Connections", "Upstox link and app keys on the server")
    )
    val UNLINKED = listOf(
        PrivacyItem(Icons.Outlined.CloudUpload, "Tips and feedback", "Kept for shared scores; your name and comments removed")
    )
    val PHONE = PrivacyItem(Icons.Outlined.Smartphone, "This phone", "Everything Clear All Data removes")
    const val DETAILS = "Deleting can't be undone. Encrypted server backups roll off within about six months."
    const val CONFIRM_WORD = "DELETE"

    fun message(result: AccountDeletion): String? = when (result) {
        AccountDeletion.DELETED -> null
        AccountDeletion.UNAVAILABLE -> "Account deletion isn't on the server yet. Nothing was deleted. Try again later."
        AccountDeletion.SIGN_IN_NEEDED -> "Sign in again, then delete."
        AccountDeletion.FAILED -> "Couldn't delete. Nothing was removed. Check your connection and try again."
    }
}

/** Clear All Data's confirm: what goes, as icon rows, and that server data is not part of it. */
@Composable
internal fun ClearDataDialog(clearing: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    MarksyDialog(
        onDismissRequest = { if (!clearing) onDismiss() },
        title = { Text("Clear this phone?", color = MarksyTheme.TextPrimary) },
        text = { ClearDataContent() },
        confirmButton = { MarksyButton(if (clearing) "Clearing…" else "Clear", onClick = onConfirm, style = MarksyButtonStyle.Text, color = MarksyTheme.Negative, enabled = !clearing) },
        dismissButton = { MarksyButton("Cancel", onClick = onDismiss, style = MarksyButtonStyle.Text, color = MarksyTheme.TextSecondary, enabled = !clearing) }
    )
}

@Composable
internal fun ClearDataContent() {
    Column(verticalArrangement = Arrangement.spacedBy(MarksySpace.ListGap)) {
        DataControlCopy.CLEAR.forEach { PrivacyLine(it, MarksyTheme.Negative) }
        PrivacyLine(DataControlCopy.SERVER_STAYS, MarksyTheme.TextMuted)
    }
}

/** Settings' Delete my account line, inside the Privacy area; [deleteAccount] wipes this phone itself once the server has deleted. */
@Composable
internal fun DeleteAccountRow(signedIn: Boolean, deleteAccount: suspend () -> AccountDeletion) {
    var open by remember { mutableStateOf(false) }
    SettingsRow(Icons.Outlined.DeleteForever, "Delete my account", if (signedIn) "Server and phone" else "Sign in first") { open = true }
    if (!open) return
    var typed by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    MarksyBottomSheet(onDismissRequest = { if (!busy) open = false }) {
        DeleteAccountContent(typed, { typed = it; notice = null }, busy, notice) {
            busy = true
            scope.launch {
                try { notice = DataControlCopy.message(deleteAccount()) } finally { busy = false }
            }
        }
    }
}

@Composable
internal fun DeleteAccountContent(typed: String, onTyped: (String) -> Unit, busy: Boolean, notice: String?, onDelete: () -> Unit) {
    var info by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = MarksySpace.Wide).padding(bottom = MarksySpace.Wide),
        verticalArrangement = Arrangement.spacedBy(MarksySpace.Section)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
            Text("Delete my account", color = MarksyTheme.TextPrimary, style = MarksyType.Heading, modifier = Modifier.weight(1f))
            MarksyInfoButton(info, { info = !info }, "account deletion")
        }
        if (info) MarksyInfoNote(listOf(null to DataControlCopy.DETAILS))
        DataSection("DELETED", TrackTone.NEGATIVE, DataControlCopy.DELETED + DataControlCopy.PHONE)
        DataSection("KEPT WITHOUT YOUR NAME", TrackTone.MUTED, DataControlCopy.UNLINKED)
        CompactTextField(value = typed, onValueChange = onTyped, modifier = Modifier.fillMaxWidth(), placeholder = "Type ${DataControlCopy.CONFIRM_WORD} to confirm")
        MarksyButton(
            if (busy) "Deleting…" else "Delete account", onClick = onDelete, modifier = Modifier.fillMaxWidth(),
            color = MarksyTheme.Negative, enabled = !busy && typed.trim() == DataControlCopy.CONFIRM_WORD
        )
        notice?.let { Text(it, color = MarksyTheme.Negative, style = MarksyType.Small) }
    }
}

@Composable
private fun DataSection(title: String, tone: TrackTone, items: List<PrivacyItem>) {
    Column(verticalArrangement = Arrangement.spacedBy(MarksySpace.ListGap)) {
        Text(title, color = MarksyTheme.TextMuted, style = MarksyType.PriceLabel)
        items.forEach { PrivacyLine(it, if (tone == TrackTone.MUTED) MarksyTheme.TextMuted else trackColor(tone)) }
    }
}
