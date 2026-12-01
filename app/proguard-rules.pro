# ---- Apache POI (legacy Office) — heavy reflection & AWT references ----
-keep class org.apache.poi.** { *; }
-dontwarn org.apache.poi.**
-dontwarn java.awt.**
-dontwarn javax.**
-dontwarn javax.naming.**
-dontwarn org.apache.commons.**
-dontwarn org.apache.logging.**
-dontwarn org.apache.xmlgraphics.**
-dontwarn org.openxmlformats.**
-dontwarn org.w3c.**
-dontwarn org.etsi.**
-dontwarn org.xml.**
-dontwarn xerces.**
-dontwarn com.graphbuilder.**
-dontwarn sun.misc.**
-dontwarn org.osgi.**

# ---- PDFBox-Android ----
-keep class com.tom_roush.pdfbox.** { *; }
-dontwarn com.tom_roush.pdfbox.**

# ---- Tesseract OCR (tesseract4android) ----
-keep class com.googlecode.tesseract.** { *; }
-keep class cz.adaptech.** { *; }
-dontwarn com.googlecode.tesseract.**

# ---- Kotlin coroutines internals ----
-dontwarn kotlinx.coroutines.**
