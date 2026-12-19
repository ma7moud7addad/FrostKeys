// SPDX-License-Identifier: GPL-3.0-only

package com.macboard.keyboard.latin

import android.Manifest
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.ContentUris
import android.content.Context
import android.database.ContentObserver
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.text.InputType
import android.text.TextUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.inputmethod.EditorInfo
import android.webkit.MimeTypeMap
import android.widget.ImageView
import androidx.core.content.FileProvider
import androidx.core.content.edit
import androidx.core.view.isGone
import coil.load
import com.macboard.keyboard.compat.ClipboardManagerCompat
import com.macboard.keyboard.event.Event
import com.macboard.keyboard.event.HapticEvent
import com.macboard.keyboard.keyboard.KeyboardTypeface
import com.macboard.keyboard.keyboard.internal.KeyboardIconsSet
import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import com.macboard.keyboard.latin.common.ColorType
import com.macboard.keyboard.latin.common.Constants
import com.macboard.keyboard.latin.common.isValidNumber
import com.macboard.keyboard.latin.database.ClipboardDao
import com.macboard.keyboard.latin.databinding.ClipboardSuggestionBinding
import com.macboard.keyboard.latin.permissions.PermissionsUtil
import com.macboard.keyboard.latin.utils.InputTypeUtils
import com.macboard.keyboard.latin.utils.Log
import com.macboard.keyboard.latin.utils.ToolbarKey
import com.macboard.keyboard.latin.utils.prefs
import java.io.File
import java.security.MessageDigest
import java.util.ArrayDeque
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch

private fun hasPrimaryClipPayload(clipData: ClipData?): Boolean {
    val item = clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0) ?: return false
    return !item.text.isNullOrEmpty() || !item.htmlText.isNullOrEmpty()
            || item.uri != null || item.intent != null
}

