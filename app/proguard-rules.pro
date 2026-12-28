-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.arthenica.** { *; }
-dontwarn com.arthenica.**
-dontwarn org.slf4j.**
