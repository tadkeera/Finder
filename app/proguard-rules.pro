# Keep ML Kit / POI / PDFBox entry points
-keep class com.tom_roush.pdfbox.** { *; }
-keep class org.apache.poi.** { *; }
-dontwarn org.apache.poi.**
-dontwarn java.awt.**
-dontwarn javax.**
-keep class com.google.mlkit.** { *; }
