# FINDER – Smart File Manager

**حزمة التطبيق (Package Name):** `com.finder.smartfiles`
**اسم التطبيق الظاهر:** **FINDER – Smart File Manager**
**النوع:** تطبيق أندرويد ذكي لإدارة الملفات والتخزين — محرك فهرسة وبحث محلي أولاً.

---

## الأولوية الأولى: محرك الفهرسة والبحث المحلي (Core Engine)

قلب التطبيق هو محرك الفهرسة والبحث، ويعمل **بالكامل بدون إنترنت**:

| المكوّن | الوصف |
|---|---|
| `FileScanner` | مسح الملفات عبر MediaStore + File API + SAF، مسح تدريجي (Incremental) قابل للاستئناف |
| `IndexingWorker` | فهرسة في الخلفية عبر WorkManager مع تتبع التقدم والإلغاء |
| `ExtractorRegistry` | استخراج النصوص: PDF (PDFBox) / DOCX / XLSX / PPTX (محلّي OOXML) / TXT / RTF / ZIP / OCR (Tesseract عربي + إنجليزي مدمج داخل التطبيق) / DOC-XLS-PPT قديمة (Apache POI) |
| `FinderDatabase` | Room + **SQLite FTS5** للفهرسة النصية الكاملة مع `bm25()` و`snippet()` |
| `SearchEngine` | بحث متعدد الطبقات: اسم الملف (مطابقة/جزئية/ضبابية مع تحمل الأخطاء المطبعية) + بحث كامل النص + بحث دلالي محلي (TF-IDF + Cosine) |
| `TfIdfIndex` | فهرس متجهي محلي للبحث الدلالي بدون إنترنت، مع تطبيع عربي (الهمزات، التشكيل، المدود) |
| `DuplicateFinder` | كشف الملفات المكررة بـ SHA-256 + كشف الصور المتشابهة بـ dHash |

## الميزات

- لوحة تحكم ذكية (إحصائيات التخزين والملفات حسب الفئة).
- تصنيف تلقائي للملفات (صور، فيديو، مستندات طبية/مالية/تعليمية...).
- بحث ذكي داخل محتوى المستندات مع عرض مقتطف النص المطابق ودرجة الصلاحية.
- محلل التخزين: أكبر الملفات، المجلدات، المكررات، الفارغة، القديمة.
- منظّم الملفات (اقتراحات + تراجع Undo — لا حذف تلقائي أبداً).
- واجهة Material Design 3، وضع فاتح/داكن، دعم كامل للعربية وRTL.

## بناء APK

1. افتح المشروع في **Android Studio** (Koala أو أحدث) — سيُنزّل Gradle والإضافات تلقائياً.
2. `Build > Build Bundle(s) / APK(s) > Build APK(s)`.
3. الناتج: `app/build/outputs/apk/debug/app-debug.apk` (حزمة `.debug`) و `app-release.apk` (موقع بمفتاح debug جاهز للتثبيت).

أو من سطر الأوامر (يتطلب JDK 17 و Android SDK):

```bash
./gradlew assembleDebug      # APK تطويري
./gradlew assembleRelease    # APK إصدار (موقّع بمفتاح debug — استخدم مفتاحك للنشر)
./gradlew test               # اختبارات المحرك (JVM)
```

> ملاحظة: إن فشل تنزيل إحدى المكتبات، حدّث رقم الإصدار في `gradle/libs.versions.toml` إلى الأحدث المتاح.

## هيكل المشروع

```
app/src/main/java/com/finder/smartfiles/
├── data/          # Room (FTS5), النماذج, المستودعات
├── indexing/      # الماسح, عامل الفهرسة, TF-IDF, محركات الاستخراج
├── search/        # محرك البحث متعدد الطبقات, المطابقة الضبابية, الرتبة
├── analysis/      # التكرار, التحليل التخزيني, dHash
├── core/          # أدوات (تطبيع عربي, هاش, أحجام)
└── ui/            # Compose + Material 3 (الشاشات, ViewModels, Theme)
```

## التوثيق

- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — البنية التقنية ومحرك البحث.
- [docs/PERMISSIONS_PRIVACY.md](docs/PERMISSIONS_PRIVACY.md) — الأذونات والخصوصية.
- [docs/TESTING.md](docs/TESTING.md) — خطة واختبارات الجودة.
- [docs/KNOWN_LIMITATIONS.md](docs/KNOWN_LIMITATIONS.md) — القيود المعروفة.

## الخصوصية

كل الفهرسة والبحث يتم محلياً على الجهاز. لا يتم رفع أي محتوى ملفات خارج الهاتف.
الميزات الذكية عبر الإنترنت اختيارية ومعطّلة افتراضياً وتشغل فقط بموافقة صريحة.
