import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:pandora_mobile/shared/paper/paper.dart';

void main() {
  Widget mount(Widget body, {double scale = 1}) => MaterialApp(
    theme: ThemeData.dark().copyWith(
      primaryColor: Colors.purple,
      textTheme: ThemeData.dark().textTheme.apply(bodyColor: Colors.pink),
    ),
    home: MediaQuery(
      data: MediaQueryData(
        textScaler: TextScaler.linear(scale),
        disableAnimations: true,
      ),
      child: PaperScope(
        child: Scaffold(body: SingleChildScrollView(child: body)),
      ),
    ),
  );
  testWidgets('普通标签只刷底色，日期圈选，多选保持对勾', (t) async {
    await t.pumpWidget(
      mount(
        Column(
          children: [
            PaperTabs(const ['全部', '企业'], 0, (_) {}),
            PaperWeek(DateTime(2026, 12, 14), DateTime(2026, 12, 17), (_) {}),
            const PaperCheckMark(true),
          ],
        ),
      ),
    );
    final active = t
        .widgetList<PaperMark>(find.byType(PaperMark))
        .where((e) => e.active);
    expect(active.map((e) => e.kind), [
      PaperMarkKind.highlight,
      PaperMarkKind.date,
      PaperMarkKind.tick,
    ]);
    final paint = t.widget<CustomPaint>(
      find
          .ancestor(of: find.text('全部'), matching: find.byType(CustomPaint))
          .first,
    );
    expect(paint.painter, isNotNull);
    expect(paint.foregroundPainter, isNull);
  });
  testWidgets('快捷筛选单行横滑到末项，拖动不触发选择', (t) async {
    String? picked;
    await t.pumpWidget(
      mount(
        SizedBox(
          width: 280,
          child: PaperRail([
            for (final name in ['今日跟进 1', '已逾期 0', '会员', '我创建的'])
              PaperFilter(
                label: Text(name),
                multiple: true,
                selected: false,
                onSelected: (_) => picked = name,
              ),
          ]),
        ),
        scale: 1.5,
      ),
    );
    final last = find.text('我创建的');
    expect(t.getCenter(last).dy, t.getCenter(find.text('今日跟进 1')).dy);
    expect(last.hitTestable(), findsNothing);
    await t.drag(find.byType(PaperRail), const Offset(-420, 0));
    await t.pumpAndSettle();
    expect(picked, isNull);
    await t.tap(last);
    expect(picked, '我创建的');
    expect(t.takeException(), isNull);
  });
  testWidgets('柔和底色：输入、聚焦、校验和禁用状态不丢失内容', (t) async {
    final controller = TextEditingController();
    addTearDown(controller.dispose);
    await t.pumpWidget(
      mount(PaperField('主题', controller, requiredField: true)),
    );
    final field = find.byType(TextFormField);
    final input = t.widget<InputDecorator>(find.byType(InputDecorator));
    final fill = input.decoration.fillColor!;
    expect(WidgetStateProperty.resolveAs(fill, {}), PaperTokens.soft);
    expect(
      WidgetStateProperty.resolveAs(fill, {WidgetState.focused}),
      PaperTokens.focusPaper,
    );
    expect(
      WidgetStateProperty.resolveAs(fill, {WidgetState.disabled}),
      isNot(PaperTokens.soft),
    );
    final before = t.getSize(field);
    await t.enterText(field, '周会');
    await t.pumpAndSettle();
    expect(t.getSize(field), before);
    await t.enterText(field, '  ');
    await t.pumpAndSettle();
    expect(find.text('请填写主题'), findsOneWidget);
    await t.enterText(field, '周会纪要');
    await t.pumpAndSettle();
    expect(find.text('请填写主题'), findsNothing);
    await t.pumpWidget(mount(PaperField('主题', controller, enabled: false)));
    expect(controller.text, '周会纪要');
  });
  testWidgets('双列筛选选中不跳位，窄屏大字换单列，禁用不误选', (t) async {
    bool checked = false;
    Widget grid() => StatefulBuilder(
      builder: (_, set) => PaperFilterGrid(
        children: [
          PaperFilter(
            label: const Text('已逾期'),
            multiple: true,
            selected: checked,
            onSelected: (v) => set(() => checked = v),
          ),
          const PaperFilter(
            label: Text('我负责的客户'),
            multiple: true,
            selected: false,
            onSelected: null,
          ),
        ],
      ),
    );
    for (final width in [320.0, 360.0, 390.0, 412.0]) {
      for (final scale in [1.0, 1.5]) {
        await t.pumpWidget(
          mount(
            SizedBox(width: width - 40, child: grid()),
            scale: scale,
          ),
        );
        final first = find.byType(PaperFilter).first,
            last = find.byType(PaperFilter).last;
        final pos = t.getRect(last);
        expect(pos.top == t.getRect(first).top, (width - 40) >= 232 * scale);
        final old = checked;
        await t.tap(first);
        await t.pumpAndSettle();
        expect(checked, !old);
        expect(t.getRect(last), pos);
        await t.tap(last);
        await t.pumpAndSettle();
        expect(checked, !old);
        expect(t.takeException(), isNull);
      }
    }
  });
  testWidgets('展开标题吸顶可收起，后续卡片仍可点击', (t) async {
    await t.pumpWidget(
      mount(
        const Column(
          children: [
            SizedBox(height: 120),
            PaperFold('第一组', SizedBox(height: 1100), open: true),
            SizedBox(height: 16),
            PaperFold('第二组', Text('下一组内容')),
          ],
        ),
      ),
    );
    await t.drag(find.byType(SingleChildScrollView), const Offset(0, -360));
    await t.pumpAndSettle();
    expect(t.getTopLeft(find.text('第一组')).dy, inInclusiveRange(0, 48));
    await t.tap(find.text('第一组'));
    await t.pumpAndSettle();
    await t.tap(find.text('第二组'));
    await t.pumpAndSettle();
    expect(find.text('下一组内容'), findsOneWidget);
  });
  testWidgets('父主题不改变贴纸角度、按钮阴影、笔触或禁用行为', (t) async {
    int n = 0;
    await t.pumpWidget(
      mount(
        Column(
          children: [
            const PaperAvatar('林'),
            const PaperBrush('全部'),
            PaperButton('保存', () => n++),
            PaperButton('提交中', () => n++, busy: true),
          ],
        ),
      ),
    );
    final transforms = t.widgetList<Transform>(
      find.descendant(
        of: find.byType(PaperAvatar),
        matching: find.byType(Transform),
      ),
    );
    expect(transforms.first.transform.storage[1], closeTo(-.069756, 0.0001));
    expect(t.widget<Text>(find.text('全部')).style!.color, PaperTokens.ink);
    final decoration =
        t
                .widgetList<AnimatedContainer>(find.byType(AnimatedContainer))
                .first
                .decoration!
            as BoxDecoration;
    expect(decoration.color, PaperTokens.gold);
    expect(decoration.boxShadow!.single.offset.dy, 3);
    await t.tap(find.text('保存'));
    await t.tap(find.text('提交中'));
    expect(n, 1);
  });
  testWidgets('半选、整组、禁用与未显示的名单相互独立', (t) async {
    var picked = {'a', 'hidden'};
    final open = {'root'};
    await t.pumpWidget(
      mount(
        StatefulBuilder(
          builder: (c, set) => PaperTree(
            const [
              PaperNode(
                'root',
                '客户部',
                children: [
                  PaperNode('a', '甲'),
                  PaperNode('b', '乙'),
                  PaperNode('c', '丙', disabled: true),
                ],
              ),
            ],
            picked,
            open,
            update: (v) => set(() => picked = v),
            toggle: (k) => set(() => open.remove(k)),
          ),
        ),
      ),
    );
    expect(t.widget<PaperChoice>(find.byType(PaperChoice).first).value, isNull);
    await t.tap(find.byType(PaperChoice).first);
    await t.pump();
    expect(picked, {'hidden', 'a', 'b'});
    await t.tap(find.text('客户部'));
    await t.pump();
    expect(find.text('乙'), findsNothing);
    await t.tap(find.byType(PaperChoice).first);
    expect(picked, {'hidden'});
  });
  testWidgets('组件组合：窄屏、大字号、键盘输入与校验', (t) async {
    final name = TextEditingController();
    addTearDown(name.dispose);
    addTearDown(t.view.reset);
    t.view.devicePixelRatio = 1;
    for (final w in [320.0, 360.0, 390.0, 412.0]) {
      t.view.physicalSize = Size(w, 844);
      for (final scale in [1.0, 1.5]) {
        await t.pumpWidget(
          mount(
            Form(
              child: Padding(
                padding: const EdgeInsets.all(16),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    const PaperIcon(PaperGlyph.panda, size: 72),
                    PaperTabs(const ['客户资料', '跟进记录', '关联任务'], 0, (_) {}),
                    PaperField('名称', name, requiredField: true),
                    PaperItem(
                      '超长名称测试企业工作室',
                      '摘要',
                      () {},
                      leading: const PaperAvatar('企', organization: true),
                      badge: const PaperBadge('会员'),
                      trailing: const Text('今日跟进'),
                    ),
                    const PaperCard(note: true, child: PaperProgress(.5)),
                    PaperOptions(const ['客户跟进', '自定义'], 0, (_) {}),
                    PaperWeek(DateTime(2026), DateTime(2026), (_) {}),
                    const PaperFeedback(PaperState.loading, '加载中'),
                    const PaperFold('资料', Text('内容')),
                  ],
                ),
              ),
            ),
            scale: scale,
          ),
        );
        expect(t.takeException(), isNull);
      }
    }
    expect(t.state<FormState>(find.byType(Form)).validate(), false);
    await t.pump();
    expect(find.text('请填写名称'), findsOneWidget);
    await t.enterText(find.byType(TextField), '客户');
    expect(t.state<FormState>(find.byType(Form)).validate(), true);
  });
}
