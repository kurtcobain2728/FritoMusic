package com.frito.music

import android.app.Application
import android.os.Build
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.frito.music.data.local.FritoDatabase
import com.frito.music.data.network.yt.YouTubeRepository
import com.frito.music.service.MusicService
import com.frito.music.data.repository.CustomNamesManager
import com.frito.music.data.repository.FavoriteArtistsManager
import com.frito.music.data.repository.HiddenItemsManager
import com.frito.music.data.repository.MigratedPlaylistsManager
import com.frito.music.data.repository.RecapManager
import com.frito.music.data.repository.StreamHistoryManager
import com.frito.music.data.repository.SubscriptionsManager
import com.frito.music.data.repository.YouTubeLoginManager
import com.frito.music.downloader.OnlineMusicDownloadWorker
import com.frito.music.utils.potoken.PagePoToken
import com.frito.music.utils.potoken.PoTokenGenerator

class FritoMusicApplication : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        FritoDatabase.getInstance(this)
        com.frito.music.ui.theme.FritoThemeEngine.init(this)
        PoTokenGenerator.init(this)
        PagePoToken.init(this)
        YouTubeLoginManager.init(this)
        YouTubeLoginManager.loadLoginToYouTube()
        FavoriteArtistsManager.init(this)
        SubscriptionsManager.init(this)
        StreamHistoryManager.init(this)
        HiddenItemsManager.init(this)
        CustomNamesManager.init(this)
        RecapManager.init(this)
        MigratedPlaylistsManager.init(this)
        // Carga el último cliente de stream exitoso (arranque rápido de la 1ª canción)
        YouTubeRepository.init(this)
        OnlineMusicDownloadWorker.createNotificationChannels(this)
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                MusicService.isAppInForeground = true
            }

            override fun onStop(owner: LifecycleOwner) {
                MusicService.isAppInForeground = false
            }
        })
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .crossfade(true)
            .allowHardware(Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.12)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("coil"))
                    .maxSizeBytes(512L * 1024 * 1024)
                    .build()
            }
            .build()
    }
}
