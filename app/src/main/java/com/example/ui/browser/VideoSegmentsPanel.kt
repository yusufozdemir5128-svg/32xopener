package com.example.ui.browser

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.VideoSegmentPart
import com.example.data.VideoShortSegment
import java.util.UUID

private data class CachedPartDraft(
    val start: String,
    val end: String
)

private data class CachedSegmentDraft(
    val id: String,
    val title: String,
    val parts: List<CachedPartDraft>,
    val isNew: Boolean,
    val isDirty: Boolean,
    val isExpanded: Boolean,
    val savedTitle: String,
    val savedTotalDurationMs: Long,
    val savedPartCount: Int
)

private object VideoSegmentsDraftCache {
    private val cache = HashMap<String, List<CachedSegmentDraft>>()

    fun get(videoKey: String): List<CachedSegmentDraft>? = cache[videoKey]

    fun put(videoKey: String, drafts: List<CachedSegmentDraft>) {
        // Keep only entries that have unsaved work (new or dirty or expanded)
        val hasUnsaved = drafts.any { it.isNew || it.isDirty || it.isExpanded }
        if (hasUnsaved) {
            cache[videoKey] = drafts
        } else {
            cache.remove(videoKey)
        }
    }

    fun clear(videoKey: String) {
        cache.remove(videoKey)
    }
}

private class PartDraft(
    startText: String,
    endText: String
) {
    var start by mutableStateOf(startText)
    var end by mutableStateOf(endText)
}

private class SegmentDraft(
    val id: String,
    titleText: String,
    initialParts: List<PartDraft>,
    var isNew: Boolean,
    var isDirty: Boolean,
    initiallyExpanded: Boolean,
    initialTotalDurationMs: Long,
    initialPartCount: Int,
    initialSavedTitle: String = titleText
) {
    var title by mutableStateOf(titleText)
    val parts = mutableStateListOf<PartDraft>().apply { addAll(initialParts) }
    var errorText by mutableStateOf<String?>(null)
    var isExpanded by mutableStateOf(initiallyExpanded)
    var savedTitle by mutableStateOf(initialSavedTitle)
    var savedTotalDurationMs by mutableLongStateOf(initialTotalDurationMs)
    var savedPartCount by mutableIntStateOf(initialPartCount)

    fun toCached(): CachedSegmentDraft = CachedSegmentDraft(
        id = id,
        title = title,
        parts = parts.map { CachedPartDraft(it.start, it.end) },
        isNew = isNew,
        isDirty = isDirty,
        isExpanded = isExpanded,
        savedTitle = savedTitle,
        savedTotalDurationMs = savedTotalDurationMs,
        savedPartCount = savedPartCount
    )
}

/**
 * Modern translucent panel inside the video player allowing users to create, name,
 * and stitch multi-part start/end ranges into vertical Shorts clips.
 * Saved clips collapse into sleek compact rows with a small Edit button.
 */
