# 药品记录（药品信息管理 App）

安卓端离线 App：拍照（或相册导入）存药盒 → 端上离线 OCR 识别并预填 6 个字段 → 人工核对保存 → 列表/搜索/详情/全屏看大图。数据全部存在手机本地（Room/SQLite），**App 无 INTERNET 权限，照片与文字不出手机**。

- 包名 `com.march.medrecord`，`versionName 1.1.2`（`versionCode 4`），minSdk 24 / targetSdk 34
- 交付物：`release/药品记录-v1.1.2-debug.apk`（62573957 字节，md5 `f38dbc0bd5ff33f9192a3628edb1cc6e`）；旧版 `release/药品记录-v1.1.1-debug.apk`（62591495 字节，md5 `e8a0ed4024cab3efcda7e6267f962ba7`）与 `release/药品记录-v1.1.0-debug.apk`（62557573 字节，md5 `e20889b56d8cdd664a803ab0c4368c40`）保留
- 验收证据：[`release/v1.1.2验收证据.md`](release/v1.1.2验收证据.md)（v1.1.2 键盘避让 + 发送到微信）、[`release/v1.1.1验收证据.md`](release/v1.1.1验收证据.md)（v1.1.1 OCR 药名修复）、[`release/v1.1验收证据.md`](release/v1.1验收证据.md)（v1.1）、[`release/P0验收证据.md`](release/P0验收证据.md)（v1.0）
- 方案与背景：[`release/技术方案分析.md`](release/技术方案分析.md)（v1.1 变更见文档开头「〇、2026-12-15 需求变更」）

## 当前状态（2026-12-15）

| 项 | 状态 |
|---|---|
| 构建 `gradle assembleDebug` | ✅ BUILD SUCCESSFUL |
| 单测 `gradle testDebugUnitTest` | ✅ 57 用例，0 失败（v1.1.2，原 48 + 新增 9，见 v1.1.2 验收证据第二节） |
| 真机：安装、冷启动（TotalTime 866ms，重装最终包后）、v1→v2 迁移、全屏看大图、拍照时间显示 | ✅ 红米 K40 / Android 13 实测 |
| 真机：编辑保存后拍照时间不变（5.4）、相册导入 OCR 预填 6 字段（7.4，Wi-Fi 在线）、搜索/删除级联回归（9.3） | ✅ 红米 K40 实测（2026-12-15 16:45–17:00，最终 APK 重装后） |
| 真机：飞行模式下 OCR 离线实测 | ⏳ 仍未做——手机 adb 走 Wi-Fi 5555，开飞行模式即断网（16:55 执行 `cmd connectivity airplane-mode enable` 后 `No route to host`）；离线 OCR 结论暂由 AVD `redmi_k40` 同一份 APK 补测（验收证据 7.3）+ 无 INTERNET 权限支撑 |
| v1.1.1 OCR 药名修复 | ✅ 单测 48 全绿 + 真机相册导入 OCR 预填复测（2026-12-15 19:48，logcat 见 v1.1.1 验收证据第五节） |
| v1.1.2 键盘不遮挡输入框 + 发送到微信（系统分享） | ✅ 单测 57 全绿 + 红米 K40 真机实测（2026-12-15 21:54–21:58，见 v1.1.2 验收证据） |
| 旧版 APK | `v1.0.0` 已删除；`release/` 保留 v1.1.0 与 v1.1.1 |

## v1.1.2 变更（相对 v1.1.1）

