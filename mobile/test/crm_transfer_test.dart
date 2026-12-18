import 'support/test_fonts.dart';
import 'dart:convert';
import 'dart:io';
import 'dart:ui' as ui;
import 'package:flutter/services.dart';
import 'package:dio/dio.dart';
import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:pandora_mobile/core/state/providers.dart';
import 'package:pandora_mobile/data/models/models.dart';
import 'package:pandora_mobile/data/models/attachments.dart';
import 'package:pandora_mobile/data/repositories/repository.dart';
import 'package:pandora_mobile/features/crm/crm_live_api.dart';
import 'package:pandora_mobile/features/crm/crm_live_workspace.dart';
import 'package:pandora_mobile/shared/widgets/attachment_widgets.dart';
import 'package:pandora_mobile/theme/app_theme.dart';
import 'support/flutter_sdk_assets.dart';

Future<void> tap(WidgetTester tester, String text) async {
  final target =
      (text == '导出可见客户' ? find.bySemanticsLabel(text) : find.text(text)).last;
  await tester.ensureVisible(target);
  await tester.pumpAndSettle();
  await tester.tap(target);
  await tester.pumpAndSettle();
}

class Fixture {
  int picks = 0, confirms = 0, reads = 0;
  bool failExport = false;
  final keys = <String>[],
      saved = <String>[],
      exportQueries = <Map<String, dynamic>>[];
  Future<void> mount(
    WidgetTester tester, {
    bool founder = true,
    double width = 390,
    double scale = 1,
  }) async {
    await tester.binding.setSurfaceSize(Size(width, 844));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    final repo = HttpRepository('https://fixture.invalid/api', 'token');
    repo.dio.interceptors.add(
      InterceptorsWrapper(
        onRequest: (r, h) {
          dynamic body;
          switch (r.path) {
            case '/customers/followup-plans':
              body = [];
            case '/customers':
              reads++;
              body = {'items': [], 'total': 0};
            case '/customers/imports/preview':
              expect(r.data, isA<FormData>());
              body = {
                'id': 'batch',
                'filename': '客户.csv',
                'ready': 1,
                'duplicate': 1,
                'invalid': 1,
                'rows': [
                  {
                    'row': 2,
                    'status': 'READY',
                    'message': '可导入',
                    'body': {'name': '新客户'},
                  },
                  {
                    'row': 3,
                    'status': 'DUPLICATE',
                    'message': '已有资料，跳过',
                    'body': {'name': '旧客户'},
                  },
                  {
                    'row': 4,
                    'status': 'INVALID',
                    'message': '客户名称未填写',
                    'body': {'name': ''},
                  },
                ],
              };
            case '/customers/imports/batch/confirm':
              expect(r.data, {'skipInvalid': true});
              keys.add(r.headers['Idempotency-Key']);
              confirms++;
              if (confirms == 1) {
                h.reject(
                  DioException.badResponse(
                    statusCode: 503,
                    requestOptions: r,
                    response: Response(
                      requestOptions: r,
                      statusCode: 503,
                      data: {'message': '网络中断，请重试'},
                    ),
                  ),
                );
                return;
              }
              body = {
                'id': 'batch',
                'imported': 1,
                'duplicate': 1,
                'invalid': 1,
              };
            case '/customers/imports/template':
              body = utf8.encode('template');
            case '/customers/export':
              exportQueries.add(r.queryParameters);
              if (failExport) {
                failExport = false;
                h.reject(
                  DioException.badResponse(
                    statusCode: 400,
                    requestOptions: r,
                    response: Response(
                      requestOptions: r,
                      statusCode: 400,
                      data: utf8.encode(
                        jsonEncode({
                          'code': 'EXPORT_TOO_LARGE',
                          'message': '超过2000条，请缩小筛选范围',
                        }),
                      ),
                    ),
                  ),
                );
                return;
              }
              body = utf8.encode('customer-file');
            default:
              throw StateError('Unexpected ${r.path}');
          }
          h.resolve(Response(requestOptions: r, statusCode: 200, data: body));
        },
      ),
    );
    final container = ProviderContainer(
      overrides: [
        httpRepositoryProvider.overrideWithValue(repo),
        repositoryProvider.overrideWithValue(repo),
        crmImportPickerProvider.overrideWithValue(() async {
          picks++;
          return picks == 2
              ? null
              : SelectedAttachment(
                  '客户.csv',
                  Uint8List.fromList(utf8.encode('客户名称\n新客户')),
                );
        }),
        attachmentSaverProvider.overrideWithValue((name, bytes) async {
          saved.add(name);
          expect(bytes, isNotEmpty);
          return 'saved';
        }),
      ],
    );
    addTearDown(container.dispose);
    container.read(sessionProvider.notifier).state = Session(
      id: 'user',
      token: 'token',
      role: founder ? UserRole.founder : UserRole.employee,
    );
    await tester.pumpWidget(
      UncontrolledProviderScope(
        container: container,
        child: MaterialApp(
          theme: appTheme(),
          builder: (context, child) => MediaQuery(
            data: MediaQuery.of(
              context,
            ).copyWith(textScaler: TextScaler.linear(scale)),
            child: RepaintBoundary(
              key: const ValueKey('evidence'),
              child: child!,
            ),
          ),
          home: const LiveCrmWorkspace(),
        ),
      ),
    );
    await tester.pumpAndSettle();
  }
}