@Composable
internal fun VideoSegmentsEditorCard(
    videoKey: String,
    segments: List<VideoShortSegment>,
    currentPositionProvider: () -> Long,
    durationMs: Long,
    shape: Shape,
    onSaveSegment: (VideoShortSegment) -> Unit,
    onDeleteSegment: (String) -> Unit,
    onPreviewSegment: (VideoShortSegment) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val focusManager = LocalFocusManager.current

    val drafts = remember(videoKey) {
        val savedById = segments.associateBy { it.id }
        val cached = VideoSegmentsDraftCache.get(videoKey)
        mutableStateListOf<SegmentDraft>().apply {
            if (cached != null) {
                // Restore cached drafts (keeping unsaved new/dirty/expanded rows intact)
                cached.forEach { cd ->
                    val savedMatch = savedById[cd.id]
                    if (cd.isNew || cd.isDirty || cd.isExpanded || savedMatch != null) {
                        add(
                            SegmentDraft(
                                id = cd.id,
                                titleText = cd.title,
                                initialParts = cd.parts.map { PartDraft(it.start, it.end) },
                                isNew = cd.isNew && savedMatch == null,
                                isDirty = cd.isDirty,
                                initiallyExpanded = cd.isExpanded,
                                initialTotalDurationMs = savedMatch?.totalDurationMs ?: cd.savedTotalDurationMs,
                                initialPartCount = savedMatch?.validParts?.size ?: cd.savedPartCount,
                                initialSavedTitle = savedMatch?.title ?: cd.savedTitle
                            )
                        )
                    }
                }
                val existingIds = map { it.id }.toSet()
                segments.forEach { seg ->
                    if (seg.id !in existingIds) {
                        val valid = seg.validParts
                        add(
                            SegmentDraft(
                                id = seg.id,
                                titleText = seg.title,
                                initialParts = valid.map {
                                    PartDraft(
                                        startText = VideoShortSegment.formatTimeCompact(it.startMs),
                                        endText = VideoShortSegment.formatTimeCompact(it.endMs)
                                    )
                                },
                                isNew = false,
                                isDirty = false,
                                initiallyExpanded = false,
                                initialTotalDurationMs = seg.totalDurationMs,
                                initialPartCount = valid.size
                            )
                        )
                    }
                }
            } else {
                segments.forEach { seg ->
                    val valid = seg.validParts
                    add(
                        SegmentDraft(
                            id = seg.id,
                            titleText = seg.title,
                            initialParts = valid.map {
                                PartDraft(
                                    startText = VideoShortSegment.formatTimeCompact(it.startMs),
                                    endText = VideoShortSegment.formatTimeCompact(it.endMs)
                                )
                            },
                            isNew = false,
                            isDirty = false,
                            initiallyExpanded = false,
                            initialTotalDurationMs = seg.totalDurationMs,
                            initialPartCount = valid.size
                        )
                    )
                }
            }
        }
    }

    val persistDraftCache = {
        VideoSegmentsDraftCache.put(videoKey, drafts.map { it.toCached() })
    }

    DisposableEffect(videoKey) {
        onDispose {
            persistDraftCache()
        }
    }

    val invalidFormatMsg = stringResource(R.string.shorts_error_invalid_time)
    val invalidRangeMsg = stringResource(R.string.shorts_error_end_before_start)

    val addNewDraftRow = {
        val nowMs = currentPositionProvider().coerceAtLeast(0L)
        val defaultEndMs = if (durationMs > 0L) {
            (nowMs + 30_000L).coerceAtMost(durationMs).coerceAtLeast(nowMs + 1_000L)
        } else {
            nowMs + 30_000L
        }
        drafts.add(
            0,
            SegmentDraft(
                id = UUID.randomUUID().toString(),
                titleText = "",
                initialParts = listOf(
                    PartDraft(
                        startText = VideoShortSegment.formatTimeCompact(nowMs),
                        endText = VideoShortSegment.formatTimeCompact(defaultEndMs)
                    )
                ),
                isNew = true,
                isDirty = true,
                initiallyExpanded = true,
                initialTotalDurationMs = (defaultEndMs - nowMs).coerceAtLeast(0L),
                initialPartCount = 1
            )
        )
        persistDraftCache()
    }

    Surface(
        shape = shape,
        color = Color(0xEC121216),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
        shadowElevation = 18.dp,
        modifier = modifier.testTag("viewer_segments_panel")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Header stays pinned even when the keyboard reduces panel height
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = primaryColor.copy(alpha = 0.2f),
                    modifier = Modifier.size(32.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCut,
                            contentDescription = null,
                            tint = primaryColor,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.shorts_editor_title),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.shorts_editor_count, drafts.size),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.65f)
                    )
                }

                // Add new segment row button
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = primaryColor,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .height(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { addNewDraftRow() }
                        .testTag("viewer_segments_add_row")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = stringResource(R.string.shorts_editor_add),
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                }

                IconButton(
                    onClick = {
                        persistDraftCache()
                        onClose()
                    },
                    modifier = Modifier.testTag("viewer_segments_close")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.action_close),
                        tint = Color.White.copy(alpha = 0.8f),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.1f))

            if (drafts.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCut,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.4f),
                        modifier = Modifier.size(34.dp)
                    )
                    Text(
                        text = stringResource(R.string.shorts_editor_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.7f)
                    )
                    Button(
                        onClick = { addNewDraftRow() },
                        colors = ButtonDefaults.buttonColors(containerColor = primaryColor)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.shorts_editor_create_first))
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(
                        items = drafts,
                        key = { _, item -> item.id }
                    ) { _, draft ->
                        SegmentDraftCard(
                            draft = draft,
                            primaryColor = primaryColor,
                            onUseCurrentTime = { VideoShortSegment.formatTimeCompact(currentPositionProvider()) },
                            onSave = {
                                val parsedParts = ArrayList<VideoSegmentPart>()
                                var err: String? = null
                                for (p in draft.parts) {
                                    val sMs = VideoShortSegment.parseTimeToMs(p.start)
                                    val eMs = VideoShortSegment.parseTimeToMs(p.end)
                                    if (sMs == null || eMs == null) {
                                        err = invalidFormatMsg
                                        break
                                    }
                                    if (eMs <= sMs) {
                                        err = invalidRangeMsg
                                        break
                                    }
                                    val clampedEnd = if (durationMs > 0L) eMs.coerceAtMost(durationMs) else eMs
                                    if (clampedEnd <= sMs) {
                                        err = invalidRangeMsg
                                        break
                                    }
                                    parsedParts.add(VideoSegmentPart(sMs, clampedEnd))
                                }
                                if (err != null || parsedParts.isEmpty()) {
                                    draft.errorText = err ?: invalidFormatMsg
                                } else {
                                    draft.errorText = null
                                    val seg = VideoShortSegment(
                                        id = draft.id,
                                        videoKey = videoKey,
                                        title = draft.title.trim(),
                                        parts = parsedParts
                                    )
                                    draft.savedTitle = seg.title
                                    draft.savedTotalDurationMs = seg.totalDurationMs
                                    draft.savedPartCount = parsedParts.size
                                    draft.isNew = false
                                    draft.isDirty = false
                                    draft.isExpanded = false
                                    persistDraftCache()
                                    focusManager.clearFocus()
                                    onSaveSegment(seg)
                                }
                            },
                            onDraftChanged = { persistDraftCache() },
                            onPreview = {
                                persistDraftCache()
                                val firstPart = draft.parts.firstOrNull() ?: return@SegmentDraftCard
                                val sMs = VideoShortSegment.parseTimeToMs(firstPart.start) ?: return@SegmentDraftCard
                                val eMs = VideoShortSegment.parseTimeToMs(firstPart.end) ?: (sMs + 5_000L)
                                if (eMs > sMs) {
                                    onPreviewSegment(
                                        VideoShortSegment(
                                            id = draft.id,
                                            videoKey = videoKey,
                                            title = draft.title.trim(),
                                            parts = listOf(VideoSegmentPart(sMs, eMs))
                                        )
                                    )
                                }
                            },
                            onDelete = {
                                drafts.removeAll { it.id == draft.id }
                                persistDraftCache()
                                onDeleteSegment(draft.id)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SegmentDraftCard(
    draft: SegmentDraft,
    primaryColor: Color,
    onUseCurrentTime: () -> String,
    onDraftChanged: () -> Unit,
    onSave: () -> Unit,
    onPreview: () -> Unit,
    onDelete: () -> Unit
) {
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White,
        focusedBorderColor = primaryColor,
        unfocusedBorderColor = Color.White.copy(alpha = 0.24f),
        focusedLabelColor = primaryColor,
        unfocusedLabelColor = Color.White.copy(alpha = 0.6f),
        cursorColor = primaryColor,
        focusedContainerColor = Color.White.copy(alpha = 0.05f),
        unfocusedContainerColor = Color.White.copy(alpha = 0.04f)
    )

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color.White.copy(alpha = 0.06f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize()
    ) {
        if (!draft.isExpanded) {
            // Compact collapsed summary row after saving
            val displayName = draft.savedTitle.ifBlank { stringResource(R.string.shorts_editor_untitled) }
            val durationLabel = VideoShortSegment.formatTimeCompact(draft.savedTotalDurationMs)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = primaryColor.copy(alpha = 0.18f)
                ) {
                    Text(
                        text = durationLabel,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum"
                        ),
                        color = primaryColor,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                    )
                }

                Text(
                    text = displayName,
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                if (draft.savedPartCount > 1) {
                    Text(
                        text = "${draft.savedPartCount}p",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.55f)
                    )
                }

                IconButton(
                    onClick = onPreview,
                    modifier = Modifier.testTag("viewer_segment_compact_preview")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(R.string.shorts_editor_preview),
                        tint = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(18.dp)
                    )
                }

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color.White.copy(alpha = 0.1f),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .height(30.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            draft.isExpanded = true
                            onDraftChanged()
                        }
                        .testTag("viewer_segment_edit_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = stringResource(R.string.shorts_editor_edit),
                            tint = Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = stringResource(R.string.shorts_editor_edit),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White
                        )
                    }
                }
            }
        } else {
            // Full detailed editor
            Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Name input + Delete segment button
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = draft.title,
                        onValueChange = {
                            draft.title = it
                            draft.isDirty = true
                            draft.errorText = null
                            onDraftChanged()
                        },
                        placeholder = {
                            Text(
                                text = stringResource(R.string.shorts_editor_name_hint),
                                color = Color.White.copy(alpha = 0.45f),
                                fontSize = 13.sp
                            )
                        },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodySmall.copy(
                            color = Color.White,
                            fontWeight = FontWeight.Medium
                        ),
                        colors = fieldColors,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.testTag("viewer_segment_delete")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = stringResource(R.string.action_delete),
                            tint = Color.White.copy(alpha = 0.7f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                // One or more stitched Start/End time ranges with "+" button on the right
                draft.parts.forEachIndexed { idx, part ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedTextField(
                            value = part.start,
                            onValueChange = {
                                part.start = it
                                draft.isDirty = true
                                draft.errorText = null
                                onDraftChanged()
                            },
                            label = { Text(stringResource(R.string.shorts_editor_start), fontSize = 10.sp) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            trailingIcon = {
                                IconButton(onClick = {
                                    part.start = onUseCurrentTime()
                                    draft.isDirty = true
                                    draft.errorText = null
                                    onDraftChanged()
                                }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Schedule,
                                        contentDescription = stringResource(R.string.shorts_editor_use_now),
                                        tint = primaryColor,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            },
                            textStyle = MaterialTheme.typography.labelMedium.copy(
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum"
                            ),
                            colors = fieldColors,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        )

                        Text("–", color = Color.White.copy(alpha = 0.6f), fontWeight = FontWeight.Bold)

                        OutlinedTextField(
                            value = part.end,
                            onValueChange = {
                                part.end = it
                                draft.isDirty = true
                                draft.errorText = null
                                onDraftChanged()
                            },
                            label = { Text(stringResource(R.string.shorts_editor_end), fontSize = 10.sp) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            trailingIcon = {
                                IconButton(onClick = {
                                    part.end = onUseCurrentTime()
                                    draft.isDirty = true
                                    draft.errorText = null
                                    onDraftChanged()
                                }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Schedule,
                                        contentDescription = stringResource(R.string.shorts_editor_use_now),
                                        tint = primaryColor,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            },
                            textStyle = MaterialTheme.typography.labelMedium.copy(
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum"
                            ),
                            colors = fieldColors,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        )

                        // "+" button on the right to add extra stitched range into this SAME Short
                        if (idx == draft.parts.lastIndex) {
                            IconButton(
                                onClick = {
                                    val seed = onUseCurrentTime()
                                    draft.parts.add(PartDraft(startText = seed, endText = seed))
                                    draft.isDirty = true
                                    onDraftChanged()
                                },
                                modifier = Modifier.testTag("viewer_segment_add_part")
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = primaryColor.copy(alpha = 0.22f),
                                    border = BorderStroke(1.dp, primaryColor.copy(alpha = 0.6f)),
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.Add,
                                            contentDescription = stringResource(R.string.shorts_editor_add_part),
                                            tint = primaryColor,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        } else {
                            IconButton(
                                onClick = {
                                    if (draft.parts.size > 1) {
                                        draft.parts.removeAt(idx)
                                        draft.isDirty = true
                                        onDraftChanged()
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.action_delete),
                                    tint = Color.White.copy(alpha = 0.55f),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

                if (draft.parts.size > 1) {
                    Text(
                        text = stringResource(R.string.shorts_editor_stitched_hint, draft.parts.size),
                        style = MaterialTheme.typography.labelSmall,
                        color = primaryColor.copy(alpha = 0.9f)
                    )
                }

                draft.errorText?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                // Footer: Preview & Save
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = Color.White.copy(alpha = 0.1f),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .height(34.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onPreview() }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(R.string.shorts_editor_preview),
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = primaryColor,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .height(34.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onSave() }
                            .testTag("viewer_segment_save")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(R.string.action_save),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                    }
                }
            }
        }
    }
}
