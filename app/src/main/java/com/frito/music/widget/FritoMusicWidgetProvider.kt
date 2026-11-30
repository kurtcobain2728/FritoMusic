package com.frito.music.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.util.LruCache
import android.widget.RemoteViews
import coil.imageLoader
import coil.request.ImageRequest
import com.frito.music.MainActivity
import com.frito.music.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

class FritoMusicWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (appWidgetId in appWidgetIds) {
            updateAppWidget(
                context = context,
                appWidgetManager = appWidgetManager,
                appWidgetId = appWidgetId,
                title = lastTitle,
                artist = lastArtist,
                isPlaying = lastIsPlaying,
                albumUri = lastAlbumUri
            )
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_PLAY_PAUSE -> sendMediaKeyToService(context, KEY_PLAY_PAUSE)
            ACTION_NEXT -> sendMediaKeyToService(context, KEY_NEXT)
            ACTION_PREV -> sendMediaKeyToService(context, KEY_PREV)
        }
    }

    private fun sendMediaKeyToService(context: Context, command: String) {
        val intent = Intent(context, com.frito.music.service.MusicService::class.java).apply {
            action = command
        }
        try {
            // Usar startService si la app ya está en primer plano/activa o abrir MainActivity si el FGS está bloqueado
            context.startService(intent)
        } catch (_: Exception) {
            try {
                val launchIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                }
                context.startActivity(launchIntent)
            } catch (_: Exception) {}
        }
    }

    companion object {
        const val ACTION_PLAY_PAUSE = "com.frito.music.ACTION_PLAY_PAUSE"
        const val ACTION_NEXT = "com.frito.music.ACTION_NEXT"
        const val ACTION_PREV = "com.frito.music.ACTION_PREV"

        const val KEY_PLAY_PAUSE = "ACTION_WIDGET_PLAY_PAUSE"
        const val KEY_NEXT = "ACTION_WIDGET_NEXT"
        const val KEY_PREV = "ACTION_WIDGET_PREV"

        @Volatile
        private var lastTitle: String? = null
        @Volatile
        private var lastArtist: String? = null
        @Volatile
        private var lastIsPlaying: Boolean = false
        @Volatile
        private var lastAlbumUri: String? = null

        private val updateGeneration = AtomicLong(0L)
        private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        private const val MAX_BITMAP_CACHE_BYTES = 4 * 1024 * 1024 // 4 MB
        private val bitmapCache = object : LruCache<String, Bitmap>(MAX_BITMAP_CACHE_BYTES) {
            override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
        }

        fun notifyWidgetUpdate(
            context: Context,
            title: String?,
            artist: String?,
            isPlaying: Boolean,
            albumUri: String?
        ) {
            lastTitle = title
            lastArtist = artist
            lastIsPlaying = isPlaying
            lastAlbumUri = albumUri

            val appContext = context.applicationContext
            val appWidgetManager = AppWidgetManager.getInstance(appContext)
            val thisWidget = ComponentName(appContext, FritoMusicWidgetProvider::class.java)
            val appWidgetIds = appWidgetManager.getAppWidgetIds(thisWidget)
            if (appWidgetIds.isEmpty()) return

            for (widgetId in appWidgetIds) {
                updateAppWidget(
                    context = appContext,
                    appWidgetManager = appWidgetManager,
                    appWidgetId = widgetId,
                    title = title,
                    artist = artist,
                    isPlaying = isPlaying,
                    albumUri = albumUri
                )
            }
        }

        private fun buildBaseViews(
            context: Context,
            title: String?,
            artist: String?,
            isPlaying: Boolean
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_music_player)

            views.setTextViewText(R.id.widget_title, title?.ifBlank { "Frito Music" } ?: "Frito Music")
            views.setTextViewText(R.id.widget_artist, artist?.ifBlank { "Toca para reproducir" } ?: "Toca para reproducir")

            views.setImageViewResource(
                R.id.widget_btn_play_pause,
                if (isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play
            )

            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val openAppPendingIntent = PendingIntent.getActivity(
                context, 0, openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, openAppPendingIntent)

            views.setOnClickPendingIntent(
                R.id.widget_btn_play_pause,
                createActionPendingIntent(context, ACTION_PLAY_PAUSE, 101)
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_next,
                createActionPendingIntent(context, ACTION_NEXT, 102)
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_prev,
                createActionPendingIntent(context, ACTION_PREV, 103)
            )
            return views
        }

        fun updateAppWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            title: String?,
            artist: String?,
            isPlaying: Boolean,
            albumUri: String?
        ) {
            val appContext = context.applicationContext
            val views = buildBaseViews(appContext, title, artist, isPlaying)

            if (!albumUri.isNullOrBlank()) {
                val cachedBitmap = bitmapCache.get(albumUri)
                if (cachedBitmap != null && !cachedBitmap.isRecycled) {
                    views.setImageViewBitmap(R.id.widget_cover, cachedBitmap)
                    appWidgetManager.updateAppWidget(appWidgetId, views)
                } else {
                    appWidgetManager.updateAppWidget(appWidgetId, views)
                    val generation = updateGeneration.incrementAndGet()
                    val request = ImageRequest.Builder(appContext)
                        .data(albumUri)
                        .size(256, 256)
                        .allowHardware(false) // Necesario para Bitmap en RemoteViews (límite Binder IPC)
                        .target { drawable ->
                            val bitmap = (drawable as? BitmapDrawable)?.bitmap ?: return@target
                            bitmapCache.put(albumUri, bitmap)
                            if (updateGeneration.get() != generation) return@target
                            val freshViews = buildBaseViews(appContext, lastTitle, lastArtist, lastIsPlaying)
                            freshViews.setImageViewBitmap(R.id.widget_cover, bitmap)
                            appWidgetManager.updateAppWidget(appWidgetId, freshViews)
                        }
                        .build()
                    widgetScope.launch {
                        appContext.imageLoader.execute(request)
                    }
                }
            } else {
                views.setImageViewResource(R.id.widget_cover, R.drawable.ic_shortcut_library)
                appWidgetManager.updateAppWidget(appWidgetId, views)
            }
        }

        private fun createActionPendingIntent(context: Context, action: String, requestCode: Int): PendingIntent {
            val intent = Intent(context, FritoMusicWidgetProvider::class.java).apply {
                this.action = action
            }
            return PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }
}
