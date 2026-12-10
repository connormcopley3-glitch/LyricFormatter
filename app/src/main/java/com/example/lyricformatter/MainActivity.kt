package com.example.lyricformatter

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import java.util.Locale
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { LyricFormatterApp() }
    }
}

private fun readClipboard(context: Context): String {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    return if (clipboard.hasPrimaryClip()) {
        clipboard.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
    } else ""
}

private fun copyToClipboard(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("Formatted lyrics", text))
}

private fun openSamsungNotes(context: Context, songTitle: String, noteText: String) {
    val notesIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, songTitle)
        putExtra(Intent.EXTRA_TITLE, songTitle)
        putExtra(Intent.EXTRA_TEXT, noteText)
        setPackage("com.samsung.android.app.notes")
    }

    try {
        context.startActivity(notesIntent)
    } catch (_: ActivityNotFoundException) {
        val shareIntent = Intent.createChooser(
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, songTitle)
                putExtra(Intent.EXTRA_TEXT, noteText)
            },
            "Send song to"
        )
        context.startActivity(shareIntent)
    }
}

fun formatLyrics(input: String): String {
    val normalized = input.replace("\r\n", "\n").replace("\r", "\n")
    val stanzas = normalized.split(Regex("\\n\\s*\\n"))
    return stanzas.mapNotNull { raw ->
        val lines = raw.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) null else {
            val formatted = lines.mapIndexed { index, line ->
                if (index == lines.lastIndex) line.removeSuffix("/").trimEnd()
                else if (line.endsWith("/")) line else "$line /"
            }
            "\"${formatted.joinToString("\n")}\""
        }
    }.joinToString("\n\n")
}

@Composable
fun LyricFormatterApp() {
    val context = LocalContext.current
    var songTitle by remember { mutableStateOf("") }
    var input by remember { mutableStateOf("") }
    var output by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    val scroll = rememberScrollState()

    LaunchedEffect(Unit) {
        val clipboardText = readClipboard(context)
        if (clipboardText.isNotBlank()) {
            input = clipboardText
            status = "Lyrics pasted from clipboard"
        }
    }

    fun formatAndCopy() {
        val normalizedLines = input.replace("\r\n", "\n").replace("\r", "\n")
            .lines().toMutableList()
        val manualTitle = songTitle.trim()

        // Parse AZLyrics-style Markdown headers robustly, even if clipboard
        // formatting adds whitespace or slightly changes Markdown punctuation.
        val artistHeaderIndex = normalizedLines.indexOfFirst { line ->
            val trimmed = line.trim()
            trimmed.startsWith("#") && trimmed.contains("[**") &&
                trimmed.contains("**](") && trimmed.contains(")")
        }

        var detectedArtist = ""
        var detectedSong = ""
        if (artistHeaderIndex >= 0) {
            val artistLine = normalizedLines[artistHeaderIndex].trim()
            val artistStart = artistLine.indexOf("[**") + 3
            val artistEnd = artistLine.indexOf("**](", artistStart)
            if (artistStart >= 3 && artistEnd > artistStart) {
                detectedArtist = artistLine.substring(artistStart, artistEnd)
                    .replace(Regex("""\s+Lyrics\s*$""", RegexOption.IGNORE_CASE), "")
                    .replace(Regex("""\s+"""), " ")
                    .trim()
            }

            val songHeaderIndex = (artistHeaderIndex + 1 until normalizedLines.size)
                .firstOrNull { index -> normalizedLines[index].isNotBlank() }
            if (songHeaderIndex != null) {
                val songLine = normalizedLines[songHeaderIndex].trim()
                if (songLine.startsWith("**") && songLine.endsWith("**") && songLine.length > 4) {
                    detectedSong = songLine.removePrefix("**").removeSuffix("**").trim()
                        .removePrefix("\"").removeSuffix("\"").removeSurrounding("“").removeSurrounding("”")
                        .removeSurrounding("'").trim()
                    normalizedLines[songHeaderIndex] = ""
                }
            }
            normalizedLines[artistHeaderIndex] = ""
        }

        val firstLyricLineIndex = normalizedLines.indexOfFirst { it.isNotBlank() }
        val firstLyricLine = normalizedLines.getOrNull(firstLyricLineIndex)?.trim().orEmpty()
        val autoTitle = if (detectedSong.isNotBlank() && detectedArtist.isNotBlank()) {
            "$detectedSong - $detectedArtist"
        } else {
            firstLyricLine
        }
        val noteTitle = manualTitle.ifEmpty { autoTitle }

        // If no complete artist/song header pair was found, preserve the legacy
        // first-line-as-title behavior, removing that line from the lyric body.
        if (!(detectedSong.isNotBlank() && detectedArtist.isNotBlank())) {
            if (manualTitle.isEmpty() && firstLyricLineIndex >= 0) {
                normalizedLines[firstLyricLineIndex] = ""
            }
        }
        val lyricsToFormat = normalizedLines.joinToString("\n").trim()

        val formatted = formatLyrics(lyricsToFormat)
        output = formatted
        if (noteTitle.isNotBlank()) {
            val noteText = if (formatted.isNotBlank()) "$noteTitle\n\n$formatted" else noteTitle
            copyToClipboard(context, formatted)
            status = "Formatted lyrics copied; opening Samsung Notes"
            openSamsungNotes(context, noteTitle, noteText)
        } else {
            status = "Paste or enter lyrics first"
        }
    }

    MaterialTheme {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(scroll),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Lyric Formatter", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text("Blank lines separate stanzas. Each stanza gets quotation marks; every non-final line gets a slash.")

                OutlinedTextField(
                    value = songTitle,
                    onValueChange = { songTitle = it; status = "" },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Song title") },
                    placeholder = { Text("Enter song title") }
                )

                Text("Lyrics", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it; status = "" },
                    modifier = Modifier.fillMaxWidth().height(240.dp),
                    placeholder = { Text("Paste lyrics here…") }
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        val pasted = readClipboard(context)
                        if (pasted.isNotBlank()) {
                            input = pasted
                            status = "Lyrics pasted from clipboard"
                        } else status = "Clipboard is empty"
                    }) { Text("Paste") }
                    OutlinedButton(onClick = { input = ""; output = ""; status = "" }) { Text("Clear") }
                }

                Button(
                    onClick = { formatAndCopy() },
                    enabled = input.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Format, Copy & Open Notes") }

                Text("Formatted Lyrics", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = output,
                    onValueChange = { output = it },
                    modifier = Modifier.fillMaxWidth().height(240.dp),
                    readOnly = true
                )

                Button(
                    onClick = {
                        copyToClipboard(context, output)
                        status = "Copied to clipboard"
                    },
                    enabled = output.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Copy Again") }

                if (status.isNotBlank()) {
                    Text(status, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}