import 'dart:typed_data';
import 'package:flutter/material.dart';
import 'package:pandora_mobile/theme/sunshine_palette.dart';

/// Loads an OSS-served asset via [DefaultAssetBundle] and falls back cleanly
/// when the asset is absent offline or in widget tests without throwing into
/// Flutter's image resource error handler.
class OssAssetImage extends StatefulWidget {
  const OssAssetImage(
    this.path, {
    super.key,
    this.width,
    this.height,
    this.fit = BoxFit.contain,
    this.excludeFromSemantics = true,
    this.fallback,
  });

  final String path;
  final double? width;
  final double? height;
  final BoxFit fit;
  final bool excludeFromSemantics;
  final Widget? fallback;

  @override
  State<OssAssetImage> createState() => _OssAssetImageState();
}

class _OssAssetImageState extends State<OssAssetImage> {
  static final _memoryCache = <String, Uint8List>{};
  AssetBundle? _bundle;
  Uint8List? _bytes;
  int _requestId = 0;

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    final bundle = DefaultAssetBundle.of(context);
    if (!identical(bundle, _bundle)) {
      _bundle = bundle;
      _load();
    }
  }

  @override
  void didUpdateWidget(covariant OssAssetImage oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.path != widget.path) {
      _load();
    }
  }

  String _cacheKey(AssetBundle bundle) =>
      '${identityHashCode(bundle)}:${widget.path}';

  void _load() {
    final bundle = _bundle;
    if (bundle == null) return;
    final key = _cacheKey(bundle);
    final cached = _memoryCache[key];
    if (cached != null) {
      _bytes = cached;
      return;
    }
    _bytes = null;
    final id = ++_requestId;
    () async {
      try {
        final data = await bundle.load(widget.path);
        final bytes = data.buffer.asUint8List(
          data.offsetInBytes,
          data.lengthInBytes,
        );
        if (bytes.isEmpty) return;
        _memoryCache[key] = bytes;
        if (mounted && id == _requestId) {
          setState(() => _bytes = bytes);
        }
      } catch (_) {
        // Offline before first OSS sync or absent in widget tests: show fallback.
      }
    }();
  }

  Widget _fallback() =>
      widget.fallback ?? SizedBox(width: widget.width, height: widget.height);

  @override
  Widget build(BuildContext context) {
    final bytes = _bytes;
    if (bytes == null) return _fallback();
    return Image.memory(
      bytes,
      width: widget.width,
      height: widget.height,
      fit: widget.fit,
      excludeFromSemantics: widget.excludeFromSemantics,
      errorBuilder: (_, _, _) => _fallback(),
    );
  }
}

/// Active sunshine asset logical paths served via OSS with graceful offline fallbacks.
class TuantuanAssets {
  static const icons = <String, String>{
    'phone': 'assets/generated_ui/sunshine/icons/phone.png',
    'email': 'assets/generated_ui/sunshine/icons/email.png',
    'person': 'assets/generated_ui/sunshine/icons/person.png',
    'birthday': 'assets/generated_ui/sunshine/icons/birthday.png',
    'employment': 'assets/generated_ui/sunshine/icons/employment.png',
    'tenure': 'assets/generated_ui/sunshine/icons/tenure.png',
    'edit': 'assets/generated_ui/sunshine/icons/edit.png',
    'identity': 'assets/generated_ui/sunshine/icons/identity.png',
    'organization': 'assets/generated_ui/sunshine/icons/organization.png',
    'home': 'assets/generated_ui/sunshine/icons/home.png',
    'task': 'assets/generated_ui/sunshine/icons/task.png',
    'log': 'assets/generated_ui/sunshine/icons/log.png',
    'calendar': 'assets/generated_ui/sunshine/icons/calendar.png',
    'approval': 'assets/generated_ui/sunshine/icons/approval.png',
    'ai': 'assets/generated_ui/sunshine/icons/ai.png',
    'members': 'assets/generated_ui/sunshine/icons/members.png',
    'notification': 'assets/generated_ui/sunshine/icons/notification.png',
    'mindmap': 'assets/generated_ui/sunshine/icons/mindmap.png',
    'report': 'assets/generated_ui/sunshine/icons/report.png',
    'settings': 'assets/generated_ui/sunshine/icons/settings.png',
    'help': 'assets/generated_ui/sunshine/icons/help.png',
    'empty': 'assets/generated_ui/sunshine/icons/empty.png',
    'error': 'assets/generated_ui/sunshine/icons/error.png',
    'loading': 'assets/generated_ui/sunshine/icons/loading.png',
    'success': 'assets/generated_ui/sunshine/icons/success.png',
  };

  static const aiAssets = <String, String>{
    'thinking': 'assets/generated_ui/sunshine/mascots/assistant.png',
    'sources': 'assets/generated_ui/sunshine/mascots/assistant.png',
    'relation': 'assets/generated_ui/sunshine/mascots/assistant.png',
    'priority': 'assets/generated_ui/sunshine/mascots/assistant.png',
    'confirm': 'assets/generated_ui/sunshine/mascots/assistant.png',
    'warning': 'assets/generated_ui/sunshine/mascots/empty.png',
    'mascot': 'assets/generated_ui/sunshine/mascots/assistant.png',
  };
}

/// Original brand illustrations served via OSS. Decorative assets never represent user identity.
abstract final class SunshineAssets {
  static const root = 'assets/generated_ui/sunshine';
  static String mascot(String name) => '$root/mascots/$name.png';
}

class SunshineMascot extends StatelessWidget {
  const SunshineMascot({super.key, this.pose = 'welcome', this.size = 72});
  final String pose;
  final double size;

  @override
  Widget build(BuildContext context) => ExcludeSemantics(
    child: IgnorePointer(
      child: OssAssetImage(
        SunshineAssets.mascot(pose),
        width: size,
        height: size,
        fit: BoxFit.contain,
        fallback: SizedBox.square(dimension: size),
      ),
    ),
  );
}

/// Decorative raster layer. Content and input remain available if it is absent.
class TuantuanArt extends StatelessWidget {
  const TuantuanArt(
    this.path, {
    super.key,
    this.width,
    this.height,
    this.fit = BoxFit.contain,
    this.opacity = 1,
  });
  final String path;
  final double? width, height;
  final BoxFit fit;
  final double opacity;

  @override
  Widget build(BuildContext context) => ExcludeSemantics(
    child: IgnorePointer(
      child: Opacity(
        opacity: opacity,
        child: OssAssetImage(
          path,
          width: width,
          height: height,
          fit: fit,
          fallback: SizedBox(width: width, height: height),
        ),
      ),
    ),
  );
}

class TuantuanIcon extends StatelessWidget {
  const TuantuanIcon(
    this.name, {
    super.key,
    this.size = 42,
    this.fit = BoxFit.contain,
  });
  final String name;
  final double size;
  final BoxFit fit;

  @override
  Widget build(BuildContext context) {
    final path = TuantuanAssets.icons[name];
    if (path == null) return SizedBox(width: size, height: size);
    return ExcludeSemantics(
      child: OssAssetImage(
        path,
        width: size,
        height: size,
        fit: fit,
        fallback: Icon(
          Icons.circle_outlined,
          size: size,
          color: SunshinePalette.accentInk,
        ),
      ),
    );
  }
}

/// A quiet canvas keeps dense business content readable without corner artwork.
class TuantuanPaperBackdrop extends StatelessWidget {
  const TuantuanPaperBackdrop({super.key, required this.child});
  final Widget child;

  @override
  Widget build(BuildContext context) =>
      ColoredBox(color: SunshinePalette.canvas, child: child);
}
