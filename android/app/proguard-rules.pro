-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-keep class kotlinx.serialization.** { *; }
-keepclassmembers class * {
    @kotlinx.serialization.* <fields>;
    @kotlinx.serialization.* <methods>;
}
-keepclassmembers class *$$serializer { *; }
-keep class com.plotter.protocol.** { *; }
-keep class com.plotter.app.ui.navigation.**Route* { *; }
-keep class com.plotter.app.ui.features.library.SavedDesign* { *; }
-keep class com.plotter.app.ui.features.library.CompactPolyline* { *; }
-keep class com.plotter.app.ui.features.library.SavedParamEntry* { *; }
-keep class org.koin.** { *; }
-keep class okhttp3.** { *; }
-keep class okio.** { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
-keep class androidx.camera.** { *; }
-keep class zxingcpp.** { *; }
-keep class org.locationtech.jts.geom.** { *; }
-dontwarn java.awt.**
-dontwarn javax.xml.stream.**
-dontwarn org.locationtech.jts.awt.**
-dontwarn org.locationtech.jts.io.kml.**
-dontwarn org.locationtech.jts.util.TestBuilderProxy