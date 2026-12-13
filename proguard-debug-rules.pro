# androidx.webkit brings kotlin-stdlib, androidx.core and lifecycle into the app: AGP then leaves them out of the test APK,
# so AndroidX Test (ActivityScenario's Lifecycle, Kotlin) uses the app's copies, which R8 would shrink to what the app needs.
-keep class kotlin.** { *; }
-keep class androidx.core.** { *; }
-keep class androidx.collection.** { *; }
-keep class androidx.lifecycle.** { *; }
-keep class androidx.arch.core.** { *; }
# The instrumented tests call these classes of the debug build directly: R8 must neither drop, inline nor rename them.
-keep class org.ganimede.suggestions.Reply { *; }
-keep class org.ganimede.suggestions.core.Ask { *; }
-keep class org.ganimede.suggestions.core.Body { *; }
-keepclassmembers class org.ganimede.suggestions.SuggestProvider { public static java.lang.String address(android.net.Uri); }
# ProviderConnectionTest invokes the real network path with a loopback URL.
-keepclassmembers class org.ganimede.suggestions.SuggestProvider { static java.util.List fetch(java.lang.String, android.os.CancellationSignal); }
-keepclassmembers class org.ganimede.suggestions.SuggestProvider {
    static java.util.List fetch(java.net.Inet4Address, java.net.URL, android.os.CancellationSignal);
    static javax.net.ssl.SSLContext retryTls();
}
# P2: CleanPhoto (CleanPhotoTest), Crop and CropView.crop (PhotoScreenFlow), the test's Starter and Sender, PhotoHost.
-keep class org.ganimede.suggestions.CleanPhoto { *; }
-keep class org.ganimede.suggestions.core.Crop { *; }
-keep interface org.ganimede.suggestions.PhotoScreen$* { *; }
-keepclassmembers class org.ganimede.suggestions.CropView { public org.ganimede.suggestions.core.Crop crop(); }
-keep class org.ganimede.suggestions.PhotoHost { *; }
# ProviderPhotoTest exercises the real sender and its single worker.
-keep class org.ganimede.suggestions.Sender { *; }
# Photos (androidTest) writes the EXIF of its test photos with the same AndroidX class the app reads them with.
-keepclassmembers class androidx.exifinterface.media.ExifInterface { public <init>(java.lang.String); public void setAttribute(java.lang.String, java.lang.String); public void saveAttributes(); }

# P4: real client/lifecycle under an offline document fixture; LensActivityFlow asks the same WebView feature as Lens.
-keep class androidx.webkit.WebViewFeature { public *; }
-keep class androidx.webkit.WebSettingsCompat { public *; }
-keep class org.ganimede.suggestions.LensHost { *; }
-keep class org.ganimede.suggestions.LensActivity { *; }
-keep class org.ganimede.suggestions.core.PhotoEngines$Result { *; }
