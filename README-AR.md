# Tahriyne Studio — دليل البناء

## ما هذا المشروع
تطبيق أندرويد لإدارة ملفات APK وتعديلها: متصفح ملفات، محرر نصوص ومحرر DEX، فك وتجميع الموارد، توقيع التطبيقات، مركز أدوات، ومساعد ذكي داخل التطبيق.
اسم الحزمة: `io.github.abdurazaaqmohammed.MPManager`

## ما تحتاجه قبل البناء
- JDK 21 (يكفي 17 أو أحدث).
- Android SDK يحتوي على Platform 37 و Build-Tools حديثة.
- NDK نسخة `29.0.14206865` داخل مجلد SDK، لأن المشروع يبني مكتبة أصلية (native) أثناء البناء.
- `python3` في الطرفية، لأن خطوة بناء المكتبة الأصلية سكربت بايثون.
- اتصال بالإنترنت في أول بناء فقط، لتنزيل الاعتماديات.

## كيف تبني
1. أنشئ ملفاً باسم `local.properties` في جذر المشروع، وفيه سطر واحد:
   `sdk.dir=/المسار/إلى/android-sdk`
2. اضبط متغير البيئة `ANDROID_HOME` على مسار SDK نفسه. سكربت بناء المكتبة الأصلية يحتاجه، والبناء يفشل بدونه حتى لو كان `local.properties` صحيحاً.
3. من الطرفية داخل جذر المشروع:
   `./gradlew :app:assembleFullDebug`
4. الملف الناتج:
   `app/build/outputs/apk/full/debug/app-full-debug.apk`

لنسخة الإصدار استعمل `:app:assembleFullRelease` بدل الأمر السابق.

## التوقيع
مفتاح توقيع هذا المشروع غير مضمّن هنا، ولا توجد كلمات مرور في هذا الأرشيف.
- نسخة debug تُوقّع تلقائياً بمفتاح debug الافتراضي، وتُثبَّت على أي جهاز.
- لبناء نسخة release: أنشئ مفتاحك الخاص، ضعه في `app/release.keystore`، واضبط متغيرات البيئة `RELEASE_STORE_PASSWORD` و`RELEASE_KEY_ALIAS` و`RELEASE_KEY_PASSWORD`.
- مهم: تحديث تطبيق مثبَّت على الهاتف يتطلب نفس مفتاح التوقيع القديم. مفتاح جديد يعني تثبيتاً منفصلاً، لا تحديثاً.
- ملف المفتاح الافتراضي الذي كان داخل `app/src/main/assets/debug.keystore` غير مضمّن أيضاً، لذلك خاصية «توقيع APK» داخل التطبيق ستحتاج مفتاحاً يختاره المستخدم بدل المفتاح الافتراضي. البناء نفسه لا يتأثر.

## أين تبدأ القراءة في الكود
- `app/src/main/AndroidManifest.xml` — الشاشات والأذونات ونقطة الدخول.
- `app/src/main/java/io/github/abdurazaaqmohammed/ui/main/MainActivity.java` — الشاشة الرئيسية ومتصفح الملفات.
- `app/src/main/java/io/github/abdurazaaqmohammed/studio/StudioHomeActivity.java` — شاشة الاستوديو.
- `app/src/main/java/io/github/abdurazaaqmohammed/feature/system/ToolsHubActivity.java` — مركز الأدوات.
- `app/src/main/java/io/github/abdurazaaqmohammed/agent/AssistantChatFragment.java` — المساعد الذكي (المحادثة).
- `app/src/main/java/io/github/abdurazaaqmohammed/feature/apk/ApkInfoDialogs.java` — نافذة معلومات APK وقائمة «المزيد».
- `app/build.gradle` — إصدار التطبيق (versionCode و versionName) وإعدادات البناء والتوقيع.

## ملاحظات
- مكتبات طرف ثالث جاهزة موجودة في `app/libs`.
- الوحدات الفرعية (`sdk`, `plugin-sdk`, `packs`, `apkkit`, `zero-symbol-input-view`, `zero-symbol-input-view-v2`) مذكورة في `settings.gradle`، والبناء يحتاجها.
- مجلدات `build/` والملف `local.properties` غير مضمّنة في هذا الأرشيف، وهي تُنشأ عند البناء.