- **键盘弹起不遮挡正在填写的输入框**：`MainActivity` 的根容器 inset 由 `WindowInsets.systemBars` 改为 `WindowInsets.systemBars.union(WindowInsets.ime)`（edge-to-edge 下整棵树让出键盘高度，底部「保存」按钮抬到键盘上方可见/可点）；`FormScreen` 的 6 个 `OutlinedTextField` 包裹层加 `Modifier.bringIntoViewRequester(requester)` + `onFocusChanged` 获得焦点时 `requester.bringIntoView()`，并记录当前焦点 requester；滚动区 `onSizeChanged` 记录视口高度，`LaunchedEffect(viewportHeight)` 在键盘弹出/收起压矮视口后对最后焦点再 `bringIntoView()` 一次（可滚到「服用方式」「服用剂量」等最下方字段及其 error 提示）。不动数据库、6 字段与依赖。新增 `@OptIn(ExperimentalFoundationApi::class)`。
- **发送到微信（系统分享，不解锁互联网）**：新增纯函数 `util/ShareText.kt`——`format(medicine)` 固定输出 6 行带标签字段（药品名称/生产厂家/单片计量/整盒计量/服用方式/服用剂量），空值或空白写「未填写」不省略，有拍照时间时追加「拍照时间：yyyy-MM-dd HH:mm」；`util/Share.kt`——`ACTION_SEND` + `text/plain` + `EXTRA_TEXT`，`Intent.createChooser` 弹系统分享面板，`ActivityNotFoundException`/`SecurityException` 时 Toast 提示不崩溃。入口：`DetailScreen` 顶部 AppBar「分享」图标（contentDescription=发送到微信）与详情底部「发送到微信」按钮。发送不改数据；不引入微信 SDK，不新增权限（仍仅 CAMERA，无 INTERNET）。

## v1.1.1 变更（相对 v1.1.0）

- 修复 OCR 药名抽取：真机说明书正文句（「见上述证候者。」）被误当药名的缺陷。`OcrFieldExtractor.extractName` 改为三级优先级：显式「药名：」前缀 → 以剂型后缀结尾的候选行（优先紧邻汉语拼音行的配对）→ 第一候选行；`isNameCandidate` 排除说明书/主治/功效句关键词行及句号分号长句，但带剂型后缀且 ≤20 字的短行例外保留。其余字段、UI、流程、权限不变；未加依赖。

## v1.1 变更（相对 v1.0）

- **删 3 字段**：`batch_no`（产品批号）、`prod_date`（生产日期）、`expire_date`（有效期至）从表、表单、详情、搜索、列表全部移除；`DateValidator` 及其 14 个单测删除。
- **留 6 业务字段**：`name` 药品名称、`manufacturer` 生产厂家、`dose_per_unit` 单片计量、`pack_total` 整盒计量、`usage_method` 服用方式、`usage_dosage` 服用剂量。
- **数据库 v1 → v2 迁移**（`AppDatabase.MIGRATION_1_2`）：表重建（建新表→拷数据→删旧表→改名），非 destructive；新增 `photo_at` 列，老记录用该药最早一张照片的 `created_at` 回填。`photo` / `ocr_raw` / `field_record` 三张子表原样保留。
- **拍照时间**：`Medicine.photoAt` 存照片拍下/导入时刻（`PhotoStore.captureTime` = 文件 `lastModified`），列表显示日期、详情显示到分钟；编辑已有记录保存时保留原值，不刷新成保存时刻。
- **全屏看大图**：详情页点缩略图 → 黑底全屏 `Dialog`（`ContentScale.Fit`，多张可左右翻），返回键先关大图再回详情。
- **离线 OCR 预填**：ML Kit Text Recognition v2 中文 bundled 模型（`com.google.mlkit:text-recognition-chinese:16.0.1`，模型打进 APK）。拍照/导入后 `OcrEngine` 识别 → `OcrFieldExtractor` 按规则抠 6 字段 → `MedViewModel.applyOcrResult` 只填空白字段并提示「已从照片识别，请核对后保存」；认不出留空、不编造、**不自动保存**；手工录入入口保留。
- **权限最小化**：清单用 `tools:node="remove"` 剔除 ML Kit 传递带来的 `INTERNET` / `ACCESS_NETWORK_STATE`，最终 APK 只有 `CAMERA`。

## 目录

