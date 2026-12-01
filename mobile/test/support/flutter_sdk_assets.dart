import 'dart:io';

/// 从实际测试运行器或显式 SDK 环境变量定位官方字体，避免绑定某位组员的磁盘。
String get materialIconsFontPath {
  final roots = <Directory>[];
  final configured = Platform.environment['FLUTTER_ROOT'];
  if (configured != null && configured.isNotEmpty) {
    roots.add(Directory(configured));
  }
  var current = File(Platform.resolvedExecutable).parent;
  for (var depth = 0; depth < 12; depth++) {
    roots.add(current);
    final parent = current.parent;
    if (parent.path == current.path) break;
    current = parent;
  }
  for (final root in roots) {
    final file = File(
      '${root.path}/bin/cache/artifacts/material_fonts/MaterialIcons-Regular.otf',
    );
    if (file.existsSync()) return file.path;
  }
  throw StateError(
    '无法定位 Flutter MaterialIcons 字体；请通过 flutter test 运行或设置 FLUTTER_ROOT。',
  );
}

/// 跨平台定位用于测试渲染的系统 UI/中文字体，避免硬编码 Windows 路径。
String get systemUiFontPath {
  const candidates = <String>[
    'C:/Windows/Fonts/msyh.ttc',
    'C:/Windows/Fonts/msyh.ttf',
    '/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc',
    '/usr/share/fonts/noto-cjk/NotoSansCJK-Regular.ttc',
    '/usr/share/fonts/truetype/noto/NotoSansCJK-Regular.ttc',
    '/usr/share/fonts/truetype/wqy/wqy-zenhei.ttc',
    '/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf',
    '/System/Library/Fonts/PingFang.ttc',
    '/System/Library/Fonts/Helvetica.ttc',
  ];
  for (final path in candidates) {
    if (File(path).existsSync()) return path;
  }
  final icons = File(materialIconsFontPath);
  final roboto = File('${icons.parent.path}/Roboto-Regular.ttf');
  if (roboto.existsSync()) return roboto.path;
  return icons.path;
}
