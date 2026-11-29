# Scriptable Android (Kotlin · Compose · QuickJS · Glance)
Open this folder in Android Studio (Koala+), let it sync (it generates the Gradle wrapper), run on API 26+.
用 Android Studio 打开本目录,同步后即可运行(API 26+)。

- JS engine / JS 引擎: QuickJS (`quickjs-kt`); `assets/prelude.js` implements the Scriptable-style API
- Widgets / 小组件: Jetpack Glance, picks a script on placement / 添加时选择脚本
- URL scheme: `scriptable://run?scriptName=Foo&key=value` (asks for confirmation / 需确认)
- Share sheet text → `args.plainTexts` / 分享文本 → `args.plainTexts`
- Quick Settings tile, dynamic app shortcuts, Material You, encrypted Keychain, WorkManager notifications
