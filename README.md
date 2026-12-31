# المقرأة الإمام الجزري — تطبيق تسجيل الحضور بالتعرف على الوجه

تطبيق أندرويد بلغة **Kotlin** و **Jetpack Compose** يعمل بالكامل دون اتصال بالإنترنت لتسجيل حضور الطلاب باستخدام:
- **Google ML Kit Face Detection** (النسخة المدمجة)
- **TensorFlow Lite + MobileFaceNet** (متجه وجه بـ 192 بُعداً + تشابه جيبي بحد `0.75`)
- **Room Database** (جدولا `students` و `attendance`)
- **CameraX**
- **ViewModel + StateFlow**
- صلاحية **`CAMERA` فقط** (تصدير CSV عبر منتقي النظام دون صلاحيات تخزين)

## تحميل التطبيق مباشرة على الجوال (دون كمبيوتر)
يحتوي المستودع على **GitHub Actions Workflow** يبني ملف `app-debug.apk` تلقائياً عند كل تحديث:
1. افتح تبويب **Releases** في المستودع واضغط على **`latest-apk`** ثم حمّل ملف **`app-debug.apk`** مباشرة وثبّته على هاتفك.
2. (أو من تبويب **Actions** → آخر عملية بناء → قسم **Artifacts** → `AlJazaariAttendance-debug-apk`).

## إضافة نموذج `MobileFaceNet.tflite` من الجوال
1. من متصفح الجوال افتح المسار `app/src/main/assets/` داخل هذا المستودع.
2. اضغط **Add file → Upload files** وارفع ملف النموذج بالاسم الدقيق: `MobileFaceNet.tflite` (المدخل `[1, 112, 112, 3]` FLOAT32، المخرج `[1, 192]` FLOAT32).
3. اضغط **Commit changes**، وسيبدأ **GitHub Actions** تلقائياً ببناء نسخة APK جديدة تحتوي على النموذج مدمجاً داخل التطبيق.
