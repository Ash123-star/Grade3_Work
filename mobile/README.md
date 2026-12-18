# 潘多拉 Flutter 客户端

Flutter 工程位于本目录。默认使用 HTTP Repository，离线演示需显式传入 `USE_MOCK=true`。Mock、接口夹具或历史截图均不能证明真实服务链路完成。当前设计、契约与待验收项从 [文档索引](docs/README.md) 进入。

## 运行

使用支持 `pubspec.yaml` 中 Dart `^3.10.7` 的 Flutter SDK、Android SDK 和 JDK 17；依赖版本以 `pubspec.lock` 为准。在本目录执行：

```powershell
flutter pub get
flutter run --dart-define=USE_MOCK=true
# 本地 Android 模拟器连接后端
flutter run --dart-define=USE_MOCK=false --dart-define=API_BASE_URL=http://10.0.2.2:8080/api
```

未覆盖 `API_BASE_URL` 时使用 `lib/core/config.dart` 中的地址。切换 `dart-define` 必须停止后重新运行；Hot Reload 不会更新编译期参数。移动端不提供自行注册，旧注册链接返回登录页。员工账号由指定管理员在材料归档后开通。客户端不直接连接数据库，不保存或调用 DeepSeek API Key。

需要浏览器预览时可运行 `flutter run -d web-server --web-hostname 127.0.0.1 --web-port 5175`；独立 Web 管理端位于仓库 `web/`。

## Windows 依赖修复

中文账号导致 Pub 缓存 URI 错误时，在仓库根目录执行：

```powershell
powershell -ExecutionPolicy Bypass -File scripts/repair-flutter-pub-cache.ps1 -FlutterSdk D:/flutter -CachePath D:/FlutterPubCache
powershell -ExecutionPolicy Bypass -File scripts/prepare-flutter-sqlite.ps1
```

首个脚本默认离线使用锁文件，缺包时加 `-Online`，完成后重启 IDE。SQLite 脚本从官方 Release 获取锁定版本并校验 SHA-256，缓存位于被忽略的 `.native-cache/`；`flutter clean` 后重新执行，可用 `-Architectures x64` 或 `-LocalAssetDirectory <目录>`。脚本不构建 APK。

跨盘插件构建目录由 `android/build.gradle.kts` 管理；修改配置后执行 Android Studio 的 Gradle Sync。

## 代码与素材

移动端共用 `lib/shared/paper/` 的手绘贴纸组件（v02 r8）。表单、搜索和下拉字段使用 `PaperInput`，由应用主题和 `PaperScope` 共用暖白底色、聚焦笔触与错误状态。原生文本控件负责输入法、自动填充和校验。单选使用 `PaperFilter`，多选使用 `PaperFilterGrid` 和 `PaperFilter(multiple: true)`，业务页保留原有选中值、权限和提交回调。任务标签用 `PaperPalette` 提供 12 个推荐色、HSV 色盘和六位 HEX 输入，按 `#RRGGBB` 提交。派发任务时，多行编辑框的图标与首行对齐；附件入口显示单文件 10 MB 上限。客户目录快捷筛选用 `PaperRail` 单行横滑，其他多选网格在窄屏或大字号下改为单列。导航、标签和普通单选用横向荧光笔，只有选择日期时使用 `PaperMarkKind.date` 手绘圈。

现有页面仍有专用按钮、弹窗和卡片，尚未逐页完成视觉验收。重点回归 `test/paper_test.dart`、`test/task_label_selector_test.dart`、`test/crm_sharing_test.dart` 和 `test/attachment_assignment_http_test.dart`。模拟器检查不能代替真机输入法、TalkBack 和真实附件上传验收。

`lib/core` 管理配置、OSS 资源加载（`OssAssetBundle`）和状态，`routing` 管理路由，`data` 管理模型及 HTTP 数据源，`mock/` 隔离离线演示与夹具，`features/` 按业务拆分为 `home`、`tasks`、`logs`、`profile`、`management`、`calendar`、`ai_map`、`crm`、`personal_todos`、`settings`、`common`，`shared/` 按 `assets`、`calendar`、`navigation`、`pickers`、`widgets` 分类，`theme` 管理主题。原本地包 `packages/cute_ui` 以及 `forui`、`flutter_svg` 依赖已移除，保留用到的轻量组件收敛至 `shared/widgets/cute_components.dart`。导航顺序为首页、公司、日志、AI地图、我的，默认首页。

运行时图片与字体素材（`GenSenRoundedTW-B.ttf`、`sunshine/icons/*`、`sunshine/mascots/*`、`icon_desktop.png`）已迁出 Git 并存放于阿里云私有 OSS（`oss://panduola-work/workpanel/asset-sources/`），客户端通过 `OssAssetBundle` 与 `OssAssetImage` 运行时加载并本地磁盘缓存，离线或测试缺失时平滑回退系统字体与矢量图标。仓库本地仅保留 Android 原生启动图标/启动页 XML 以及 `assets/licenses/` 中的许可证文件（不得删除）；历史 OpenMoji 署名已随归档素材存至 `oss://panduola-work/workpanel/repo-archive/openmoji/`。

## 验证与产物

后续开发按 [仓库流程](../docs/development-workflow.md) 集中验收，常用命令为 `flutter analyze` 和 `flutter test --dart-define=USE_MOCK=true`。真实服务专项需按各自测试文件的环境要求显式启用，不可对业务数据库盲目运行写入测试。

截图、命令日志、临时原型和诊断结果统一放仓库根目录 `output/`（Git 忽略），或本地 `.diagnostics/`。仓库只保留必要的结论、命令、环境、退出码和未解决问题；旧截图和阶段交付记录从 Git 历史查询。最新已记录自动化结果和设备/供应商限制见 [统一验证入口](../docs/backend-validation.md)，历史失败数不能作为当前状态。本次文档整理未执行业务测试。

统一客户端验收入口：`powershell -ExecutionPolicy Bypass -File ../scripts/test-flutter.ps1 -Flutter D:/flutter/bin/flutter.bat`，分别运行HTTP与Mock分组；需要实际服务的opt-in用例按脚本和测试文件显式启用。
