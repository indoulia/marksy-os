package com.marksy.os.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Password
import androidx.compose.material.icons.outlined.PersonPin
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.ShowChart
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.marksy.os.BuildConfig

internal data class PrivacyItem(val icon: ImageVector, val title: String, val line: String)

internal data class PrivacySection(val title: String, val tone: TrackTone, val items: List<PrivacyItem>)

/** The in-app short form of docs/privacy-policy.md; keep the two, and NotificationAccessDisclosure, in step. */
internal object PrivacyCopy {
    val SECTIONS = listOf(
        PrivacySection(
            "READ ON THIS PHONE", TrackTone.NEUTRAL, listOf(
                PrivacyItem(Icons.Outlined.Notifications, "Notifications", "Only to find stock tips. Anything else is ignored and not stored."),
                PrivacyItem(Icons.Outlined.Image, "Screenshots", "Read on this phone. The picture never leaves it."),
                PrivacyItem(Icons.Outlined.CameraAlt, "Camera", "Only to scan a setup QR code.")
            )
        ),
        PrivacySection(
            "STAYS ON THIS PHONE", TrackTone.POSITIVE, listOf(
                PrivacyItem(Icons.Outlined.Lock, "Option tips and private messages", "Option tips, one-to-one chats, your own orders and account alerts."),
                PrivacyItem(Icons.Outlined.PersonPin, "Tips from sources you pick", "Screenshots and sources you choose yourself stay here."),
                PrivacyItem(Icons.Outlined.Password, "OTPs, PINs and passwords", "Never kept. Your Marksy password is saved only if you ask, encrypted."),
                PrivacyItem(Icons.Outlined.ShowChart, "Upstox holdings and token", "Encrypted on this phone."),
                PrivacyItem(Icons.Outlined.Timer, "How long", "Captured tips 30 days, other captures 7 days.")
            )
        ),
        PrivacySection(
            "SENT TO MARKSY", TrackTone.WARNING, listOf(
                PrivacyItem(Icons.Outlined.CloudUpload, "Tips from apps, channels and groups", "The tip's text, the app, the channel name and the time."),
                PrivacyItem(Icons.Outlined.AccountCircle, "Your account", "Your Marksy user id and password, to sign in."),
                PrivacyItem(Icons.Outlined.PhoneAndroid, "Sign-in details", "The internet address and phone model each sign-in came from."),
                PrivacyItem(Icons.Outlined.ShowChart, "What you do in Marksy", "Practice orders, follows and the tests you run.")
            )
        ),
        PrivacySection(
            "OTHER COMPANIES", TrackTone.NEUTRAL, listOf(
                PrivacyItem(Icons.Outlined.SwapHoriz, "Upstox", "Your phone asks Upstox for prices and holdings with your own token. Marksy places no real orders."),
                PrivacyItem(Icons.Outlined.Image, "Google ML Kit", "Reads screenshot text on this phone. Google gets usage and error data, never the picture or text."),
                PrivacyItem(Icons.Outlined.Block, "No ads, no analytics", "No advertising or analytics tools are in the app.")
            )
        ),
        PrivacySection(
            "DELETE", TrackTone.NEGATIVE, listOf(
                PrivacyItem(Icons.Outlined.DeleteOutline, "On this phone", "Clear All Data removes tips, watchlists, Upstox, sign-in and Practice mode."),
                PrivacyItem(Icons.Outlined.AccountCircle, "Your Marksy account", "Delete my account removes it, practice money, follows and settings. Tips it sent stay, without your name.")
            )
        )
    )
}

/** Settings' About line: the app, its version and build; details in a sheet. */
@Composable
internal fun AboutRow() {
    var open by remember { mutableStateOf(false) }
    SettingsRow(Icons.Outlined.Info, "About Marksy", "${BuildConfig.VERSION_NAME} · ${BuildConfig.GIT_SHA}") { open = true }
    if (open) MarksyBottomSheet(onDismissRequest = { open = false }) { AboutContent() }
}

@Composable
internal fun AboutContent() {
    Column(Modifier.fillMaxWidth().padding(horizontal = MarksySpace.Wide).padding(bottom = MarksySpace.Wide), verticalArrangement = Arrangement.spacedBy(MarksySpace.Inner)) {
        Text("Marksy", color = MarksyTheme.TextPrimary, style = MarksyType.Heading)
        Kv("Version", BuildConfig.VERSION_NAME)
        Kv("Version code", BuildConfig.VERSION_CODE.toString())
        Kv("Build", BuildConfig.GIT_SHA)
    }
}

/** Settings' Privacy line; the sheet says, in pictures and one line each, what the app reads, keeps, sends and shares. */
@Composable
internal fun PrivacyRow() {
    var open by remember { mutableStateOf(false) }
    SettingsRow(Icons.Outlined.PrivacyTip, "Privacy", "What stays, what is sent") { open = true }
    if (open) MarksyBottomSheet(onDismissRequest = { open = false }) { PrivacyContent() }
}

@Composable
internal fun PrivacyContent() {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = MarksySpace.Wide).padding(bottom = MarksySpace.Wide),
        verticalArrangement = Arrangement.spacedBy(MarksySpace.Section)
    ) {
        Text("Privacy", color = MarksyTheme.TextPrimary, style = MarksyType.Heading)
        PrivacyCopy.SECTIONS.forEach { s ->
            Column(verticalArrangement = Arrangement.spacedBy(MarksySpace.ListGap)) {
                Text(s.title, color = MarksyTheme.TextMuted, style = MarksyType.PriceLabel)
                s.items.forEach { PrivacyLine(it, trackColor(s.tone)) }
            }
        }
    }
}

@Composable
internal fun PrivacyLine(item: PrivacyItem, tint: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.ListGap)) {
        MarksyIconDisc(item.icon, tint, MarksyTheme.SurfaceHigh)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(MarksySpace.Hair)) {
            Text(item.title, color = MarksyTheme.TextPrimary, style = MarksyType.Small, fontWeight = FontWeight.SemiBold)
            Text(item.line, color = MarksyTheme.TextSecondary, style = MarksyType.Meta)
        }
    }
}

/** One compact Settings line: icon, title, a short value, chevron. */
@Composable
internal fun SettingsRow(icon: ImageVector, title: String, value: String, onClick: () -> Unit) {
    MarksyRowCard(onClick = onClick, onClickLabel = "Open $title") {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MarksySpace.Gap)) {
            Icon(icon, contentDescription = null, tint = MarksyTheme.PrimaryEmerald, modifier = Modifier.size(MarksySize.Icon))
            Text(title, color = MarksyTheme.TextPrimary, style = MarksyType.Body, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(value, color = MarksyTheme.TextSecondary, style = MarksyType.Meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MarksyTheme.TextMuted, modifier = Modifier.size(MarksySize.Icon))
        }
    }
}