```
药品信息管理App/
├── README.md                     # 本文件
├── build.gradle / settings.gradle / gradle.properties
├── build-env/
│   ├── env.sh                    # source 后提供 JDK17 / Android SDK / gradle-8.7（见下）
│   └── android-sdk/ jdk-17.../ gradle-8.7/   # 本地构建环境（.gitignore 排除，仅 env.sh 入库）
├── app/
│   ├── build.gradle              # versionCode 3 / versionName 1.1.1 / ML Kit / Room / Compose / CameraX
│   ├── schemas/com.march.medrecord.data.AppDatabase/{1,2}.json   # Room 导出 schema
│   └── src/
│       ├── main/AndroidManifest.xml
│       ├── main/java/com/march/medrecord/
│       │   ├── MainActivity.kt  MedRecordApp.kt
│       │   ├── data/            AppDatabase.kt（v2 + MIGRATION_1_2）、Medicine.kt、MedicineDao.kt、OcrRaw.kt
│       │   ├── ocr/             OcrEngine.kt（ML Kit bundled）、OcrFieldExtractor.kt（6 字段规则）
│       │   ├── ui/              HomeScreen / FormScreen / DetailScreen（大图 Dialog）/ CameraScreen / MedViewModel
│       │   └── util/            PhotoStore.kt（captureTime / 清理孤儿）、TimeFormat.kt
│       └── test/java/com/march/medrecord/
│           ├── BeginFormDraftTest.kt（5） OcrPrefillTest.kt（9）
│           ├── data/ MedicineDaoTest.kt（9） MigrationTest.kt（1） PersistenceTest.kt（1）
│           ├── ocr/ OcrFieldExtractorTest.kt（12）
│           └── util/ PhotoStoreTest.kt（8）
├── tools/
│   ├── ui.py                     # 真机 uiautomator 辅助（tap/找控件/截图）
│   └── testdata/medbox_sample.png、medbox_sample2.png   # OCR 样图（白底黑字模拟药盒）
└── release/
    ├── 药品记录-v1.1.1-debug.apk  # 交付 APK（md5 e8a0ed4024cab3efcda7e6267f962ba7）
    ├── 药品记录-v1.1.0-debug.apk  # 旧版保留（md5 e20889b56d8cdd664a803ab0c4368c40）
    ├── v1.1验收证据.md           # v1.1 逐条验收原始输出
    ├── P0验收证据.md             # v1.0 验收记录（历史）
    └── 技术方案分析.md            # 方案文档（含 v1.1 变更说明）
```

## 构建与测试

构建环境在 `build-env/`（JDK 17、Android SDK 34、Gradle 8.7 已就位；`GRADLE_USER_HOME` 必须在 /tmp，不能放 /vol1）：

```bash
cd 药品信息管理App
source build-env/env.sh
gradle --offline assembleDebug     # 产物 app/build/outputs/apk/debug/app-debug.apk
gradle --offline testDebugUnitTest # 57 个单测（Robolectric + 真实 Room/SQLite）
```

- `env.sh` 已设 `JAVA_HOME`、`ANDROID_SDK_ROOT`、`GRADLE_USER_HOME=/tmp/gradle-home`、`ANDROID_USER_HOME=/tmp/android-home`、`PATH`（含 gradle-8.7/bin 与 platform-tools）。
- 首次构建 ML Kit 依赖需要联网（maven 阿里云镜像）；之后可 `--offline`。
- 打包提交：`cp app/build/outputs/apk/debug/app-debug.apk release/药品记录-v1.1.2-debug.apk`（debug 包自签，可侧载）。
- 真机安装（红米/MIUI 若报 `INSTALL_FAILED_USER_RESTRICTED`，用 session 安装并循环点「继续安装」，见 `经验笔记/12-安卓App与OCR.md` AND-10）：
  `adb -s <ip>:5555 install -r release/药品记录-v1.1.2-debug.apk`

## 技术栈

Kotlin 1.9 + Jetpack Compose（BOM 2024.06.00 / Material 3）· CameraX 1.3.4 · Room 2.6.1（KSP，`room.schemaLocation=app/schemas`）· ML Kit `text-recognition-chinese:16.0.1`（bundled 离线中文 OCR）· Coil 2.5.0 · Kotlin Coroutines 1.8.1 · 测试 JUnit 4.13.2 + Robolectric 4.12.2 + coroutines-test 1.8.1。

## 下载

- Releases 页面：<https://github.com/ArthurXAi/medrecord/releases/latest>
- 最新版 v1.1.2 安装包：`release/药品记录-v1.1.2-debug.apk`（md5 `f38dbc0bd5ff33f9192a3628edb1cc6e`）
- 安装：`adb install -r <apk>`，或手机浏览器从 Release 附件下载安装（debug 自签包，需允许安装未知来源）

## 开源许可

本项目以 [MIT License](LICENSE) 开源。
