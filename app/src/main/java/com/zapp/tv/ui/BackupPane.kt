package com.zapp.tv.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zapp.tv.ZappApp
import com.zapp.tv.data.Backup
import com.zapp.tv.data.BackupException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private sealed interface BackupStep {
    data object Create : BackupStep
    data object CreateShare : BackupStep
    data object EnterCode : BackupStep
    data class ShowCode(val made: com.zapp.tv.data.ShareCode.Made) : BackupStep
    data class Unlock(val name: String, val read: () -> ByteArray) : BackupStep
    data class Confirm(val json: JSONObject, val passphrase: String, val summary: Backup.Summary) : BackupStep
}

private fun whenText(at: Long): String = SimpleDateFormat("d MMM yyyy, HH:mm", Locale.getDefault()).format(Date(at))

private fun sizeText(bytes: Long): String = when {
    bytes >= 1_000_000 -> "%.1f MB".format(bytes / 1_000_000.0)
    else -> "${(bytes / 1000).coerceAtLeast(1)} KB"
}

/** Settings → Backup: save everything you've set up to a passphrase-locked file, and put it back. */
@Composable
internal fun BackupPane(vm: AppViewModel, onPhone: () -> Unit) {
    val context = LocalContext.current
    val backup = remember { (context.applicationContext as ZappApp).backup }
    val shareCode = remember { (context.applicationContext as ZappApp).shareCode }
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf<BackupStep?>(null) }
    var entries by remember { mutableStateOf<List<Backup.Entry>>(emptyList()) }
    var reload by remember { mutableIntStateOf(0) }
    var last by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(reload) { entries = withContext(Dispatchers.IO) { runCatching { backup.list() }.getOrDefault(emptyList()) } }

    // A file from anywhere the TV's file picker reaches (USB stick, Drive and so on), where there is one.
    val canPick = remember {
        Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            .resolveActivity(context.packageManager) != null
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            step = BackupStep.Unlock("the file you picked") { backup.read(Backup.Entry("", 0, 0, Backup.Where.Picked, uri = uri)) }
        }
    }

    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        SettingsGroup("Back up", last ?: "Save everything, locked with a passphrase") {
            SettingRow(
                "Back up now",
                last ?: "Saves your profiles, playlists, add-ons, settings, sign-ins and what you've watched, locked with a passphrase you choose.",
                SettingValue.Action,
                { step = BackupStep.Create },
            )
            SettingRow(
                "Save a backup to your phone",
                "Opens the phone page, where you can download a backup straight to your phone. Handy when you're moving to a new TV.",
                SettingValue.Action,
                onPhone,
            )
            SettingRow(
                "Share a copy with a code",
                "Sets someone else's TV up like yours. You get a code to send them, good for a few days. Your add-ons, catalogues, Home layout, settings and keys go across, not your sign-ins, watch history, profiles or IPTV playlists.",
                SettingValue.Action,
                {
                    scope.launch {
                        vm.busy = "Making a copy to share…"
                        try {
                            val made = withContext(Dispatchers.IO) { shareCode.make() }
                            step = BackupStep.ShowCode(made)
                        } catch (e: Exception) {
                            vm.showToast((e as? BackupException)?.message ?: "The copy couldn't be shared.")
                        } finally {
                            vm.busy = null
                        }
                    }
                },
            )
            SettingRow(
                "Make a copy for someone else as a file",
                "The same copy, as a passphrase-locked file instead of a code. The phone page can send it to your phone.",
                SettingValue.Action,
                { step = BackupStep.CreateShare },
            )
        }
        SettingsGroup("Restore", if (entries.isEmpty()) "No backups on this TV yet" else "${entries.size} backup" + (if (entries.size == 1) "" else "s") + " on this TV") {
            if (entries.isEmpty()) {
                SettingRow("No backups on this TV yet", "Back up first, or restore one from your phone or a file.", SettingValue.Action, {})
            }
            entries.forEach { e ->
                val where = when (e.where) {
                    Backup.Where.Tv ->
                        if ("before-restore" in e.name) "Saved automatically before a restore"
                        else if (Backup.SHARE_TAG in e.name) "A copy made for someone else, on this TV"
                        else "On this TV"
                    else -> "In Downloads/Axon"
                }
                SettingRow(
                    whenText(e.at),
                    "$where · ${sizeText(e.size)}. Restoring replaces what's on this TV now; a copy of how things are is kept first.",
                    SettingValue.Choice(if (e.where == Backup.Where.Tv) "This TV" else "Downloads"),
                    { step = BackupStep.Unlock(whenText(e.at)) { backup.read(e) } },
                )
            }
            SettingRow(
                "Restore from a code",
                "Got a code from someone? Type it here to set this TV up from their copy.",
                SettingValue.Action,
                { step = BackupStep.EnterCode },
            )
            SettingRow(
                "Restore from your phone",
                "Opens the phone page, where you can send a backup file from your phone to this TV.",
                SettingValue.Action,
                onPhone,
            )
            if (canPick) {
                SettingRow("Choose a backup file…", "Pick a backup from a USB stick or another app.", SettingValue.Action, { picker.launch(arrayOf("*/*")) })
            }
        }
        Text(
            "Keep your passphrase somewhere safe. Without it a backup can't be opened, by anyone. Channel lists and guides aren't in the backup; they download again after a restore.",
            color = ZappColors.Faint,
            fontSize = TextSize.Small,
            lineHeight = 18.sp,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
        Spacer(Modifier.height(12.dp))
    }

    when (val s = step) {
        null -> Unit
        BackupStep.Create -> PassphraseDialog(
            title = "Back up now",
            note = "Choose a passphrase of at least ${Backup.MIN_PASSPHRASE} characters. You'll need it to restore.",
            confirm = true,
            action = "Back up",
            onClose = { step = null },
        ) { pass, fail ->
            scope.launch {
                vm.busy = "Making a backup…"
                try {
                    val saved = withContext(Dispatchers.IO) { backup.create(pass) }
                    step = null
                    last = "Saved " + (if (saved.inDownloads) "on this TV and in Downloads/Axon." else "on this TV.") + " Save one to your phone too, in case the TV is reset."
                    vm.showToast("Backup saved")
                    reload++
                } catch (e: Exception) {
                    fail((e as? BackupException)?.message ?: "The backup couldn't be saved.")
                } finally {
                    vm.busy = null
                }
            }
        }
        BackupStep.CreateShare -> PassphraseDialog(
            title = "Make a copy for someone else",
            note = "Choose a passphrase of at least ${Backup.MIN_PASSPHRASE} characters and give it to them with the file. Your sign-ins, watch history, profiles and IPTV playlists are left out.",
            confirm = true,
            action = "Make copy",
            onClose = { step = null },
        ) { pass, fail ->
            scope.launch {
                vm.busy = "Making a copy…"
                try {
                    val saved = withContext(Dispatchers.IO) { backup.create(pass, forSomeoneElse = true) }
                    step = null
                    last = "Copy saved " + (if (saved.inDownloads) "on this TV and in Downloads/Axon." else "on this TV.") + " To get it onto your phone, open the phone page and use Make a copy for someone else."
                    vm.showToast("Copy saved")
                    reload++
                } catch (e: Exception) {
                    fail((e as? BackupException)?.message ?: "The copy couldn't be saved.")
                } finally {
                    vm.busy = null
                }
            }
        }
        is BackupStep.ShowCode -> ShowCodeDialog(s.made, onClose = { step = null })
        BackupStep.EnterCode -> EnterCodeDialog(onClose = { step = null }) { code, fail ->
            scope.launch {
                vm.busy = "Fetching the copy…"
                try {
                    val (json, secret) = withContext(Dispatchers.IO) { shareCode.fetch(code) }
                    step = BackupStep.Confirm(json, secret, backup.summary(json))
                } catch (e: Exception) {
                    fail((e as? BackupException)?.message ?: "That code didn't work.")
                } finally {
                    vm.busy = null
                }
            }
        }
        is BackupStep.Unlock -> PassphraseDialog(
            title = "Restore ${s.name}",
            note = "Enter the passphrase this backup was saved with.",
            confirm = false,
            action = "Open",
            onClose = { step = null },
        ) { pass, fail ->
            scope.launch {
                vm.busy = "Opening the backup…"
                try {
                    val json = withContext(Dispatchers.IO) { Backup.open(s.read(), pass) }
                    step = BackupStep.Confirm(json, pass, backup.summary(json))
                } catch (e: Exception) {
                    fail((e as? BackupException)?.message ?: "That backup can't be opened.")
                } finally {
                    vm.busy = null
                }
            }
        }
        is BackupStep.Confirm -> ConfirmRestoreDialog(s.summary, onClose = { step = null }) {
            scope.launch {
                vm.busy = "Restoring…"
                try {
                    withContext(Dispatchers.IO) { backup.restore(s.json, s.passphrase) }
                    vm.busy = "Restored. Axon is restarting…"
                    kotlinx.coroutines.delay(900)
                    backup.restart()
                } catch (e: Exception) {
                    vm.busy = null
                    step = null
                    vm.showToast("The restore didn't work, so nothing was changed.")
                }
            }
        }
    }
}