class ClipboardHistoryManager(
        private val latinIME: LatinIME
) : ClipboardManager.OnPrimaryClipChangedListener {

    data class ClearHistoryUndoState internal constructor(
        val removedEntries: List<Pair<Int, ClipboardHistoryEntry>>,
        val previousPrimaryClip: ClipData?
    ) {
        val hasUndoableContent: Boolean
            get() = removedEntries.isNotEmpty() || hasPrimaryClipPayload(previousPrimaryClip)
    }

    private lateinit var clipboardManager: ClipboardManager
    private var clipboardSuggestionView: View? = null
    private var clipboardDao: ClipboardDao? = null
    private var screenshotObserver: ContentObserver? = null
    private var lastProcessedImageUri: String? = null
    private val processedScreenshotUris = ArrayDeque<String>()
    private val screenshotInFlightUris = mutableSetOf<String>()
    private val inaccessibleImageClipUris = mutableSetOf<String>()
    @Volatile
    private var latestImageSuggestion: RecentClip.Image? = null
    @Volatile
    private var temporaryPrimaryClip = false
    @Volatile
    private var temporaryPrimaryClipTimestamp: Long? = null
    @Volatile
    private var temporarySensitivePrimaryClip = false

    fun onCreate() {
        clipboardManager = latinIME.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboardManager.addPrimaryClipChangedListener(this)
        clipboardDao = ClipboardDao.getInstance(latinIME)
        restoreProcessedScreenshotUris()
        dismissedClipTimestamp = latinIME.prefs().getLong(PREF_DISMISSED_CLIP_TIMESTAMP, 0L)
        dismissedClipContent = latinIME.prefs().getString(PREF_DISMISSED_CLIP_CONTENT, null)
        if (latinIME.mSettings.current.mClipboardHistoryEnabled)
            fetchPrimaryClip()
        syncScreenshotObserver()
    }

    fun onDestroy() {
        clipboardManager.removePrimaryClipChangedListener(this)
        unregisterScreenshotObserver()
    }

    private fun syncScreenshotObserver() {
        if (shouldObserveScreenshots()) registerScreenshotObserver()
        else unregisterScreenshotObserver()
    }

    private fun shouldObserveScreenshots(): Boolean {
        val settings = latinIME.mSettings.current
        return settings.mClipboardHistoryEnabled
                && settings.mShowScreenshotsInClipboard
                && hasScreenshotFolderAccess()
    }

    private fun hasScreenshotFolderAccess(): Boolean {
        val uriStr = latinIME.prefs().getString(PREF_SCREENSHOTS_FOLDER_URI, null) ?: return false
        val uri = Uri.parse(uriStr)
        return try {
            latinIME.contentResolver.persistedUriPermissions.any {
                it.uri == uri && it.isReadPermission
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun registerScreenshotObserver() {
        if (screenshotObserver != null) return
        
        screenshotObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                super.onChange(selfChange)
                onScreenshotMediaChanged()
            }

            override fun onChange(selfChange: Boolean, uri: Uri?) {
                super.onChange(selfChange, uri)
                onScreenshotMediaChanged()
            }

            @androidx.annotation.RequiresApi(Build.VERSION_CODES.R)
            override fun onChange(selfChange: Boolean, uris: Collection<Uri>, flags: Int) {
                super.onChange(selfChange, uris, flags)
                onScreenshotMediaChanged()
            }
        }
        
        try {
            latinIME.contentResolver.registerContentObserver(
                imageCollectionUri(),
                true,
                screenshotObserver!!
            )
        } catch (e: Exception) {
            Log.e("ClipboardHistoryManager", "Failed to register screenshot content observer", e)
        }
    }

    private fun unregisterScreenshotObserver() {
        screenshotObserver?.let {
            try {
                latinIME.contentResolver.unregisterContentObserver(it)
            } catch (e: Exception) {
                Log.e("ClipboardHistoryManager", "Failed to unregister screenshot observer", e)
            }
            screenshotObserver = null
        }
    }

    private fun onScreenshotMediaChanged() {
        if (!shouldObserveScreenshots()) {
            syncScreenshotObserver()
            return
        }
        checkForNewScreenshot()
    }

    private fun checkForNewScreenshot() {
        GlobalScope.launch(Dispatchers.IO) {
            try {
                if (!shouldObserveScreenshots()) return@launch
                val dao = clipboardDao
                var processedAny = false

                for (screenshot in queryRecentScreenshots().asReversed()) {
                    val uriString = screenshot.uri.toString()
                    if (!claimScreenshotUri(uriString)) continue

                    var processed = false
                    try {
                        val timeStamp = System.currentTimeMillis()
                        val imageClip = RecentClip.Image(
                            uri = screenshot.uri,
                            mimeType = normalizeImageMimeType(screenshot.mimeType).mimeType,
                            label = imageInsertLabel(),
                            timeStamp = timeStamp
                        )

                        val cachedUri = cacheImageClip(imageClip)
                        if (cachedUri != null && dao != null) {
                            dao.addClip(
                                timeStamp,
                                false,
                                encodeImageHistoryClip(cachedUri, imageClip.mimeType, imageClip.label)
                            )
                            rememberImageSuggestion(imageClip.copy(uri = cachedUri))
                            processed = true
                            processedAny = true
                        }
                    } catch (e: Exception) {
                        Log.e("ClipboardHistoryManager", "Failed processing screenshot $uriString", e)
                    } finally {
                        completeScreenshotUri(uriString, screenshot.dateAdded, processed)
                    }
                }

                if (processedAny) {
                    refreshClipboardSuggestion()
                }
            } catch (e: Exception) {
                Log.e("ClipboardHistoryManager", "Failed checking for new screenshot", e)
            }
        }
    }

    private data class ScreenshotMedia(
        val uri: Uri,
        val mimeType: String,
        val dateAdded: Long
    )

    private fun queryRecentScreenshotsFromSaf(treeUri: Uri): List<ScreenshotMedia> {
        val screenshots = mutableListOf<ScreenshotMedia>()
        val recentSinceMillis = System.currentTimeMillis() - (SCREENSHOT_RECENT_WINDOW_SECONDS * 1000L)
        try {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED
            )

            var newestDocId: String? = null
            var newestMimeType: String? = null
            var newestLastModified = 0L

            latinIME.contentResolver.query(
                childrenUri,
                projection,
                null,
                null,
                null
            )?.use { cursor ->
                val idIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val dateIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                if (idIndex == -1 || mimeIndex == -1 || dateIndex == -1) return emptyList()

                while (cursor.moveToNext()) {
                    val name = if (nameIndex != -1) cursor.getString(nameIndex) else null
                    if (name != null && (name.startsWith(".") || name.contains(".pending", ignoreCase = true))) {
                        continue
                    }
                    val childDocId = cursor.getString(idIndex) ?: continue
                    if (childDocId.contains("/.") || childDocId.contains(".pending", ignoreCase = true)) {
                        continue
                    }
                    val lastModified = cursor.getLong(dateIndex)
                    val mime = cursor.getString(mimeIndex)
                    if (mime != null && ClipDescription.compareMimeTypes(mime, "image/*")) {
                        if (lastModified > newestLastModified) {
                            newestLastModified = lastModified
                            newestDocId = childDocId
                            newestMimeType = mime
                        }
                    }
                }
            }

            if (newestDocId != null && newestLastModified >= recentSinceMillis) {
                val documentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, newestDocId)
                screenshots.add(
                    ScreenshotMedia(
                        uri = documentUri,
                        mimeType = normalizeImageMimeType(newestMimeType ?: "image/png").mimeType,
                        dateAdded = newestLastModified / 1000L
                    )
                )
            }
        } catch (e: Exception) {
            Log.e("ClipboardHistoryManager", "Failed querying screenshots from SAF", e)
        }
        return screenshots
    }

    private fun queryRecentScreenshots(): List<ScreenshotMedia> {
        val folderUriStr = latinIME.prefs().getString(PREF_SCREENSHOTS_FOLDER_URI, null)
        if (folderUriStr == null) return emptyList()
        return queryRecentScreenshotsFromSaf(Uri.parse(folderUriStr))
    }
    private fun imageCollectionUri(): Uri {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
    }

    private fun screenshotSelection(recentSinceSeconds: Long): Pair<String, Array<String>> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val pathSelection = SCREENSHOT_RELATIVE_PATHS.joinToString(" OR ") {
                "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?"
            }
            val selection = "($pathSelection) AND ${MediaStore.Images.Media.DATE_ADDED} >= ? " +
                    "AND ${MediaStore.Images.Media.MIME_TYPE} LIKE ? " +
                    "AND ${MediaStore.Images.Media.IS_PENDING} = 0"
            val args = SCREENSHOT_RELATIVE_PATHS.map { "$it%" } +
                    listOf(recentSinceSeconds.toString(), "image/%")
            selection to args.toTypedArray()
        } else {
            @Suppress("DEPRECATION")
            val pathSelection = screenshotAbsoluteDirectoryPrefixes().joinToString(" OR ") {
                "${MediaStore.Images.Media.DATA} LIKE ?"
            }
            @Suppress("DEPRECATION")
            val selection = "($pathSelection) AND ${MediaStore.Images.Media.DATE_ADDED} >= ? " +
                    "AND ${MediaStore.Images.Media.MIME_TYPE} LIKE ?"
            val args = screenshotAbsoluteDirectoryPrefixes().map { "$it%" } +
                    listOf(recentSinceSeconds.toString(), "image/%")
            selection to args.toTypedArray()
        }
    }

    private fun isScreenshotPath(path: String?): Boolean {
        val normalizedPath = path?.replace('\\', '/') ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            SCREENSHOT_RELATIVE_PATHS.any { normalizedPath.startsWith(it, ignoreCase = true) }
        } else {
            screenshotAbsoluteDirectoryPrefixes()
                .map { it.replace('\\', '/') }
                .any { normalizedPath.startsWith(it, ignoreCase = true) }
        }
    }

    private fun screenshotAbsoluteDirectoryPrefixes(): List<String> {
        @Suppress("DEPRECATION")
        val root = Environment.getExternalStorageDirectory()
        @Suppress("DEPRECATION")
        return listOf(
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Screenshots"),
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM), "Screenshots"),
            File(root, "Screenshots")
        ).map { it.absolutePath.trimEnd('/', '\\') + File.separator }
    }

    private fun claimScreenshotUri(uriString: String): Boolean = synchronized(this) {
        if (processedScreenshotUris.contains(uriString)
            || uriString == lastProcessedImageUri
            || screenshotInFlightUris.contains(uriString)
        ) {
            false
        } else {
            screenshotInFlightUris.add(uriString)
            true
        }
    }

    private fun completeScreenshotUri(uriString: String, dateAdded: Long, processed: Boolean) {
        val processedSnapshot = synchronized(this) {
            if (processed) rememberProcessedScreenshotUriLocked(uriString)
            screenshotInFlightUris.remove(uriString)
            if (processed) processedScreenshotUris.toList() else null
        }
        if (processedSnapshot != null) {
            persistProcessedScreenshotUris(processedSnapshot, uriString, dateAdded)
        }
    }

    private fun restoreProcessedScreenshotUris() {
        synchronized(this) {
            if (processedScreenshotUris.isNotEmpty()) return

            val persistedUris = latinIME.prefs()
                .getString(PREF_PROCESSED_SCREENSHOT_MEDIA_URIS, null)
                ?.lineSequence()
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.toList()
                .orEmpty()
            val migratedUri = latinIME.prefs().getString(PREF_LAST_SCREENSHOT_MEDIA_URI, null)
                ?.takeIf { it.isNotBlank() && it !in persistedUris }

            (persistedUris + listOfNotNull(migratedUri))
                .takeLast(MAX_PROCESSED_SCREENSHOT_URIS)
                .forEach { processedScreenshotUris.addLast(it) }
            lastProcessedImageUri = processedScreenshotUris.lastOrNull()
        }
    }

    private fun rememberProcessedScreenshotUriLocked(uriString: String) {
        processedScreenshotUris.remove(uriString)
        processedScreenshotUris.addLast(uriString)
        while (processedScreenshotUris.size > MAX_PROCESSED_SCREENSHOT_URIS) {
            processedScreenshotUris.removeFirst()
        }
        lastProcessedImageUri = uriString
    }

    private fun persistProcessedScreenshotUris(
        processedUris: List<String>,
        latestUri: String,
        dateAdded: Long
    ) {
        latinIME.prefs().edit {
            putString(PREF_PROCESSED_SCREENSHOT_MEDIA_URIS, processedUris.joinToString("\n"))
            putString(PREF_LAST_SCREENSHOT_MEDIA_URI, latestUri)
            putLong(PREF_LAST_SCREENSHOT_DATE_ADDED, dateAdded)
        }
    }

    override fun onPrimaryClipChanged() {
        val clipData = clipboardManager.primaryClip
        if (isTemporaryFallbackClip(clipData)) return
        temporarySensitivePrimaryClip = false
        temporaryPrimaryClipTimestamp = null
        dontShowCurrentSuggestion = false
        // Make sure we read clipboard history content only if history settings is set.
        if (latinIME.mSettings.current.mClipboardHistoryEnabled) {
            fetchPrimaryClip(clipChanged = true)
        }
        refreshClipboardSuggestion()
    }

    fun updatePrimaryClip() {
        syncScreenshotObserver()
        if (shouldObserveScreenshots()) {
            checkForNewScreenshot()
        }
        if (latinIME.mSettings.current.mClipboardHistoryEnabled) {
            fetchPrimaryClip()
        }
    }

    private fun fetchPrimaryClip(clipChanged: Boolean = false) {
        if (temporaryPrimaryClip) return
        try {
            val clipData = clipboardManager.primaryClip ?: run {
                if (clipChanged) latestImageSuggestion = null
                return
            }
            if (isTemporaryFallbackClip(clipData)) return
            if (clipData.itemCount == 0) {
                if (clipChanged) latestImageSuggestion = null
                return
            }
            // Sensitive clips may be shown as a temporary suggestion, but must never enter
            // the persistent clipboard history database.
            if (temporarySensitivePrimaryClip
                || ClipboardManagerCompat.getClipSensitivity(clipData.description) == true) {
                return
            }
            val timeStamp = ClipboardManagerCompat.getClipTimestamp(clipData)
            if (latinIME.mSettings.current.mShowScreenshotsInClipboard) {
                recentImageClip(clipData)?.let { imageClip ->
                    val cachedUri = cacheImageClip(imageClip) ?: return
                    clipboardDao?.addClip(timeStamp, false, encodeImageHistoryClip(cachedUri, imageClip.mimeType, imageClip.label))
                    rememberImageSuggestion(imageClip.copy(uri = cachedUri))
                    return
                }
            }
            if (shouldReplaceLatestImageSuggestion(timeStamp, clipChanged)) {
                latestImageSuggestion = null
            }
            if (clipData.description?.hasMimeType("text/*") == false) return
            clipData.getItemAt(0)?.let { clipItem ->
                val content = clipItem.coerceToText(latinIME)
                if (TextUtils.isEmpty(content)) return
                clipboardDao?.addClip(timeStamp, false, content.toString())
            }
        } catch (e: Exception) {
            Log.e("ClipboardHistoryManager", "Failed to fetch primary clip safely", e)
        }
    }

    private fun refreshClipboardSuggestion() {
        latinIME.mHandler.post {
            if (latinIME.isInputViewShown && latinIME.hasSuggestionStripView()) {
                latinIME.setNeutralSuggestionStrip()
            }
        }
    }

    fun toggleClipPinned(id: Long) {
        clipboardDao?.togglePinned(id)
    }

    fun clearHistory() {
        clipboardDao?.clearNonPinned()
        ClipboardManagerCompat.clearPrimaryClip(clipboardManager)
        removeClipboardSuggestion()
    }

    fun clearHistoryForUndo(): ClearHistoryUndoState {
        val previousPrimaryClip = clipboardManager.primaryClip
        val removedEntries = clipboardDao?.clearNonPinnedForUndo().orEmpty()
        ClipboardManagerCompat.clearPrimaryClip(clipboardManager)
        removeClipboardSuggestion()
        return ClearHistoryUndoState(removedEntries, previousPrimaryClip)
    }

    fun restoreClearedHistory(state: ClearHistoryUndoState) {
        clipboardDao?.let { dao ->
            state.removedEntries.forEach { (position, entry) ->
                dao.restoreClip(entry, position)
            }
        }

        val previousClip = state.previousPrimaryClip
        val currentClip = clipboardManager.primaryClip
        if (previousClip != null && hasPrimaryClipPayload(previousClip)
            && !hasPrimaryClipPayload(currentClip)
        ) {
            temporaryPrimaryClip = true
            temporaryPrimaryClipTimestamp = null
            try {
                clipboardManager.setPrimaryClip(previousClip)
            } catch (e: Exception) {
                Log.e("ClipboardHistoryManager", "Could not restore primary clip after clearing history", e)
            } finally {
                temporaryPrimaryClip = false
                temporaryPrimaryClipTimestamp = runCatching {
                    clipboardManager.primaryClip?.let { ClipboardManagerCompat.getClipTimestamp(it) }
                }.getOrNull()
            }
        }
        refreshClipboardSuggestion()
    }

    fun discardClearedHistory(state: ClearHistoryUndoState) {
        clipboardDao?.discardCachedImageFiles(state.removedEntries.map { it.second })
    }

    fun canRemove(index: Int) = clipboardDao?.isPinned(index) == false

    fun removeEntry(index: Int): ClipboardHistoryEntry? {
        return if (canRemove(index))
            clipboardDao?.deleteClipAt(index)
        else null
    }

    fun restoreEntry(entry: ClipboardHistoryEntry, index: Int): Int {
        return clipboardDao?.restoreClip(entry, index) ?: -1
    }

    fun sortHistoryEntries() {
        clipboardDao?.sort()
    }

    // We do not want to update history while user is visualizing it, so we check retention only
    // when history is about to be shown
    fun prepareClipboardHistory() = clipboardDao?.clearOldClips(true)

    fun getHistorySize() = clipboardDao?.count() ?: 0

    fun getHistoryEntry(position: Int) = clipboardDao?.getAt(position)

    fun getHistoryEntryContent(id: Long) = clipboardDao?.get(id)

    fun setHistoryChangeListener(listener: ClipboardDao.Listener?) {
        clipboardDao?.listener = listener
    }

    fun retrieveClipboardContent(): CharSequence {
        val clipData = clipboardManager.primaryClip ?: return ""
        if (clipData.itemCount == 0) return ""
        return clipData.getItemAt(0)?.coerceToText(latinIME) ?: ""
    }

    fun getPrimaryClipIfText(): String? {
        val clipData = clipboardManager.primaryClip ?: return null
        if (isTemporaryFallbackClip(clipData) || clipData.itemCount == 0) return null
        val clipItem = clipData.getItemAt(0) ?: return null
        return if (clipData.description?.hasMimeType("text/*") == true)
            clipItem.coerceToText(latinIME).toString().takeIf { it.isNotEmpty() }
        else null
    }

    private fun isClipSensitive(inputType: Int): Boolean {
        if (temporarySensitivePrimaryClip) return true
        ClipboardManagerCompat.getClipSensitivity(clipboardManager.primaryClip?.description)?.let { return it }
        return InputTypeUtils.isPasswordInputType(inputType)
    }

    /** Publishes a sensitive clip for this keyboard session without persisting it in history. */
    fun setSecurePrimaryClip(text: String) {
        if (text.isEmpty()) return
        temporaryPrimaryClip = true
        temporarySensitivePrimaryClip = true
        try {
            val clip = ClipData.newPlainText("SecureData", text)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val extras = android.os.PersistableBundle()
                extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                clip.description.extras = extras
            }
            clipboardManager.setPrimaryClip(clip)
        } catch (e: Exception) {
            temporarySensitivePrimaryClip = false
            Log.e("ClipboardHistoryManager", "Failed to publish secure clipboard suggestion", e)
            return
        } finally {
            temporaryPrimaryClip = false
        }
        temporaryPrimaryClipTimestamp = runCatching {
            clipboardManager.primaryClip?.let { ClipboardManagerCompat.getClipTimestamp(it) }
        }.getOrNull()
        refreshClipboardSuggestion()
    }

    private sealed class RecentClip(open val timeStamp: Long) {
        data class Text(val content: CharSequence, override val timeStamp: Long) : RecentClip(timeStamp)
        data class Image(
            val uri: Uri,
            val mimeType: String,
            val label: String,
            override val timeStamp: Long
        ) : RecentClip(timeStamp)
    }

    private fun isClipDismissed(clip: RecentClip): Boolean {
        if (dismissedClipTimestamp != 0L && clip.timeStamp <= dismissedClipTimestamp) {
            val dismissedContent = dismissedClipContent ?: return true
            return when (clip) {
                is RecentClip.Text -> clip.content.toString() == dismissedContent
                is RecentClip.Image -> clip.uri.toString() == dismissedContent
            }
        }
        return false
    }

    private fun markClipDismissed(clip: RecentClip) {
        dontShowCurrentSuggestion = true
        dismissedClipTimestamp = clip.timeStamp
        dismissedClipContent = when (clip) {
            is RecentClip.Text -> clip.content.toString()
            is RecentClip.Image -> clip.uri.toString()
        }
        latinIME.prefs().edit().apply {
            putLong(PREF_DISMISSED_CLIP_TIMESTAMP, dismissedClipTimestamp)
            putString(PREF_DISMISSED_CLIP_CONTENT, dismissedClipContent)
            apply()
        }
    }

    private fun ClipDescription.imageMimeType(): String? {
        for (i in 0 until mimeTypeCount) {
            val mimeType = getMimeType(i)
            if (ClipDescription.compareMimeTypes(mimeType, "image/*")) return mimeType
        }
        return null
    }

    private fun recentImageClip(clipData: android.content.ClipData): RecentClip.Image? {
        if (clipData.itemCount == 0) return null
        val uri = clipData.imageUri() ?: return null
        val description = clipData.description
        val descriptionMimeType = description?.imageMimeType()
            ?.takeUnless { it == "image/*" }
        val resolverMimeType = latinIME.contentResolver.getType(uri)
            ?.takeIf { ClipDescription.compareMimeTypes(it, "image/*") }
        val mimeType = descriptionMimeType ?: resolverMimeType ?: description?.imageMimeType()
            ?: return null
        val labelText = description?.label?.toString().orEmpty()
        val uriText = uri.toString()
        val label = if (
            labelText.contains("screenshot", ignoreCase = true)
            || uriText.contains("screenshot", ignoreCase = true)
        ) {
            imageInsertLabel()
        } else {
            "Image"
        }
        return RecentClip.Image(uri, normalizeImageMimeType(mimeType).mimeType, label, ClipboardManagerCompat.getClipTimestamp(clipData))
    }

    private fun imageInsertLabel(): String = if (latinIME.isArabicKeyboard()) "أدرج" else "Insert"

    private fun localizedImageLabel(label: String): String = if (
        label.equals("Screenshot", ignoreCase = true)
        || label == "Insert"
        || label == "أدرج"
    ) imageInsertLabel() else label

    private fun rememberImageSuggestion(clip: RecentClip.Image) {
        latestImageSuggestion = clip
        dontShowCurrentSuggestion = false
    }

    private fun shouldReplaceLatestImageSuggestion(timeStamp: Long, clipChanged: Boolean): Boolean {
        val imageClip = latestImageSuggestion ?: return true
        return clipChanged || timeStamp >= imageClip.timeStamp
    }

    private fun latestRecentImageSuggestion(inputType: Int): RecentClip.Image? {
        if (!latinIME.mSettings.current.mShowScreenshotsInClipboard) {
            latestImageSuggestion = null
            return null
        }
        if (InputTypeUtils.isPasswordInputType(inputType) || InputTypeUtils.isNumberInputType(inputType)) {
            return null
        }
        val imageClip = latestImageSuggestion ?: return null
        if (System.currentTimeMillis() - imageClip.timeStamp > RECENT_TIME_MILLIS) {
            latestImageSuggestion = null
            return null
        }
        return imageClip
    }

    private fun android.content.ClipData.imageUri(): Uri? {
        for (i in 0 until itemCount) {
            val item = getItemAt(i) ?: continue
            item.uri?.let { return it }
            item.intent?.data?.let { return it }
        }
        return null
    }

    private fun recentClip(editorInfo: EditorInfo?): RecentClip? {
        val inputType = editorInfo?.inputType ?: InputType.TYPE_NULL
        latestRecentImageSuggestion(inputType)?.let { imageClip ->
            if (!isClipDismissed(imageClip)) return imageClip
        }
        val clipData = clipboardManager.primaryClip ?: return null
        if (clipData.itemCount == 0) return null
        val description = clipData.description ?: return null
        val timeStamp = ClipboardManagerCompat.getClipTimestamp(clipData)
        if (System.currentTimeMillis() - timeStamp > RECENT_TIME_MILLIS) return null

        if (latinIME.mSettings.current.mShowScreenshotsInClipboard) recentImageClip(clipData)?.let { imageClip ->
            if (InputTypeUtils.isPasswordInputType(inputType) || InputTypeUtils.isNumberInputType(inputType)) {
                return null
            }
            if (!isClipDismissed(imageClip)) return imageClip
            return null
        }

        if (!description.hasMimeType("text/*")) return null
        val content = clipData.getItemAt(0)?.coerceToText(latinIME) ?: return null
        if (TextUtils.isEmpty(content)) return null
        if (InputTypeUtils.isNumberInputType(inputType) && !content.isValidNumber()) return null
        val textClip = RecentClip.Text(content, timeStamp)
        if (isClipDismissed(textClip)) return null
        return textClip
    }

    fun getClipboardSuggestionView(editorInfo: EditorInfo?, parent: ViewGroup?): View? {
        // maybe no need to create a new view
        // but a cache has to consider a few possible changes, so better don't implement without need
        clipboardSuggestionView = null

        // get the content, or return null
        if (!latinIME.mSettings.current.mSuggestClipboardContent) return null
        if (dontShowCurrentSuggestion) return null
        if (parent == null) return null
        val clip = recentClip(editorInfo) ?: return null
        if (isClipDismissed(clip)) return null
        val inputType = editorInfo?.inputType ?: InputType.TYPE_NULL

        // Check if the keyboard is initialized before trying to access its icons set
        val keyboard = latinIME.mKeyboardSwitcher.keyboard ?: return null

        // create the view
        val binding = ClipboardSuggestionBinding.inflate(LayoutInflater.from(latinIME), parent, false)
        val chipRoot = binding.root
        val textView = binding.clipboardSuggestionText
        val preview = binding.clipboardSuggestionPreview
        KeyboardTypeface.applyToTextView(textView)
        val density = latinIME.resources.displayMetrics.density

        // Reset any stale visual/animation state before binding.
        resetClipboardChipState(chipRoot)
        // Suppress Android's default click/long-click sound effects on the chip; normal single-tap
        // paste invokes AudioAndHapticFeedbackManager explicitly, while swipe/long-press dismiss is silent.
        chipRoot.isSoundEffectsEnabled = false

        var isDismissing = false

        val pasteClick: View.OnClickListener = when (clip) {
            is RecentClip.Text -> {
                preview.isGone = true
                val rawText = if (isClipSensitive(inputType)) "•".repeat(clip.content.length) else clip.content
                textView.text = rawText.take(40) // Limit display characters for clean pill sizing
                textView.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, null, null)
                val horizontalPad = (14f * density).toInt()
                textView.setPaddingRelative(horizontalPad, 0, horizontalPad, 0)
                View.OnClickListener {
                    if (isDismissing) return@OnClickListener
                    markClipDismissed(clip)
                    latinIME.onTextInput(clip.content.toString())
                    AudioAndHapticFeedbackManager.getInstance().performHapticAndAudioFeedback(KeyCode.NOT_SPECIFIED, it, HapticEvent.KEY_PRESS)
                    chipRoot.isGone = true
                }
            }
            is RecentClip.Image -> {
                textView.text = localizedImageLabel(clip.label).take(40)
                textView.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, null, null)
                textView.setPaddingRelative((8f * density).toInt(), 0, (14f * density).toInt(), 0)
                preview.isGone = false
                preview.configureRoundedPreview(6f * density)
                preview.load(clip.uri)
                View.OnClickListener {
                    if (isDismissing) return@OnClickListener
                    markClipDismissed(clip)
                    pasteImageClip(clip, chipRoot, it)
                }
            }
        }

        val dismissChipSilent: () -> Unit = {
            // Intentionally silent: zero audio feedback on swipe or long-press dismissal.
            markClipDismissed(clip)
            removeClipboardSuggestion()
        }

        chipRoot.setOnClickListener(pasteClick)
        installClipboardChipDismissGestures(
            chipView = chipRoot,
            isDismissing = { isDismissing },
            setDismissing = { isDismissing = it },
            onDismissSilent = dismissChipSilent
        )

        val colors = latinIME.mSettings.current.mColors
        textView.setTextColor(colors.get(ColorType.KEY_TEXT))
        colors.setBackground(chipRoot, ColorType.CLIPBOARD_SUGGESTION_BACKGROUND)

        clipboardSuggestionView = chipRoot
        return clipboardSuggestionView
    }

    private fun resetClipboardChipState(view: View) {
        view.animate().cancel()
        view.translationX = 0f
        view.translationY = 0f
        view.alpha = 1f
        view.scaleX = 1f
        view.scaleY = 1f
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun installClipboardChipDismissGestures(
        chipView: View,
        isDismissing: () -> Boolean,
        setDismissing: (Boolean) -> Unit,
        onDismissSilent: () -> Unit
    ) {
        val density = chipView.resources.displayMetrics.density
        val thresholdPx = ClipboardSuggestionGestureHelper.SWIPE_DISMISS_THRESHOLD_DP * density
        val minFlingVelocityPxPerSec =
            ClipboardSuggestionGestureHelper.FLING_DISMISS_VELOCITY_DP_PER_SEC * density
        val touchSlopPx = android.view.ViewConfiguration.get(chipView.context).scaledTouchSlop.toFloat()
        val fastOutLinearIn = android.view.animation.PathInterpolator(0.4f, 0f, 1f, 1f)
        val decelerate = android.view.animation.DecelerateInterpolator()

        var downRawX = 0f
        var downRawY = 0f
        var activeAxis = ClipboardSuggestionGestureHelper.DragAxis.NONE
        var velocityTracker: android.view.VelocityTracker? = null

        fun recycleVelocityTracker() {
            velocityTracker?.recycle()
            velocityTracker = null
        }

        fun addScreenMovement(ev: android.view.MotionEvent) {
            val vt = velocityTracker ?: return
            val screenEv = android.view.MotionEvent.obtain(ev)
            screenEv.setLocation(ev.rawX, ev.rawY)
            vt.addMovement(screenEv)
            screenEv.recycle()
        }

        fun animateSnapBack(v: View) {
            v.animate().cancel()
            v.animate()
                .translationX(0f)
                .translationY(0f)
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(ClipboardSuggestionGestureHelper.SNAP_BACK_DURATION_MS)
                .setInterpolator(decelerate)
                .start()
        }

        fun animateSwipeExit(v: View, axis: ClipboardSuggestionGestureHelper.DragAxis, dx: Float, vx: Float) {
            if (isDismissing()) return
            setDismissing(true)
            v.isPressed = false
            val chipWidth = v.width.takeIf { it > 0 }?.toFloat() ?: (120f * density)
            val stripHeight = (v.parent as? View)?.height?.takeIf { it > 0 }?.toFloat() ?: (40f * density)
            val target = ClipboardSuggestionGestureHelper.computeExitTarget(
                axis = axis,
                dx = dx,
                velocityX = vx,
                chipWidthPx = chipWidth,
                stripHeightPx = stripHeight
            )
            v.animate().cancel()
            v.animate()
                .translationX(target.translationX)
                .translationY(target.translationY)
                .alpha(0f)
                .scaleX(ClipboardSuggestionGestureHelper.EXIT_SCALE)
                .scaleY(ClipboardSuggestionGestureHelper.EXIT_SCALE)
                .setDuration(ClipboardSuggestionGestureHelper.SWIPE_EXIT_DURATION_MS)
                .setInterpolator(fastOutLinearIn)
                .withEndAction { onDismissSilent() }
                .start()
        }

        chipView.setOnLongClickListener { v ->
            if (isDismissing() || activeAxis != ClipboardSuggestionGestureHelper.DragAxis.NONE) {
                return@setOnLongClickListener true
            }
            setDismissing(true)
            recycleVelocityTracker()
            v.isPressed = false
            v.animate().cancel()
            v.animate()
                .scaleX(ClipboardSuggestionGestureHelper.LONG_PRESS_EXIT_SCALE)
                .scaleY(ClipboardSuggestionGestureHelper.LONG_PRESS_EXIT_SCALE)
                .alpha(0f)
                .setDuration(ClipboardSuggestionGestureHelper.LONG_PRESS_EXIT_DURATION_MS)
                .setInterpolator(fastOutLinearIn)
                .withEndAction { onDismissSilent() }
                .start()
            true
        }

        chipView.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit

            override fun onViewDetachedFromWindow(v: View) {
                recycleVelocityTracker()
                activeAxis = ClipboardSuggestionGestureHelper.DragAxis.NONE
                setDismissing(false)
                resetClipboardChipState(v)
            }
        })

        chipView.setOnTouchListener { v, ev ->
            if (isDismissing()) return@setOnTouchListener true
            when (ev.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    v.animate().cancel()
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    activeAxis = ClipboardSuggestionGestureHelper.DragAxis.NONE
                    recycleVelocityTracker()
                    velocityTracker = android.view.VelocityTracker.obtain()
                    addScreenMovement(ev)
                    false
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    addScreenMovement(ev)
                    val dx = ev.rawX - downRawX
                    val dy = ev.rawY - downRawY
                    if (activeAxis == ClipboardSuggestionGestureHelper.DragAxis.NONE) {
                        val classified = ClipboardSuggestionGestureHelper.classifyDragAxis(dx, dy, touchSlopPx)
                        if (classified != ClipboardSuggestionGestureHelper.DragAxis.NONE) {
                            activeAxis = classified
                            v.cancelLongPress()
                            v.isPressed = false
                            if (classified == ClipboardSuggestionGestureHelper.DragAxis.HORIZONTAL ||
                                classified == ClipboardSuggestionGestureHelper.DragAxis.UP
                            ) {
                                v.parent?.requestDisallowInterceptTouchEvent(true)
                            }
                        }
                    }

                    when (activeAxis) {
                        ClipboardSuggestionGestureHelper.DragAxis.HORIZONTAL,
                        ClipboardSuggestionGestureHelper.DragAxis.UP -> {
                            val visual = ClipboardSuggestionGestureHelper.computeDragVisualState(
                                axis = activeAxis,
                                dx = dx,
                                dy = dy,
                                dismissThresholdPx = thresholdPx
                            )
                            v.translationX = visual.translationX
                            v.translationY = visual.translationY
                            v.alpha = visual.alpha
                            v.scaleX = visual.scale
                            v.scaleY = visual.scale
                            true
                        }
                        ClipboardSuggestionGestureHelper.DragAxis.DOWN_PASSTHROUGH,
                        ClipboardSuggestionGestureHelper.DragAxis.NONE -> false
                    }
                }
                android.view.MotionEvent.ACTION_UP -> {
                    val axis = activeAxis
                    activeAxis = ClipboardSuggestionGestureHelper.DragAxis.NONE
                    val dx = ev.rawX - downRawX
                    val dy = ev.rawY - downRawY
                    var vx = 0f
                    var vy = 0f
                    velocityTracker?.let { vt ->
                        addScreenMovement(ev)
                        vt.computeCurrentVelocity(1000)
                        vx = vt.xVelocity
                        vy = vt.yVelocity
                    }
                    recycleVelocityTracker()
                    v.parent?.requestDisallowInterceptTouchEvent(false)

                    when (axis) {
                        ClipboardSuggestionGestureHelper.DragAxis.HORIZONTAL,
                        ClipboardSuggestionGestureHelper.DragAxis.UP -> {
                            v.isPressed = false
                            val commit = ClipboardSuggestionGestureHelper.shouldCommitDismiss(
                                axis = axis,
                                dx = dx,
                                dy = dy,
                                velocityX = vx,
                                velocityY = vy,
                                thresholdPx = thresholdPx,
                                minFlingVelocityPxPerSec = minFlingVelocityPxPerSec
                            )
                            if (commit) {
                                animateSwipeExit(v, axis, dx, vx)
                            } else {
                                animateSnapBack(v)
                            }
                            true
                        }
                        ClipboardSuggestionGestureHelper.DragAxis.DOWN_PASSTHROUGH -> {
                            // Suppress tap/paste when the user swiped downward toward Hide-keyboard-by-swipe.
                            v.isPressed = false
                            true
                        }
                        ClipboardSuggestionGestureHelper.DragAxis.NONE -> false
                    }
                }
                android.view.MotionEvent.ACTION_CANCEL -> {
                    val axis = activeAxis
                    activeAxis = ClipboardSuggestionGestureHelper.DragAxis.NONE
                    recycleVelocityTracker()
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    if (!isDismissing() && (axis == ClipboardSuggestionGestureHelper.DragAxis.HORIZONTAL ||
                            axis == ClipboardSuggestionGestureHelper.DragAxis.UP)
                    ) {
                        animateSnapBack(v)
                    }
                    false
                }
                else -> false
            }
        }
    }

    private fun ImageView.configureRoundedPreview(cornerRadiusPx: Float) {
        scaleType = ImageView.ScaleType.CENTER_CROP
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, cornerRadiusPx)
            }
        }
        clipToOutline = true
    }

    private fun pasteImageClip(clip: RecentClip.Image, chipView: View, feedbackView: View) {
        val cachedUri = cacheImageClip(clip) ?: return
        dontShowCurrentSuggestion = true
        val pasted = pasteImageWithFallback(cachedUri, clip.label, clip.mimeType)
        AudioAndHapticFeedbackManager.getInstance().performHapticAndAudioFeedback(KeyCode.NOT_SPECIFIED, feedbackView, HapticEvent.KEY_PRESS)
        if (pasted) chipView.isGone = true
    }

    private fun cacheImageClip(clip: RecentClip.Image): Uri? {
        val uriString = clip.uri.toString()
        if (inaccessibleImageClipUris.contains(uriString)) return null

        resolveOwnClipboardCacheFile(latinIME, clip.uri)?.let { cachedFile ->
            return if (cachedFile.exists() && cachedFile.length() > 0L) clip.uri else null
        }

        val mimeInfo = normalizeImageMimeType(clip.mimeType)
        val clipboardDir = File(latinIME.cacheDir, "clipboard").apply { mkdirs() }
        val imageFile = File(clipboardDir, cacheFileNameForSource(clip.uri, clip.timeStamp, mimeInfo.mimeType))
        if (!imageFile.exists() || imageFile.length() == 0L) {
            if (!copyImageClipAtomically(clip.uri, imageFile)) {
                if (inaccessibleImageClipUris.size > 50) inaccessibleImageClipUris.clear()
                inaccessibleImageClipUris.add(uriString)
                return null
            }
        }
        return FileProvider.getUriForFile(latinIME, "${latinIME.packageName}.fileprovider", imageFile)
    }

    fun isImageHistoryEntry(entry: ClipboardHistoryEntry) = decodeImageHistoryClip(entry.text) != null

    fun pasteHistoryEntry(entry: ClipboardHistoryEntry): Boolean {
        val clip = decodeImageHistoryClip(entry.text) ?: return false
        return pasteImageWithFallback(clip.uri, clip.label, clip.mimeType)
    }

    private fun pasteImageWithFallback(uri: Uri, label: String, mimeType: String): Boolean {
        val normalizedMimeType = normalizeImageMimeType(mimeType).mimeType
        if (latinIME.commitKlipyContent(uri, label, normalizedMimeType, false)) return true
        if (pasteImageThroughSystemClipboard(uri, label, normalizedMimeType)) return true
        latinIME.showContentPasteFailedToast()
        return false
    }

    private fun pasteImageThroughSystemClipboard(uri: Uri, label: String, mimeType: String): Boolean {
        if (latinIME.currentInputEditorInfo == null || latinIME.currentInputConnection == null) return false
        val previousClip = clipboardManager.primaryClip
        val tempClip = ClipData(ClipDescription(label, arrayOf(mimeType)), ClipData.Item(uri))
        var temporaryClipSet = false
        var temporaryTimestamp: Long? = null
        temporaryPrimaryClip = true
        temporaryPrimaryClipTimestamp = null
        try {
            clipboardManager.setPrimaryClip(tempClip)
            temporaryClipSet = true
            temporaryTimestamp = clipboardManager.primaryClip?.let { ClipboardManagerCompat.getClipTimestamp(it) }
            temporaryPrimaryClipTimestamp = temporaryTimestamp
            latinIME.onEvent(Event.createSoftwareKeypressEvent(
                KeyCode.CLIPBOARD_PASTE, 0, Constants.NOT_A_COORDINATE,
                Constants.NOT_A_COORDINATE, false
            ))
            return true
        } catch (e: Exception) {
            Log.e("ClipboardHistoryManager", "Failed to paste image through system clipboard", e)
            return false
        } finally {
            temporaryPrimaryClip = false
            if (temporaryClipSet && previousClip != null) {
                temporaryTimestamp?.let { expectedTimestamp ->
                    latinIME.mHandler.postDelayed({
                        val currentClip = clipboardManager.primaryClip
                        if (currentClip != null
                                && ClipboardManagerCompat.getClipTimestamp(currentClip) == expectedTimestamp) {
                            restorePreviousPrimaryClip(previousClip)
                        }
                    }, CLIPBOARD_RESTORE_DELAY_MILLIS)
                }
            }
        }
    }

    private fun isTemporaryFallbackClip(clipData: ClipData?): Boolean {
        if (temporaryPrimaryClip) return true
        val timestamp = temporaryPrimaryClipTimestamp ?: return false
        return clipData != null && ClipboardManagerCompat.getClipTimestamp(clipData) == timestamp
    }

    private fun restorePreviousPrimaryClip(previousClip: ClipData) {
        try {
            clipboardManager.setPrimaryClip(previousClip)
            return
        } catch (e: Exception) {
            Log.e("ClipboardHistoryManager", "Could not restore previous clipboard clip", e)
        }

        val dao = clipboardDao ?: return
        val timestamp = ClipboardManagerCompat.getClipTimestamp(previousClip)
        val savedEntry = (0 until dao.count()).asSequence()
            .map { dao.getAt(it) }
            .firstOrNull { it.timeStamp == timestamp } ?: return
        val image = decodeImageHistoryClip(savedEntry.text)
        val restoredClip = if (image != null) {
            ClipData(ClipDescription(image.label, arrayOf(image.mimeType)), ClipData.Item(image.uri))
        } else {
            ClipData.newPlainText("", savedEntry.text)
        }
        try {
            clipboardManager.setPrimaryClip(restoredClip)
        } catch (e: Exception) {
            Log.e("ClipboardHistoryManager", "Could not restore clipboard from history", e)
        }
    }

    private fun copyImageClipAtomically(sourceUri: Uri, imageFile: File): Boolean {
        val tempFile = File.createTempFile("${imageFile.nameWithoutExtension}_", ".tmp", imageFile.parentFile)
        return try {
            latinIME.contentResolver.openInputStream(sourceUri)?.use { input ->
                tempFile.outputStream().use { output -> input.copyTo(output) }
            } ?: return false
            if (tempFile.length() == 0L) return false

            if (imageFile.exists() && !imageFile.delete()) {
                Log.e("ClipboardHistoryManager", "Failed to replace cached image clipboard clip: $imageFile")
                return false
            }
            if (!tempFile.renameTo(imageFile)) {
                tempFile.copyTo(imageFile, overwrite = true)
            }
            imageFile.length() > 0L
        } catch (e: Exception) {
            if (e is java.io.FileNotFoundException || e is IllegalArgumentException || e is IllegalStateException || e is SecurityException) {
                Log.w("ClipboardHistoryManager", "Screenshot media not ready/accessible: ${e.message}")
            } else {
                Log.e("ClipboardHistoryManager", "Failed to cache image clipboard clip", e)
            }
            false
        } finally {
            if (tempFile.exists() && !tempFile.delete()) {
                Log.e("ClipboardHistoryManager", "Failed to delete temp image clipboard clip: $tempFile")
            }
        }
    }

    private fun removeClipboardSuggestion() {
        val clip = recentClip(latinIME.currentInputEditorInfo)
        if (clip != null) {
            markClipDismissed(clip)
        } else {
            dontShowCurrentSuggestion = true
        }
        val csv = clipboardSuggestionView ?: return
        resetClipboardChipState(csv)
        if (csv.parent != null && !csv.isGone) {
            // clipboard view is shown ->
            latinIME.setNeutralSuggestionStrip()
            latinIME.mHandler.postResumeSuggestions(false)
        }
        csv.isGone = true
    }

    companion object {
        data class ImageMimeInfo(val mimeType: String, val extension: String)

        const val PREF_SCREENSHOTS_FOLDER_URI = "clipboard_screenshots_folder_uri"

        private const val PREF_PROCESSED_SCREENSHOT_MEDIA_URIS = "clipboard_processed_screenshot_media_uris"
        private const val PREF_LAST_SCREENSHOT_MEDIA_URI = "clipboard_last_screenshot_media_uri"
        private const val PREF_LAST_SCREENSHOT_DATE_ADDED = "clipboard_last_screenshot_date_added"
        private const val PREF_DISMISSED_CLIP_TIMESTAMP = "clipboard_dismissed_clip_timestamp"
        private const val PREF_DISMISSED_CLIP_CONTENT = "clipboard_dismissed_clip_content"
        private const val CLIPBOARD_RESTORE_DELAY_MILLIS = 500L
        private const val SCREENSHOT_RECENT_WINDOW_SECONDS = 30L
        private const val MAX_SCREENSHOT_ROWS_TO_CHECK = 10
        private const val MAX_PROCESSED_SCREENSHOT_URIS = 20
        private val SCREENSHOT_RELATIVE_PATHS = listOf(
            "Pictures/Screenshots/",
            "DCIM/Screenshots/",
            "Screenshots/"
        )
        private var dontShowCurrentSuggestion: Boolean = false
        private var dismissedClipTimestamp: Long = 0L
        private var dismissedClipContent: String? = null
        const val RECENT_TIME_MILLIS = 3 * 60 * 1000L // 3 minutes (for clipboard suggestions)

        fun decodeImageHistoryClip(text: String) = ClipboardImageHistoryClip.decode(text)

        fun encodeImageHistoryClip(uri: Uri, mimeType: String, label: String) =
            ClipboardImageHistoryClip.encode(uri, mimeType, label)

        internal fun normalizeImageMimeType(mimeType: String?): ImageMimeInfo {
            val normalized = mimeType
                ?.substringBefore(';')
                ?.trim()
                ?.lowercase(Locale.US)
                .orEmpty()
            return when (normalized) {
                "image/jpg", "image/pjpeg", "image/jpeg" -> ImageMimeInfo("image/jpeg", "jpg")
                "image/x-png", "image/png", "image/*" -> ImageMimeInfo("image/png", "png")
                "image/x-webp", "image/webp" -> ImageMimeInfo("image/webp", "webp")
                "image/gif" -> ImageMimeInfo("image/gif", "gif")
                "image/heic", "image/heic-sequence" -> ImageMimeInfo("image/heic", "heic")
                "image/heif", "image/heif-sequence" -> ImageMimeInfo("image/heif", "heif")
                "image/x-ms-bmp", "image/bmp" -> ImageMimeInfo("image/bmp", "bmp")
                else -> {
                    if (!normalized.startsWith("image/")) return ImageMimeInfo("image/png", "png")
                    val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(normalized)
                        ?: normalized.substringAfter("image/")
                            .substringBefore('+')
                            .let(::sanitizeImageExtension)
                    ImageMimeInfo(normalized, extension.ifBlank { "img" })
                }
            }
        }

        internal fun cacheFileNameForSource(sourceUri: Uri, timeStamp: Long, mimeType: String): String {
            val extension = normalizeImageMimeType(mimeType).extension
            return "clip_${timeStamp}_${stableCacheToken(sourceUri)}.$extension"
        }

        internal fun isOwnClipboardCacheUri(context: Context, uri: Uri): Boolean {
            return resolveOwnClipboardCacheFile(context, uri) != null
        }

        private fun resolveOwnClipboardCacheFile(context: Context, uri: Uri): File? {
            if (uri.scheme != "content" || uri.authority != "${context.packageName}.fileprovider") return null
            val segments = uri.pathSegments
            if (segments.size < 3 || segments[0] != "cache" || segments[1] != "clipboard") return null
            val clipboardDir = File(context.cacheDir, "clipboard")
            val file = File(context.cacheDir, segments.drop(1).joinToString(File.separator))
            return try {
                val canonicalDir = clipboardDir.canonicalFile
                val canonicalFile = file.canonicalFile
                val dirPath = canonicalDir.path
                val filePath = canonicalFile.path
                if (filePath.startsWith("$dirPath${File.separator}")) canonicalFile else null
            } catch (_: Exception) {
                null
            }
        }

        private fun sanitizeImageExtension(extension: String): String {
            return extension
                .lowercase(Locale.US)
                .filter { it.isLetterOrDigit() }
                .take(12)
                .ifBlank { "img" }
        }

        private fun stableCacheToken(uri: Uri): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(uri.toString().toByteArray(Charsets.UTF_8))
            return digest.take(8).joinToString("") {
                java.lang.String.format(Locale.US, "%02x", it.toInt() and 0xff)
            }
        }
    }
}
