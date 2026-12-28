package com.music.bitchord.ui.tv

import android.content.ComponentName
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.tv.TvContract
import android.media.tv.TvContract.Channels
import android.media.tv.TvContract.PreviewPrograms
import android.net.Uri
import android.util.Log
import com.music.bitchord.data.model.HomeShelf
import com.music.bitchord.data.model.ShelfItem
import com.music.bitchord.data.model.artworkAt
import com.music.bitchord.data.model.youTubeThumbnailFallback
import com.music.bitchord.ui.tv.components.TvCovers
import com.music.bitchord.ui.tv.screens.toSong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/**
 * BitChord's row on the TV's own home screen: the first shelf of Home, each card
 * a link the app already opens. A home screen that shows no app rows ignores it.
 */
object TvHomeRow {
    /** Puts [shelf] there in place of what was; null takes the cards away. */
    suspend fun publish(context: Context, shelf: HomeShelf?) = withContext(Dispatchers.IO) {
        runCatching {
            // Found before the old cards go: a search takes a while, and leaving the app stops it.
            val items = shelf?.items.orEmpty().filter { it.homeRowLink() != null }.take(MAX_CARDS)
            val covers = coroutineScope {
                items.map { async { (if (it.isVideo) it.toSong()?.let { song -> TvCovers.find(song) } else null) ?: it.thumbnailUrl } }.awaitAll()
            }
            val resolver = context.contentResolver
            val existing = resolver.query(Channels.CONTENT_URI, arrayOf(Channels._ID), null, null, null)
                ?.use { if (it.moveToFirst()) it.getLong(0) else null }
            existing?.let { resolver.delete(TvContract.buildPreviewProgramsUriForChannel(it), null, null) }
            if (shelf == null) return@runCatching
            val channel = ContentValues().apply {
                put(Channels.COLUMN_TYPE, Channels.TYPE_PREVIEW)
                put(Channels.COLUMN_DISPLAY_NAME, shelf.title)
                put(Channels.COLUMN_APP_LINK_INTENT_URI, Intent().setComponent(entry(context)).toUri(Intent.URI_INTENT_SCHEME))
            }
            val id = existing?.also { resolver.update(TvContract.buildChannelUri(it), channel, null, null) }
                ?: ContentUris.parseId(resolver.insert(Channels.CONTENT_URI, channel) ?: return@runCatching).also {
                    writeLogo(context, it)
                    TvContract.requestChannelBrowsable(context, it)
                }
            val cards = items.zip(covers).mapNotNull { (item, cover) -> item.card(context, id, cover) }
            resolver.bulkInsert(PreviewPrograms.CONTENT_URI, cards.toTypedArray())
        }.onFailure { Log.d("TvHomeRow", "no home screen rows here: ${it.message}") }
        Unit
    }

    private fun ShelfItem.card(context: Context, channel: Long, cover: String?): ContentValues? {
        val link = homeRowLink() ?: return null
        val open = Intent(Intent.ACTION_VIEW, Uri.parse(link)).setComponent(entry(context))
        return ContentValues().apply {
            put(PreviewPrograms.COLUMN_CHANNEL_ID, channel)
            put(PreviewPrograms.COLUMN_TYPE, if (videoId != null) PreviewPrograms.TYPE_TRACK else PreviewPrograms.TYPE_PLAYLIST)
            put(PreviewPrograms.COLUMN_TITLE, title)
            put(PreviewPrograms.COLUMN_SHORT_DESCRIPTION, subtitle)
            put(PreviewPrograms.COLUMN_POSTER_ART_URI, cover.artworkAt(544)?.let { youTubeThumbnailFallback(it) ?: it })
            put(PreviewPrograms.COLUMN_POSTER_ART_ASPECT_RATIO, PreviewPrograms.ASPECT_RATIO_1_1)
            put(PreviewPrograms.COLUMN_INTENT_URI, open.toUri(Intent.URI_INTENT_SCHEME))
        }
    }

    /** The manifest's exported name: the home screen may not open TvActivity itself. */
    private fun entry(context: Context) = ComponentName(context, "com.music.bitchord.MainActivity")

    private fun writeLogo(context: Context, channel: Long) {
        val icon = context.packageManager.getApplicationIcon(context.packageName)
        val logo = Bitmap.createBitmap(LOGO_PX, LOGO_PX, Bitmap.Config.ARGB_8888)
        icon.setBounds(0, 0, LOGO_PX, LOGO_PX)
        icon.draw(Canvas(logo))
        context.contentResolver.openOutputStream(TvContract.buildChannelLogoUri(channel))
            ?.use { logo.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private const val MAX_CARDS = 20
    private const val LOGO_PX = 160
}

/** The YouTube Music link for a card, which is what MusicLink reads; null for one with nothing to open or show. */
internal fun ShelfItem.homeRowLink(): String? = when {
    thumbnailUrl?.startsWith("http") != true -> null
    videoId != null -> "https://music.youtube.com/watch?v=$videoId"
    browseId != null -> "https://music.youtube.com/browse/$browseId"
    else -> null
}