@Composable
private fun PassphraseDialog(
    title: String,
    note: String,
    confirm: Boolean,
    action: String,
    onClose: () -> Unit,
    onDone: (passphrase: String, fail: (String) -> Unit) -> Unit,
) {
    var pass by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(60)
        first.tryRequest()
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        Column(
            Modifier.wrapFocus()
                .width(520.dp)
                .clip(Shapes.Panel)
                .background(ZappColors.Panel)
                .padding(horizontal = 24.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold)
            Text(note, color = ZappColors.Dim, fontSize = TextSize.Small, lineHeight = 18.sp)
            TvTextField("Passphrase", pass, { pass = it; problem = null }, password = true, last = !confirm, focusRequester = first)
            if (confirm) TvTextField("Type it again", again, { again = it; problem = null }, password = true, last = true)
            problem?.let { Text(it, color = ZappColors.Error, fontSize = TextSize.Small) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ZButton(action, {
                    problem = when {
                        pass.length < Backup.MIN_PASSPHRASE -> "Use at least ${Backup.MIN_PASSPHRASE} characters."
                        confirm && pass != again -> "The two don't match."
                        else -> null
                    }
                    if (problem == null) onDone(pass) { problem = it }
                }, style = ButtonStyle.Primary)
                ZButton("Cancel", onClose)
            }
        }
    }
}

