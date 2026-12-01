import 'dart:io';
import 'package:flutter/services.dart';
import 'flutter_sdk_assets.dart';

/// Resolves the staged OSS font path when present locally, or falls back to
/// the cross-platform system UI font in clean checkouts and Linux CI runners.
String? optionalDisplayFontPath() {
  for (final path in const [
    '../output/oss/asset-sources/assets/fonts/GenSenRoundedTW-B.ttf',
    'assets/fonts/GenSenRoundedTW-B.ttf',
  ]) {
    if (File(path).existsSync()) return path;
  }
  return systemUiFontPath;
}

Future<void> loadOptionalTestFonts(Iterable<String> families) async {
  final path = optionalDisplayFontPath();
  if (path == null) return;
  final bytes = File(path).readAsBytesSync();
  for (final family in families) {
    final loader = FontLoader(family)
      ..addFont(Future.value(ByteData.sublistView(bytes)));
    await loader.load();
  }
}
