# Keep youtubedl-android JNI & Jackson/mapper classes
-keep class com.yausername.** { *; }

# Keep Apache Commons Compress ZIP extra-field classes instantiated via reflection
# by youtubedl-common's ZipUtils.unzip() when extracting libpython.zip.so / libaria2c.zip.so
-keep class org.apache.commons.compress.archivers.zip.** { *; }

# Keep WebView JavascriptInterface bridge methods
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes *Annotation*

# Keep model enums used with valueOf()
-keepclassmembers enum com.sdm.mobile.model.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