@Composable
private fun ShowCodeDialog(made: com.zapp.tv.data.ShareCode.Made, onClose: () -> Unit) {
    val lasts = if (made.hours >= 48 && made.hours % 24 == 0) "${made.hours / 24} days" else "${made.hours} hours"
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(60)
        first.tryRequest()
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        Column(
            Modifier.wrapFocus()
                .width(560.dp)
                .clip(Shapes.Panel)
                .background(ZappColors.Panel)
                .padding(horizontal = 24.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Your code", fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold)
            Text(
                made.code,
                fontSize = if (made.code.length > 30) TextSize.Body else TextSize.Title,
                fontWeight = FontWeight.SemiBold,
                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                letterSpacing = 2.sp,
            )
            Text(
                "Send this to them. It works for $lasts. On their TV they open Settings, Backup, Restore from a code (or the phone page). Anyone with the code can open the copy, so only send it to the person it's for.",
                color = ZappColors.Dim,
                fontSize = TextSize.Small,
                lineHeight = 18.sp,
            )
            ZButton("Done", onClose, style = ButtonStyle.Primary, focusRequester = first)
        }
    }
}

@Composable
private fun EnterCodeDialog(onClose: () -> Unit, onDone: (code: String, fail: (String) -> Unit) -> Unit) {
    var code by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(60)
        first.tryRequest()
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        Column(
            Modifier.wrapFocus()
                .width(520.dp)
                .clip(Shapes.Panel)
                .background(ZappColors.Panel)
                .padding(horizontal = 24.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Restore from a code", fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold)
            Text(
                "Type the code you were given. It looks like B57Y2B-7K2PQ-9XMNR. Capital letters or small, dashes or not.",
                color = ZappColors.Dim,
                fontSize = TextSize.Small,
                lineHeight = 18.sp,
            )
            TvTextField("Code", code, { code = it; problem = null }, placeholder = "B57Y2B-7K2PQ-9XMNR", last = true, focusRequester = first)
            problem?.let { Text(it, color = ZappColors.Error, fontSize = TextSize.Small) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ZButton("Open", {
                    if (code.isBlank()) problem = "Type the code first." else onDone(code) { problem = it }
                }, style = ButtonStyle.Primary)
                ZButton("Cancel", onClose)
            }
        }
    }
}

@Composable
private fun ConfirmRestoreDialog(summary: Backup.Summary, onClose: () -> Unit, onRestore: () -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(60)
        first.tryRequest()
    }
    fun count(n: Int, one: String, many: String) = "$n ${if (n == 1) one else many}"
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        Column(
            Modifier.wrapFocus()
                .width(520.dp)
                .clip(Shapes.Panel)
                .background(ZappColors.Panel)
                .padding(horizontal = 24.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Restore this backup?", fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold)
            Text(
                "From ${whenText(summary.createdAt)}: " + listOf(
                    count(summary.profiles, "profile", "profiles"),
                    count(summary.playlists, "playlist", "playlists"),
                    count(summary.addons, "add-on", "add-ons"),
                    count(summary.watched, "thing watched", "things watched"),
                ).joinToString(", ") + ".",
                fontSize = TextSize.Body,
            )
            if (summary.shared) {
                Text(
                    "This is a copy made for someone else, so it has no profiles, watch history, sign-ins or IPTV playlists. Restoring it replaces those on this TV with a blank start.",
                    color = ZappColors.Dim,
                    fontSize = TextSize.Small,
                    lineHeight = 18.sp,
                )
            }
            Text(
                "This replaces what's on this TV now. A copy of how things are now is kept, so you can go back. Axon restarts afterwards and downloads your channel lists again.",
                color = ZappColors.Dim,
                fontSize = TextSize.Small,
                lineHeight = 18.sp,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ZButton("Restore", onRestore, style = ButtonStyle.Primary, focusRequester = first)
                ZButton("Cancel", onClose)
            }
        }
    }
}
