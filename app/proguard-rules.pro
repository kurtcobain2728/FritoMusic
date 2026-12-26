# Stacktraces y anotaciones en tiempo de ejecución
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod

# kotlinx.serialization (InnerTube models y pages)
-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1> {
    static <1>$Companion Companion;
}
-if @kotlinx.serialization.Serializable class ** {
    static **$* *;
}
-keepclassmembers class <1>$$serializer {
    *** deserialize(...);
    *** serialize(...);
}
-keep,includedescriptorclasses class com.music.innertube.**$$serializer { *; }
-keepclassmembers class com.music.innertube.** {
    *** Companion;
}
-keepclasseswithmembers class com.music.innertube.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class com.music.innertube.models.** { *; }
-keep class com.music.innertube.pages.** { *; }

# WebView JavascriptInterface (PoToken & YouTube Login)
-keepattributes JavascriptInterface
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.frito.music.utils.potoken.PoTokenWebView { *; }
-keep class com.frito.music.ui.screens.YouTubeLoginScreenKt$* { *; }

# Componentes Android instanciados por el sistema / WorkManager / Room
-keep class com.frito.music.FritoMusicApplication { *; }
-keep class com.frito.music.service.MusicService { *; }
-keep class com.frito.music.widget.FritoMusicWidgetProvider { *; }
-keep class com.frito.music.downloader.OnlineMusicDownloadWorker { *; }
-keep class com.frito.music.downloader.DownloadRetryReceiver { *; }
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }
-dontwarn androidx.room.paging.**

# Clases opcionales excluidas (Rhino / JSSE / JVM desktop / jsoup re2j) referenciadas por Ktor, OkHttp, jsoup o NewPipeExtractor
-dontwarn org.mozilla.javascript.**
# Rhino (NewPipeExtractor): VMBridge se carga por reflexion (Class.forName)
-keep class org.mozilla.javascript.VMBridge* { *; }
-keep class org.mozilla.javascript.jdk18.** { *; }
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
-dontwarn javax.naming.**
-dontwarn java.lang.management.**
-dontwarn org.slf4j.impl.**
-dontwarn com.google.re2j.Matcher
-dontwarn com.google.re2j.Pattern
