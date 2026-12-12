/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.feature.library.grid

import android.annotation.SuppressLint
import android.view.ViewGroup
import androidx.recyclerview.widget.AsyncDifferConfig
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.nextcloud.photos.core.domain.media.DurationText
import com.nextcloud.photos.core.domain.timeline.GridItem
import com.nextcloud.photos.core.model.CullingFlag
import com.nextcloud.photos.core.model.CullingMark
import com.nextcloud.photos.core.model.MediaKind
import java.util.concurrent.Executors

/**
 * Headers and tiles of the timeline. Diffs run on a background thread and ids are stable (file ids), so updates from
 * the sync do not jank the grid (SPEC §6.4, §13).
 */
class TimelineAdapter(
    images: TileImageLoader,
    private val labels: HeaderLabels,
    private val colors: GridColors,
    private val describe: (GridItem.Photo) -> String,
    private val onPhotoClick: (GridItem.Photo, position: Int) -> Unit,
    private val onPhotoLongClick: (GridItem.Photo, position: Int) -> Unit = { _, _ -> },
    private val onHeaderClick: (GridItem.Header) -> Unit = {},
    private val onPhotoCheck: (GridItem.Photo) -> Unit = {},
    private val tileActions: (GridItem.Photo) -> List<TileAction> = { emptyList() },
) : ListAdapter<GridItem, RecyclerView.ViewHolder>(
    AsyncDifferConfig.Builder(Diff).setBackgroundThreadExecutor(diffExecutor).build(),
) {
    /**
     * Loads the tiles' previews; a new one (another account) reloads every tile, since file ids repeat across servers
     * and the old one would load the other account's photos.
     */
    var images: TileImageLoader = images
        @SuppressLint("NotifyDataSetChanged")
        set(value) {
            if (value === field) return
            field = value
            notifyDataSetChanged()
        }
    var tileSizePx: Int = 0

    /** Selected file ids; non-empty means selection mode. */
    var selection: Set<Long> = emptySet()
        private set

    var selectionMode: Boolean = false
        private set

    fun updateSelection(mode: Boolean, selected: Set<Long>) {
        if (mode == selectionMode && selected == selection) return
        val changedIds = (selection - selected) + (selected - selection)
        val modeChanged = mode != selectionMode
        selectionMode = mode
        selection = selected
        if (modeChanged) {
            notifyItemRangeChanged(0, itemCount, PAYLOAD_SELECTION)
        } else {
            currentList.forEachIndexed { index, item ->
                if (item.stableId in changedIds) notifyItemChanged(index, PAYLOAD_SELECTION)
            }
        }
    }

    /** The selection with [id] added, or removed when it is selected. */
    fun toggled(id: Long): Set<Long> = if (id in selection) selection - id else selection + id

    /** Ratings and flags by file id (SPEC §7.8); a stack shows its tile's copy's. */
    var marks: Map<Long, CullingMark> = emptyMap()
        private set

    fun updateMarks(marks: Map<Long, CullingMark>) {
        if (marks == this.marks) return
        val before = this.marks
        this.marks = marks
        val changed = (before.keys + marks.keys).filterTo(HashSet()) { before[it] != marks[it] }
        currentList.forEachIndexed { index, item ->
            if (item is GridItem.Photo && item.entry.fileId in changed) notifyItemChanged(index, PAYLOAD_MARK)
        }
    }

    /** The photo with the keyboard cursor (SPEC §6.6). */
    var cursor: Long? = null
        private set

    fun updateCursor(fileId: Long?) {
        if (fileId == cursor) return
        val changed = setOfNotNull(cursor, fileId)
        cursor = fileId
        currentList.forEachIndexed { index, item ->
            if (item is GridItem.Photo && item.entry.fileId in changed) notifyItemChanged(index, PAYLOAD_SELECTION)
        }
    }

    /** The photo whose tile is hidden while the viewer flies out of it or back in (SPEC §6.2). */
    var hidden: Long? = null
        private set

    fun updateHidden(fileId: Long?) {
        if (fileId == hidden) return
        val changed = setOfNotNull(hidden, fileId)
        hidden = fileId
        currentList.forEachIndexed { index, item ->
            if (item is GridItem.Photo && item.entry.fileId in changed) notifyItemChanged(index, PAYLOAD_SELECTION)
        }
    }

    init {
        setHasStableIds(true)
    }

    override fun getItemId(position: Int): Long = getItem(position).stableId

    override fun getItemViewType(position: Int): Int = if (getItem(position) is GridItem.Header) HEADER else TILE

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder = if (viewType ==
        HEADER
    ) {
        HeaderHolder(HeaderView(parent.context, colors))
    } else {
        TileHolder(TileView(parent.context, colors))
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int, payloads: MutableList<Any>) {
        val photo = getItem(position) as? GridItem.Photo
        if (holder is TileHolder && photo != null && isPartial(payloads)) {
            val fileId = photo.entry.fileId
            if (PAYLOAD_SELECTION in payloads) {
                holder.view.bindSelection(selectionMode, getItem(position).stableId in selection)
                holder.view.hasCursor = fileId == cursor
                holder.view.alpha = if (fileId == hidden) 0f else 1f
                holder.view.bindTileActions(photo, tileActions)
            }
            if (PAYLOAD_MARK in payloads) {
                bindMark(holder.view, fileId)
                holder.view.contentDescription = describe(photo)
            }
            return
        }
        super.onBindViewHolder(holder, position, payloads)
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val item = getItem(position)) {
            is GridItem.Header -> {
                val view = (holder as HeaderHolder).view
                view.title.text = labels.label(item.section)
                view.setOnClickListener { onHeaderClick(item) }
                view.isClickable = selectionMode
            }

            is GridItem.Photo -> {
                val view = (holder as TileHolder).view
                val entry = item.entry
                view.bindBadges(
                    video = entry.kind == MediaKind.VIDEO,
                    live = entry.isLivePhoto || entry.isMotionPhoto,
                    favorite = entry.favorite,
                    stackSize = entry.allFileIds.size,
                    duration = entry.durationMs?.let(DurationText::format),
                    offline = entry.availableOffline,
                    device = entry.device,
                    partner = entry.partner != null,
                )
                view.contentDescription = describe(item)
                view.bindTileActions(item, tileActions)
                view.setOnClickListener { onPhotoClick(item, holder.bindingAdapterPosition) }
                view.setOnLongClickListener {
                    onPhotoLongClick(item, holder.bindingAdapterPosition)
                    true
                }
                view.onCheckClick = { onPhotoCheck(item) }
                view.bindSelection(selectionMode, entry.fileId in selection)
                bindMark(view, entry.fileId)
                view.hasCursor = entry.fileId == cursor
                view.alpha = if (entry.fileId == hidden) 0f else 1f
                images.load(view.image, entry, tileSizePx)
            }
        }
    }

    /** Only the selection, cursor or mark changed: the tile keeps its picture. */
    private fun isPartial(payloads: List<Any>) =
        payloads.isNotEmpty() && payloads.all { it == PAYLOAD_SELECTION || it == PAYLOAD_MARK }

    private fun bindMark(view: TileView, fileId: Long) {
        val mark = marks[fileId]
        view.bindCulling(mark?.rating ?: 0, mark?.flag ?: CullingFlag.NONE)
    }

    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
        if (holder is TileHolder) {
            images.clear(holder.view.image)
            holder.view.resetHover()
        }
    }

    class TileHolder(val view: TileView) : RecyclerView.ViewHolder(view)

    class HeaderHolder(val view: HeaderView) : RecyclerView.ViewHolder(view)

    private object Diff : DiffUtil.ItemCallback<GridItem>() {
        override fun areItemsTheSame(oldItem: GridItem, newItem: GridItem) = oldItem.stableId == newItem.stableId

        override fun areContentsTheSame(oldItem: GridItem, newItem: GridItem): Boolean = when {
            oldItem is GridItem.Photo && newItem is GridItem.Photo -> oldItem.entry == newItem.entry
            oldItem is GridItem.Header && newItem is GridItem.Header -> oldItem.section.key == newItem.section.key
            else -> false
        }
    }

    companion object {
        const val HEADER = 0
        const val TILE = 1
        private const val PAYLOAD_SELECTION = "selection"
        private const val PAYLOAD_MARK = "mark"
        private val diffExecutor = Executors.newSingleThreadExecutor()
    }
}