Future<void> capture(WidgetTester tester, String name) async {
  const root = String.fromEnvironment('CRM_SCREENSHOTS');
  if (root.isEmpty) return;
  final boundary = tester.renderObject<RenderRepaintBoundary>(
    find.byKey(const ValueKey('evidence')),
  );
  await tester.runAsync(() async {
    final image = await boundary.toImage(pixelRatio: 2);
    final bytes = await image.toByteData(format: ui.ImageByteFormat.png);
    Directory(root).createSync(recursive: true);
    File('$root/$name.png').writeAsBytesSync(bytes!.buffer.asUint8List());
    image.dispose();
  });
}

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  setUpAll(() async {
    await (FontLoader('MaterialIcons')..addFont(
          Future.value(
            ByteData.sublistView(File(materialIconsFontPath).readAsBytesSync()),
          ),
        ))
        .load();
    const evidence = String.fromEnvironment('CRM_SCREENSHOTS');
    if (evidence.isNotEmpty) {
      await (FontLoader('Roboto')..addFont(
            Future.value(
              ByteData.sublistView(File(systemUiFontPath).readAsBytesSync()),
            ),
          ))
          .load();
      await loadOptionalTestFonts(const ['TuantuanDisplay']);
    }
  });
  testWidgets('导出失败显示服务端原因，不保存错误文件，重试可恢复', (tester) async {
    final f = Fixture()..failExport = true;
    await f.mount(tester, founder: false);
    await tap(tester, '导出可见客户');
    await tap(tester, '导出并保存文件');
    expect(find.text('超过2000条，请缩小筛选范围'), findsOneWidget);
    expect(f.saved, isEmpty);
    await tap(tester, '导出并保存文件');
    expect(f.saved, ['客户基础资料.xlsx']);
    expect(tester.takeException(), isNull);
  });
  testWidgets('预览问题、取消选文件保留预览、重试沿用请求标识并刷新目录', (tester) async {
    final f = Fixture();
    await f.mount(tester);
    expect(find.text('表格工具'), findsNothing);
    await tap(tester, '新增客户');
    await tester.enterText(find.widgetWithText(TextFormField, '客户名称'), '保留草稿');
    await tap(tester, '表格工具');
    await tap(tester, '下载填写模板');
    expect(f.saved, ['客户导入模板.xlsx']);
    await tap(tester, '选择客户文件');
    expect(f.confirms, 0);
    expect(find.text('可导入 1 条 · 重复 1 条 · 问题 1 条'), findsOneWidget);
    await capture(tester, 'import-preview-390');
    await tap(tester, '重新选择文件');
    expect(find.text('客户.csv'), findsOneWidget);
    await tap(tester, '仅导入 1 条可用资料');
    await tap(tester, '仅导入 1 条可用资料');
    expect(f.keys.length, 2);
    expect(f.keys[0], f.keys[1]);
    expect(find.text('已导入 1 条客户'), findsOneWidget);
    await tap(tester, '返回新增客户');
    expect(find.text('保留草稿'), findsOneWidget);
    expect(f.reads, greaterThan(1));
    expect(tester.takeException(), isNull);
  });
  testWidgets('员工只有授权导出入口，窄屏大字体可操作', (tester) async {
    final f = Fixture();
    await f.mount(tester, founder: false, width: 320, scale: 1.5);
    expect(find.text('表格工具'), findsNothing);
    await tap(tester, '导出可见客户');
    expect(find.text('导入客户'), findsNothing);
    await capture(tester, 'employee-export-320-large');
    await tap(tester, 'CSV');
    await tap(tester, '导出并保存文件');
    expect(f.saved, ['客户基础资料.csv']);
    expect(f.exportQueries.single, {'search': '', 'kind': '', 'format': 'csv'});
    expect(tester.takeException(), isNull);
  });
}
