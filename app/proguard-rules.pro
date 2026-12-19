# Keep youtubedl-android JNI & Jackson/mapper classes
-keep class com.yausername.** { *; }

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
