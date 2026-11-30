import 'dart:io';
import 'package:flutter/services.dart';

/// Resolves the staged OSS font path when present locally, or null in clean checkouts.
String? optionalDisplayFontPath() {
  for (final path in const [
    '../output/oss/asset-sources/assets/fonts/GenSenRoundedTW-B.ttf',
    'assets/fonts/GenSenRoundedTW-B.ttf',
  ]) {
    if (File(path).existsSync()) return path;
  }
  return null;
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
