# <img src="./app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="48"> Tahriyne Studio

مدير ملفات وأدوات APK لأندرويد: تفكيك، تعديل، إعادة بناء وتوقيع، مع مساعد ذكي يفهم المشروع الذي تعمل عليه.

من صنع محمد الطهريني.

## ما يفعله التطبيق

| المجال | ما يوجد فيه |
|---|---|
| الملفات | تصفح بنافذتين، بحث حتى داخل الأرشيف، الأرشيف يُفتح كمجلد، سلة المهملات، بصمات التحقق، صلاحيات root وShizuku وDhizuku |
| أدوات APK | تثبيت وتوقيع، تفكيك وإعادة بناء، تعديل الـmanifest والموارد، تصفح عدة dex، محرر dex وARSC، تفكيك JADX، كشف الحماية، وضع LSPatch، تعديل المكتبات الأصلية |
| المحررات | نص وsmali مع تلوين، فك AXML، محرر hex، مقارنة نصوص، تنسيق منظم |
| الشبكة | خوادم وعملاء FTP وSFTP وFTPS، WebDAV وSMB، ملفات تعريف محفوظة |
| الأدوات | شل، عارض SQLite، logcat، OCR، تفريغ الأقسام، أدوات boot، مفكك ARM64، تشفير ملفات، محرر سمات |
| المساعد | محادثة ذكية داخل التطبيق تقرأ وتبحث وتعدل وتبني وتوقّع في الشاشة التي أنت فيها، عبر مزوّدك على الإنترنت أو بلا إنترنت على الهاتف |

## التثبيت

حمّل آخر APK من [الإصدارات](https://github.com/sbjmohammed295-boop/tahriyne-studio/releases). أندرويد 6.0 أو أحدث.

النسخ المنشورة هنا نسخ تجريبية موقّعة بمفتاح debug، لذلك تُثبَّت فوق بعضها وتحفظ بياناتك. ليست نسخ Play Store.

## المساعد وMedBack

المساعد يعمل بواجهتين خلف حلقة واحدة:

- **على الإنترنت**: أي مزوّد متوافق مع OpenAI، بما فيه المجاني بلا مفتاح. المزوّد المجاني لا تُرسل إليه قائمة الأدوات، ويعمل بجواب واحد كل 45 ثانية، وهذا حد المزوّد نفسه.
- **على الهاتف**: موديل محلي صغير (Qwen3.5 0.8B، 533 ميغا، Apache-2.0)، يُحمَّل من داخل التطبيق، ويُتحقق من حجمه وsha256 قبل تشغيله. يعمل بلا إنترنت، لكنه صغير: توقّع جوابات أقصر وأخطاء أكثر، خاصة في smali.

ما لا يفعله: لا يساعد في تجاوز حماية تطبيق آخر، ولا يقول إن تعديلاً يعمل قبل أن يُبنى ويُجرَّب، ولا يساعد في إرسال فيروس إلى جهاز شخص آخر. وما عدا ذلك على ملفاتك وهاتفك مفتوح.

## الدعم

- تلغرام: [@mohammedtahriyne](https://t.me/mohammedtahriyne)
- يوتيوب: [@mohammedtahriyne](https://youtube.com/@mohammedtahriyne)
- PayPal: [medmed24@live.fr](https://www.paypal.com/donate/?business=medmed24%40live.fr&no_recurring=0&item_name=Support+Tahriyne+Studio)

## الرخصة

Tahriyne Studio برنامج حر بترخيص [GNU GPL v3](LICENSE). مبني جزئياً على كود مفتوح المصدر لـ Abdurazaaq Mohammed ومطورين آخرين، بترخيص GPL v3 وتراخيص أخرى، مع الحفاظ على جميع حقوق النشر الأصلية. القائمة الكاملة للمشاريع مفتوحة المصدر وتراخيصها داخل التطبيق في شاشة About.

## البناء من المصدر

اسم الحزمة: `io.github.abdurazaaqmohammed.MPManager` (يبقى كما هو حتى تُثبَّت التحديثات فوق النسخ المثبتة).

### ما تحتاجه قبل البناء
- JDK 21 (يكفي 17 أو أحدث).
- Android SDK يحتوي على Platform 37 و Build-Tools حديثة.
- NDK نسخة `29.0.14206865` داخل مجلد SDK، لأن المشروع يبني مكتبة أصلية (native) أثناء البناء.
- `python3` في الطرفية، لأن خطوة بناء المكتبة الأصلية سكربت بايثون.
- اتصال بالإنترنت في أول بناء فقط، لتنزيل الاعتماديات.

### كيف تبني
1. أنشئ ملفاً باسم `local.properties` في جذر المشروع، وفيه سطر واحد:
   `sdk.dir=/المسار/إلى/android-sdk`
2. اضبط متغير البيئة `ANDROID_HOME` على مسار SDK نفسه. سكربت بناء المكتبة الأصلية يحتاجه، والبناء يفشل بدونه حتى لو كان `local.properties` صحيحاً.
3. من الطرفية داخل جذر المشروع:
   `./gradlew :app:assembleFullDebug`
4. الملف الناتج:
   `app/build/outputs/apk/full/debug/app-full-debug.apk`

لنسخة الإصدار استعمل `:app:assembleFullRelease` بدل الأمر السابق.

### التوقيع
لا توجد كلمات مرور ولا مفاتيح خاصة في هذا المستودع.
- نسخة debug تُوقّع تلقائياً بمفتاح debug الافتراضي المضمّن في `app/src/main/assets/debug.keystore`، وتُثبَّت على أي جهاز. هذا المفتاح مفتاح تجريبي معروف، وليس سراً.
- لبناء نسخة release: أنشئ مفتاحك الخاص، ضعه في `app/release.keystore`، واضبط متغيرات البيئة `RELEASE_STORE_PASSWORD` و`RELEASE_KEY_ALIAS` و`RELEASE_KEY_PASSWORD`.
- مهم: تحديث تطبيق مثبَّت على الهاتف يتطلب نفس مفتاح التوقيع القديم. مفتاح جديد يعني تثبيتاً منفصلاً، لا تحديثاً.

### أين تبدأ القراءة في الكود
- `app/src/main/AndroidManifest.xml` — الشاشات والأذونات ونقطة الدخول.
- `app/src/main/java/io/github/abdurazaaqmohammed/ui/main/MainActivity.java` — الشاشة الرئيسية ومتصفح الملفات.
- `app/src/main/java/io/github/abdurazaaqmohammed/studio/StudioHomeActivity.java` — شاشة الاستوديو.
- `app/src/main/java/io/github/abdurazaaqmohammed/feature/system/ToolsHubActivity.java` — مركز الأدوات.
- `app/src/main/java/io/github/abdurazaaqmohammed/agent/AssistantChatFragment.java` — المساعد الذكي (المحادثة).
- `app/src/main/java/io/github/abdurazaaqmohammed/medback/` — MedBack: الحلقة والواجهات والذاكرة وإدارة الموديل.
- `app/build.gradle` — إصدار التطبيق (versionCode و versionName) وإعدادات البناء والتوقيع.

### ملاحظات
- مكتبات طرف ثالث جاهزة موجودة في `app/libs`.
- الوحدات الفرعية (`sdk`, `plugin-sdk`, `packs`, `apkkit`, `zero-symbol-input-view`, `zero-symbol-input-view-v2`) مذكورة في `settings.gradle`، والبناء يحتاجها.
- مجلدات `build/` والملف `local.properties` غير مضمّنة في هذا المستودع، وهي تُنشأ عند البناء.
