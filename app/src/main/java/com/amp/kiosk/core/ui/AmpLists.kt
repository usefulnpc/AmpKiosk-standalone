package com.amp.kiosk.core.ui

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.amp.kiosk.R
import com.amp.kiosk.core.util.AmpFormat
import com.amp.kiosk.data.model.Album
import com.amp.kiosk.data.model.Artist
import com.amp.kiosk.data.model.Track
import com.google.android.material.card.MaterialCardView

/** Reusable list/grid adapters. All sizes are density-independent. */

class TrackAdapter(
    items: List<Track> = emptyList(),
    private val onClick: (Int, Track) -> Unit,
    private val onMore: ((View, Int, Track) -> Unit)? = null
) : RecyclerView.Adapter<TrackAdapter.VH>() {

    private val tracks = items.toMutableList()

    fun submit(newItems: List<Track>) {
        tracks.clear()
        tracks.addAll(newItems)
        notifyDataSetChanged()
    }

    class VH(
        root: View,
        val art: ImageView,
        val title: TextView,
        val subtitle: TextView,
        val duration: TextView,
        val more: ImageButton?
    ) : RecyclerView.ViewHolder(root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val context = parent.context
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            minimumHeight = context.dp(64)
            setPadding(context.dp(8), context.dp(6), context.dp(4), context.dp(6))
            background = AmpUi.selectable(context)
            isClickable = true
            isFocusable = true
        }
        val art = ImageView(context).apply {
            layoutParams = LinearLayout.LayoutParams(context.dp(56), context.dp(56))
            scaleType = ImageView.ScaleType.CENTER_CROP
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val textColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(16), 0, context.dp(8), 0)
        }
        val title = AmpUi.titleMedium(context).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        val subtitle = AmpUi.caption(context).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, context.dp(2), 0, 0)
        }
        textColumn.addView(title)
        textColumn.addView(subtitle)
        val duration = AmpUi.caption(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            minWidth = context.dp(44)
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
        }
        row.addView(art)
        row.addView(
            textColumn,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        row.addView(duration)
        val more = if (onMore != null) {
            AmpUi.iconButton(
                context,
                R.drawable.ic_more_vert,
                context.getString(R.string.more_options),
                tint = AmpTheme.onSurfaceVariant(context)
            ) { }
        } else null
        if (more != null) {
            row.addView(more, LinearLayout.LayoutParams(context.dp(48), context.dp(48)))
        }
        return VH(row, art, title, subtitle, duration, more)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val track = tracks[position]
        val context = holder.itemView.context
        holder.title.text = track.title
        holder.subtitle.text = buildString {
            append(track.artist)
            if (track.album.isNotBlank() &&
                !track.album.equals(Track.UNKNOWN_ALBUM, ignoreCase = true)
            ) {
                append(" · ").append(track.album)
            }
        }
        holder.duration.text = if (track.durationMs > 0) AmpFormat.duration(track.durationMs) else ""
        AmpGlide.loadArt(
            holder.art,
            track.artworkUri,
            context.dp(56),
            8f,
            context.getString(R.string.player_artwork_description, track.title)
        )
        holder.itemView.setOnClickListener { onClick(position, track) }
        holder.more?.setOnClickListener { view -> onMore?.invoke(view, position, track) }
    }

    override fun getItemCount(): Int = tracks.size
}

class TrackCardAdapter(
    items: List<Track> = emptyList(),
    private val itemWidthDp: Int = 156,
    private val onClick: (Int, Track) -> Unit
) : RecyclerView.Adapter<TrackCardAdapter.VH>() {

    private val tracks = items.toMutableList()

    fun submit(newItems: List<Track>) {
        tracks.clear()
        tracks.addAll(newItems)
        notifyDataSetChanged()
    }

    class VH(card: MaterialCardView, val art: ImageView, val title: TextView, val subtitle: TextView) :
        RecyclerView.ViewHolder(card)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val context = parent.context
        val card = MaterialCardView(context).apply {
            layoutParams = RecyclerView.LayoutParams(context.dp(itemWidthDp), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                val margin = context.dp(6)
                setMargins(margin, margin, margin, margin)
            }
            radius = context.dpF(16)
            setCardBackgroundColor(AmpTheme.surfaceContainer(context))
            cardElevation = 0f
            strokeWidth = 0
            isClickable = true
            isFocusable = true
        }
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(8), context.dp(8), context.dp(8), context.dp(12))
        }
        val art = SquareImageView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            scaleType = ImageView.ScaleType.CENTER_CROP
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val title = AmpUi.titleMedium(context).apply {
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(context.dp(4), context.dp(10), context.dp(4), 0)
        }
        val subtitle = AmpUi.caption(context).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(context.dp(4), context.dp(2), context.dp(4), 0)
        }
        column.addView(art)
        column.addView(title)
        column.addView(subtitle)
        card.addView(column)
        return VH(card, art, title, subtitle)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val track = tracks[position]
        val context = holder.itemView.context
        holder.title.text = track.title
        holder.subtitle.text = track.artist
        AmpGlide.loadArt(
            holder.art,
            track.artworkUri,
            context.dp(itemWidthDp),
            0f,
            context.getString(R.string.player_artwork_description, track.title)
        )
        holder.itemView.setOnClickListener { onClick(position, track) }
    }

    override fun getItemCount(): Int = tracks.size
}

