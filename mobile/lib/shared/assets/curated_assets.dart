import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:pandora_mobile/core/assets/oss_asset_bundle.dart';
import 'package:pandora_mobile/theme/app_theme.dart';

/// App-owned label badge widget without external font-heavy UI dependencies.
class AppLabelBadge extends StatelessWidget {
  const AppLabelBadge(
    this.label, {
    super.key,
    this.color = SunnyPalette.orange,
    this.fontSize = 12,
    this.compact = false,
  });
  final String label;
  final Color color;
  final double fontSize;
  final bool compact;

  @override
  Widget build(BuildContext context) => DecoratedBox(
    decoration: BoxDecoration(
      color: color,
      borderRadius: BorderRadius.circular(compact ? 8 : 12),
    ),
    child: Padding(
      padding: EdgeInsets.symmetric(
        horizontal: compact ? 6 : 10,
        vertical: compact ? 3 : 4,
      ),
      child: Text(
        label,
        maxLines: 1,
        overflow: TextOverflow.ellipsis,
        style: Theme.of(context).textTheme.labelMedium!.copyWith(
          color: ThemeData.estimateBrightnessForColor(color) == Brightness.dark
              ? Colors.white
              : SunnyPalette.ink,
          fontSize: fontSize,
          fontWeight: FontWeight.w500,
        ),
      ),
    ),
  );
}

bool _licensesRegistered = false;
void registerCuratedAssetLicenses() {
  if (_licensesRegistered) return;
  _licensesRegistered = true;
  LicenseRegistry.addLicense(() async* {
    for (final entry in [
      ('GenSenRounded', 'GenSenRounded-OFL.txt'),
      ('lunar', 'lunar-LICENSE.txt'),
    ]) {
      try {
        yield LicenseEntryWithLineBreaks(
          [entry.$1],
          await OssAssetBundle.instance.loadString(
            'assets/licenses/${entry.$2}',
          ),
        );
      } catch (_) {
        // 离线或测试环境缺失时跳过。
      }
    }
  });
}
