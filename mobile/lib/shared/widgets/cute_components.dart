import 'package:flutter/material.dart';
import 'package:pandora_mobile/shared/assets/generated_assets.dart';
import 'package:pandora_mobile/theme/sunshine_palette.dart';

@immutable
class CuteTokens extends ThemeExtension<CuteTokens> {
  const CuteTokens();
  static const ink = SunshinePalette.ink;
  static const mint = Color(0xFFFFDA35);
  static const coral = Color(0xFFFF9D87);
  static const canvas = SunshinePalette.canvas;
  static const cream = Color(0xFFFFF9F0);
  static const line = SunshinePalette.line;
  static const muted = Color(0xFF796F61);
  static const blue = Color(0xFFE9F2FC);
  static const yellow = Color(0xFFFFF3C9);
  static const gap = 16.0;
  static const radius = 8.0;

  @override
  CuteTokens copyWith() => this;

  @override
  CuteTokens lerp(covariant CuteTokens? other, double t) => this;
}

class CuteCard extends StatelessWidget {
  const CuteCard({
    super.key,
    required this.child,
    this.color = Colors.white,
    this.onTap,
  });
  final Widget child;
  final Color color;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) => Material(
    color: color,
    shape: RoundedRectangleBorder(
      borderRadius: BorderRadius.circular(CuteTokens.radius),
      side: const BorderSide(color: CuteTokens.line),
    ),
    clipBehavior: Clip.antiAlias,
    child: InkWell(
      onTap: onTap,
      child: Padding(padding: const EdgeInsets.all(16), child: child),
    ),
  );
}

class SectionHeader extends StatelessWidget {
  const SectionHeader(this.title, {super.key, this.action, this.onAction});
  final String title;
  final String? action;
  final VoidCallback? onAction;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.symmetric(vertical: 12),
    child: Row(
      children: [
        OssAssetImage(
          'assets/generated_ui/sunshine/mascots/welcome.png',
          width: 24,
          height: 24,
          fit: BoxFit.contain,
          fallback: const SizedBox(width: 24, height: 24),
        ),
        const SizedBox(width: 6),
        Expanded(
          child: Text(title, style: Theme.of(context).textTheme.titleMedium),
        ),
        if (action != null)
          TextButton(onPressed: onAction, child: Text(action!)),
      ],
    ),
  );
}

class StatusPill extends StatelessWidget {
  const StatusPill(this.text, {super.key, this.color = CuteTokens.blue});
  final String text;
  final Color color;

  @override
  Widget build(BuildContext context) => DecoratedBox(
    decoration: BoxDecoration(
      color: color,
      borderRadius: BorderRadius.circular(4),
    ),
    child: Padding(
      padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 4),
      child: Text(
        text,
        style: const TextStyle(fontSize: 12, color: CuteTokens.ink),
      ),
    ),
  );
}