class AlbumCardAdapter(
    items: List<Album> = emptyList(),
    private val itemWidthDp: Int? = null,
    private val onClick: (Album) -> Unit
) : RecyclerView.Adapter<AlbumCardAdapter.VH>() {

    private val albums = items.toMutableList()

    fun submit(newItems: List<Album>) {
        albums.clear()
        albums.addAll(newItems)
        notifyDataSetChanged()
    }

    class VH(card: MaterialCardView, val art: ImageView, val title: TextView, val subtitle: TextView) :
        RecyclerView.ViewHolder(card)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val context = parent.context
        val width = itemWidthDp?.let(context::dp) ?: ViewGroup.LayoutParams.MATCH_PARENT
        val card = MaterialCardView(context).apply {
            layoutParams = RecyclerView.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                val margin = context.dp(6)
                setMargins(margin, margin, margin, margin)
            }
            radius = context.dpF(16)
            setCardBackgroundColor(AmpTheme.surfaceContainer(context))
            cardElevation = 0f
            strokeWidth = 0
            isClickable = true
            isFocusable = true
        }
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(8), context.dp(8), context.dp(8), context.dp(12))
        }
        val art = SquareImageView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            scaleType = ImageView.ScaleType.CENTER_CROP
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val title = AmpUi.titleMedium(context).apply {
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(context.dp(4), context.dp(10), context.dp(4), 0)
        }
        val subtitle = AmpUi.caption(context).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(context.dp(4), context.dp(2), context.dp(4), 0)
        }
        column.addView(art)
        column.addView(title)
        column.addView(subtitle)
        card.addView(column)
        return VH(card, art, title, subtitle)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val album = albums[position]
        val context = holder.itemView.context
        holder.title.text = album.name
        holder.subtitle.text = context.resources.getQuantityString(
            R.plurals.library_album_track_count,
            album.tracks.size,
            album.tracks.size
        ) + " · " + album.artist
        AmpGlide.loadArt(
            holder.art,
            album.artworkUri,
            context.dp(240),
            0f,
            context.getString(R.string.player_artwork_description, album.name)
        )
        holder.itemView.setOnClickListener { onClick(album) }
    }

    override fun getItemCount(): Int = albums.size
}

class ArtistAdapter(
    items: List<Artist> = emptyList(),
    private val onClick: (Artist) -> Unit
) : RecyclerView.Adapter<ArtistAdapter.VH>() {

    private val artists = items.toMutableList()

    fun submit(newItems: List<Artist>) {
        artists.clear()
        artists.addAll(newItems)
        notifyDataSetChanged()
    }

    class VH(root: View, val art: ImageView, val title: TextView, val subtitle: TextView) :
        RecyclerView.ViewHolder(root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val context = parent.context
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            minimumHeight = context.dp(64)
            setPadding(context.dp(8), context.dp(8), context.dp(8), context.dp(8))
            background = AmpUi.selectable(context)
            isClickable = true
            isFocusable = true
        }
        val art = ImageView(context).apply {
            layoutParams = LinearLayout.LayoutParams(context.dp(56), context.dp(56))
            scaleType = ImageView.ScaleType.CENTER_CROP
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(16), 0, 0, 0)
        }
        val title = AmpUi.titleMedium(context).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        val subtitle = AmpUi.caption(context).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        column.addView(title)
        column.addView(subtitle)
        row.addView(art)
        row.addView(column, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        return VH(row, art, title, subtitle)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val artist = artists[position]
        val context = holder.itemView.context
        holder.title.text = artist.name
        val songs = context.resources.getQuantityString(
            R.plurals.library_songs_count,
            artist.tracks.size,
            artist.tracks.size
        )
        val albums = context.resources.getQuantityString(
            R.plurals.library_albums_count,
            artist.albumCount,
            artist.albumCount
        )
        holder.subtitle.text = "$songs · $albums"
        AmpGlide.loadArt(
            holder.art,
            artist.artworkUri,
            context.dp(56),
            28f,
            context.getString(R.string.player_artwork_description, artist.name)
        )
        holder.itemView.setOnClickListener { onClick(artist) }
    }

    override fun getItemCount(): Int = artists.size
}
