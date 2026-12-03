import 'dart:ui' as ui;
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:pandora_mobile/core/state/providers.dart';
import 'package:pandora_mobile/data/models/models.dart';
import 'package:pandora_mobile/mock/mock_repository.dart';
import 'package:pandora_mobile/features/calendar/calendar_content.dart';
import 'support/local_test_state.dart';
import 'package:pandora_mobile/theme/app_theme.dart';
import 'package:pandora_mobile/shared/widgets/sunny_button.dart';
import 'package:pandora_mobile/shared/widgets/paper_layout.dart';
import 'package:pandora_mobile/shared/widgets/page_states.dart';
import 'package:pandora_mobile/shared/assets/generated_assets.dart';
import 'package:pandora_mobile/shared/widgets.dart' show notice;
import 'package:pandora_mobile/shared/pickers/premium_pickers.dart';
import 'package:pandora_mobile/core/errors/api_failure.dart';

Widget host(Widget child, {bool reduceMotion = false, double scale = 1}) =>
    MaterialApp(
      theme: appTheme(),
      home: MediaQuery(
        data: MediaQueryData(
          disableAnimations: reduceMotion,
          textScaler: TextScaler.linear(scale),
        ),
        child: Scaffold(body: Center(child: child)),
      ),
    );

void main() {
  test('semantic roles interpolate colors, geometry and motion', () {
    final theme = appTheme(), original = theme.extension<SunnyPaperTokens>()!;
    final other = original.copyWith(
      canvas: Colors.black,
      buttonRadius: 26,
      pressDuration: const Duration(milliseconds: 300),
    );
    final halfway = original.lerp(other, .5);
    expect(halfway.canvas, Color.lerp(original.canvas, Colors.black, .5));
    expect(halfway.buttonRadius, 22);
    expect(halfway.pressDuration.inMilliseconds, 200);
    expect(
      theme.colorScheme.onPrimaryContainer,
      SunnyPalette.onPrimaryContainer,
    );
    expect(theme.colorScheme.secondaryContainer, original.ai);
    expect(theme.colorScheme.tertiaryContainer, const Color(0xFFFFE9D4));
    expect(
      theme.navigationBarTheme.iconTheme!.resolve({
        WidgetState.selected,
      })!.color,
      SunnyPalette.primaryStrong,
    );
  });

  testWidgets('pressed, keyboard focus and disabled activation', (t) async {
    var calls = 0;
    final focus = FocusNode();
    addTearDown(focus.dispose);
    Widget button(VoidCallback? action) => SizedBox(
      width: 220,
      child: SunnyPrimaryButton(
        focusNode: focus,
        onPressed: action,
        child: const Text('提交日志'),
      ),
    );
    await t.pumpWidget(host(button(() => calls++)));
    final surface = find.descendant(
      of: find.byType(SunnyPrimaryButton),
      matching: find.byType(AnimatedContainer),
    );
    BoxDecoration decoration() =>
        t.widget<AnimatedContainer>(surface).decoration! as BoxDecoration;
    expect(decoration().boxShadow, isEmpty);
    final finger = await t.startGesture(t.getCenter(find.byType(FilledButton)));
    await t.pump(const Duration(milliseconds: 120));
    expect(
      t.widget<AnimatedContainer>(surface).transform!.getTranslation().y,
      1,
    );
    await finger.up();
    await t.pumpAndSettle();
    expect(calls, 1);
    focus.requestFocus();
    await t.pumpAndSettle();
    expect(decoration().boxShadow!.any((s) => s.spreadRadius == 2), isTrue);
    await t.sendKeyEvent(LogicalKeyboardKey.enter);
    await t.pumpAndSettle();
    expect(calls, 2);
    await t.pumpWidget(host(button(null)));
    await t.pumpAndSettle();
    await t.tap(find.byType(FilledButton));
    expect(calls, 2);
    expect(decoration().boxShadow, isEmpty);
    final style = t.widget<FilledButton>(find.byType(FilledButton)).style!;
    expect(
      style.backgroundColor!.resolve({WidgetState.disabled}),
      const SunnyPaperTokens().disabled,
    );
  });

  testWidgets('busy action keeps label and width and does not activate', (
    t,
  ) async {
    final semantics = t.ensureSemantics();
    var calls = 0;
    Widget button(bool busy) => SunnyPrimaryButton(
      loading: busy,
      onPressed: () => calls++,
      child: const Text('保存建议草稿'),
    );
    await t.pumpWidget(host(button(false)));
    final size = t.getSize(find.byType(SunnyPrimaryButton));
    await t.pumpWidget(host(button(true)));
    await t.pump();
    expect(t.getSize(find.byType(SunnyPrimaryButton)), size);
    expect(find.text('保存建议草稿'), findsOneWidget);
    expect(find.byType(SunnyLoadingIndicator), findsOneWidget);
    await t.tap(find.byType(FilledButton));
    expect(calls, 0);
    expect(
      t
          .getSemantics(find.byType(FilledButton))
          .getSemanticsData()
          .hasAction(ui.SemanticsAction.tap),
      isFalse,
    );
    semantics.dispose();
  });

  testWidgets('reduced motion changes pressed state without animation', (
    t,
  ) async {
    await t.pumpWidget(
      host(
        SunnyPrimaryButton(onPressed: () {}, child: const Text('确认')),
        reduceMotion: true,
      ),
    );
    final finger = await t.startGesture(t.getCenter(find.byType(FilledButton)));
    await t.pump();
    final surface = t.widget<AnimatedContainer>(find.byType(AnimatedContainer));
    expect(surface.duration, Duration.zero);
    expect(surface.transform!.getTranslation().y, 1);
    await finger.up();
    await t.pump();
  });

  testWidgets('empty, offline and permission use truthful separate states', (
    t,
  ) async {
    await t.pumpWidget(host(const EmptyIllustration()));
    expect(find.byType(SunshineMascot), findsOneWidget);
    expect(t.widget<SunshineMascot>(find.byType(SunshineMascot)).pose, 'empty');
    expect(find.text('这里还没有记录'), findsOneWidget);
    await t.pumpWidget(
      host(
        RecordFailure(
          const ApiFailure(FailureKind.timeout, '网络连接超时'),
          retry: () {},
        ),
      ),
    );
    expect(find.byIcon(Icons.cloud_off_outlined), findsOneWidget);
    await t.pumpWidget(
      host(
        const EmptyIllustration(
          title: '无权访问',
          subtitle: '请返回本人面板',
          showCharacter: false,
        ),
      ),
    );
    expect(find.byType(SunshineMascot), findsNothing);
    expect(find.text('无权访问'), findsOneWidget);
  });

  testWidgets('feedback uses a compact icon and plain surface', (t) async {
    late BuildContext context;
    await t.pumpWidget(
      host(
        Builder(
          builder: (c) {
            context = c;
            return const Text('已保存后的反馈入口');
          },
        ),
      ),
    );
    notice(context, '草稿已加密保存到此设备', success: true);
    await t.pump();
    expect(find.byIcon(Icons.check_circle_outline_rounded), findsOneWidget);
    expect(find.text('草稿已加密保存到此设备'), findsOneWidget);
    notice(context, '修订已提交，等待复核');
    await t.pump();
    expect(find.byIcon(Icons.info_outline_rounded), findsOneWidget);
    expect(find.byIcon(Icons.check_circle_outline_rounded), findsNothing);
    expect(find.text('修订已提交，等待复核'), findsOneWidget);
    expect(find.byType(SnackBar), findsNothing);
    expect(find.byType(SunshineMascot), findsNothing);
    final box = t.getRect(find.byKey(const ValueKey('app-bottom-notice')));
    expect(box.bottom, greaterThan(500));
    expect(box.height, lessThanOrEqualTo(80));
    await t.pump(const Duration(seconds: 4));
    await t.pump();
    expect(find.text('修订已提交，等待复核'), findsNothing);
  });

  testWidgets('dropdown choices use the shared rounded option sheet', (
    t,
  ) async {
    String? value = 'all';
    await t.pumpWidget(
      host(
        StatefulBuilder(
          builder: (context, setState) => PremiumDropdownField<String>(
            key: ValueKey(value),
            initialValue: value,
            decoration: const InputDecoration(labelText: '部门筛选'),
            items: const [
              DropdownMenuItem(value: 'all', child: Text('全部部门')),
              DropdownMenuItem(value: 'design', child: Text('设计部')),
            ],
            onChanged: (next) => setState(() => value = next),
          ),
        ),
      ),
    );
    await t.tap(find.text('全部部门'));
    await t.pumpAndSettle();
    expect(find.text('设计部'), findsOneWidget);
    expect(find.byType(DropdownButton<String>), findsNothing);
    await t.tap(find.text('设计部'));
    await t.pumpAndSettle();
    expect(value, 'design');
  });

  testWidgets('calendar view exposes task records without type toggle', (
    t,
  ) async {
    final semantics = t.ensureSemantics();
    final c = testContainer(
      overrides: [
        repositoryProvider.overrideWithValue(MockRepository(const Session())),
      ],
    );
    addTearDown(c.dispose);
    await t.pumpWidget(
      OwnedTestProviderScope(
        container: c,
        child: host(const SingleChildScrollView(child: CalendarContent())),
      ),
    );
    await t.pumpAndSettle();
    expect(find.text('● 任务'), findsNothing);
    expect(find.text('○ 任务'), findsNothing);
    expect(t.takeException(), isNull);
    semantics.dispose();
  });

  testWidgets(
    'paper surfaces preserve content without legacy illustration layers',
    (t) async {
      await t.pumpWidget(
        host(
          const Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              PaperSurface(child: Text('plain')),
              PaperSurface(
                decorated: true,
                skin: 'mint',
                child: Text('illustrated'),
              ),
            ],
          ),
        ),
      );
      expect(find.text('plain'), findsOneWidget);
      expect(find.text('illustrated'), findsOneWidget);
      expect(find.byType(Material), findsWidgets);
    },
  );
}
