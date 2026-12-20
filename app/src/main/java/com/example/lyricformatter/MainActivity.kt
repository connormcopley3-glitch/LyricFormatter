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

private fun escapeHtml(text: String): String {
    return text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;")
}

private fun openSamsungNotes(context: Context, songTitle: String, noteText: String) {
    // Send plain text for compatibility and HTML as an optional styled alternative.
    // Samsung Notes may choose to ignore the HTML styling depending on its version.
    val htmlText = "<html><body style=\"font-size:9pt; text-align:center; white-space:pre-wrap;\">" +
        escapeHtml(noteText) + "</body></html>"

    val notesIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, songTitle)
        putExtra(Intent.EXTRA_TITLE, songTitle)
        putExtra(Intent.EXTRA_TEXT, noteText)
        putExtra(Intent.EXTRA_HTML_TEXT, htmlText)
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
                putExtra(Intent.EXTRA_HTML_TEXT, htmlText)
            },
            "Send song to"
        )
        context.startActivity(shareIntent)
    }
}

fun formatLyrics(input: String): String {
    val normalized = input.replace("\r\n", "\n").replace("\r", "\n")
        // Remove square-bracketed labels and annotations, including the brackets.
        .replace(Regex("""\[[^\]]*]"""), "")
    val stanzas = normalized.split(Regex("\\n\\s*\\n"))
    return stanzas.mapNotNull { raw ->
        // Remove an existing stanza wrapper if formatted clipboard text is pasted again.
        val stanza = raw.trim().removeSurrounding("\"").trim()
        val lines = stanza.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) null else {
            val formatted = lines.mapIndexed { index, line ->
                val cleanLine = line.trim()
                if (index == lines.lastIndex) cleanLine.removeSuffix("/").trimEnd()
                else if (cleanLine.endsWith("/")) cleanLine else "$cleanLine /"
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

        // Handle both raw AZLyrics Markdown and clipboard plain-text conversions.
        // Some clipboard providers strip the Markdown link/bold syntax entirely.
        fun cleanHeaderText(value: String): String {
            return value.trim()
                .replace(Regex("""^#+\s*"""), "")
                .replace(Regex("""^\[\*\*|\*\*\]\([^)]*\)$"""), "")
                .replace("**", "")
                .trim()
        }

        val nonEmptyHeaderIndexes = normalizedLines.indices.filter { normalizedLines[it].isNotBlank() }
        val firstHeaderIndex = nonEmptyHeaderIndexes.firstOrNull() ?: -1
        var detectedArtist = ""
        var detectedSong = ""

        if (firstHeaderIndex >= 0) {
            val firstHeader = cleanHeaderText(normalizedLines[firstHeaderIndex])
            val artistCandidate = firstHeader
                .replace(Regex("""\s+Lyrics\s*$""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""\s+"""), " ")
                .trim()

            val secondHeaderIndex = nonEmptyHeaderIndexes.firstOrNull { it > firstHeaderIndex }
            if (artistCandidate.isNotBlank() &&
                firstHeader.contains("Lyrics", ignoreCase = true) &&
                secondHeaderIndex != null
            ) {
                val rawSongHeader = normalizedLines[secondHeaderIndex].trim()
                val songCandidate = rawSongHeader
                    .removePrefix("**").removeSuffix("**").trim()
                    .removePrefix("\"").removeSuffix("\"")
                    .removeSurrounding("'")
                    .removeSurrounding("“").removeSurrounding("”")
                    .trim()

                // The next non-empty line after an artist "Lyrics" heading is the song heading.
                if (songCandidate.isNotBlank()) {
                    detectedArtist = artistCandidate
                    detectedSong = songCandidate
                    normalizedLines[firstHeaderIndex] = ""
                    normalizedLines[secondHeaderIndex] = ""
                }
            }
        }

        val firstLyricLineIndex = normalizedLines.indexOfFirst { it.isNotBlank() }
        val firstLyricLine = normalizedLines.getOrNull(firstLyricLineIndex)?.trim().orEmpty()
        val autoTitle = if (detectedSong.isNotBlank() && detectedArtist.isNotBlank()) {
            "$detectedSong - $detectedArtist"
        } else {
            firstLyricLine
        }
        val noteTitle = manualTitle.ifEmpty { autoTitle }

        // If no artist/song pair was detected, retain first-line title fallback.
        if (!(detectedSong.isNotBlank() && detectedArtist.isNotBlank())) {
            if (manualTitle.isEmpty() && firstLyricLineIndex >= 0) {
                normalizedLines[firstLyricLineIndex] = ""
            }
        }
        val lyricsToFormat = normalizedLines.joinToString("\n").trim()

        val formatted = formatLyrics(lyricsToFormat)
        output = formatted
        if (noteTitle.isNotBlank()) {
            val noteText = formatted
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
                Text("Blank lines separate stanzas. Bracketed text is removed. Each stanza gets quotation marks; every non-final line gets a slash.")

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