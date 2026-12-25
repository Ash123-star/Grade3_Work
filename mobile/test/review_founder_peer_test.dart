import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:pandora_mobile/core/errors/api_failure.dart';
import 'package:pandora_mobile/core/state/providers.dart';
import 'package:pandora_mobile/data/models/models.dart';
import 'package:pandora_mobile/data/models/notification_display.dart';
import 'package:pandora_mobile/data/models/review_display.dart';
import 'package:pandora_mobile/mock/mock_repository.dart';
import 'package:pandora_mobile/features/common/detail_pages.dart';
import 'package:pandora_mobile/theme/app_theme.dart';
import 'support/local_test_state.dart';

void main() {
  DemoStore focusStore() => DemoStore()
    ..records['dashboard/company'] = [
      const Record(
        id: 'focus-founder',
        title: '公司重点',
        ownerId: 'u-founder',
        version: 4,
        fields: {'body': '旧内容'},
      ),
    ];

  test(
    'multiple founders apply authorized revision without peer approval',
    () async {
      final store = focusStore();
      final founder = MockRepository(
        const Session(id: 'u-founder', role: UserRole.founder),
        store: store,
      );
      final request = await founder.execute(
        'dashboard/company',
        const Command('request-review', {
          'id': 'focus-founder',
          '内容': '新内容',
          '修改理由': '调整',
        }, version: 4),
      );
      expect(request.fields['reviewState'], '已通过');
      expect(request.fields['decisionSource'], 'FOUNDER_EXEMPT');
      expect(request.fields['reviewerId'], isNull);
      expect(
        (await founder.detail(
          'dashboard/company',
          'focus-founder',
        )).fields['body'],
        '新内容',
      );
      await expectLater(
        founder.list('reviews/reviewer-candidates', Query(ownerId: request.id)),
        throwsA(isA<ApiFailure>()),
      );
      final peer = MockRepository(
        const Session(id: 'u-cofounder', role: UserRole.founder),
        store: store,
      );
      await expectLater(
        peer.execute(
          'reviews',
          Command('approve', {'id': request.id}, version: request.version),
        ),
        throwsA(isA<ApiFailure>()),
      );
    },
  );

  test(
    'reviewer selection is unsupported for direct manager requests',
    () async {
      final store = DemoStore()
        ..records['reviews'] = [
          const Record(
            id: 'direct',
            title: '直属申请',
            ownerId: 'u1',
            version: 1,
            fields: {
              'reviewState': '待审',
              'approvalMode': 'DIRECT_MANAGER',
              'reviewerId': 'u-product-dir',
            },
          ),
        ];
      final applicant = MockRepository(const Session(id: 'u1'), store: store);
      await expectLater(
        applicant.list(
          'reviews/reviewer-candidates',
          const Query(ownerId: 'direct'),
        ),
        throwsA(
          isA<ApiFailure>().having((e) => e.kind, 'kind', FailureKind.conflict),
        ),
      );
    },
  );

  test('review mode labels and unassigned notification are localized', () {
    expect(reviewModeTitle('FOUNDER_PEER'), contains('已停用'));
    expect(reviewModeTitle('ADMIN_MEMBERSHIP'), '管理员确认');
    expect(reviewModeTitle(null), '直属上级审核');
    expect(reviewModeTitle('CUSTOMER_TEAM'), '审核人');
    expect(reviewUnassignedText('CUSTOMER_TEAM'), '暂无可用创始人');
    expect(reviewUnassignedText('FOUNDER_PEER'), contains('重新提交'));
    expect(notificationTitle('REVIEW_UNASSIGNED'), '有申请缺少审核人');
    expect(notificationResource('REVIEW_UNASSIGNED'), 'reviews');
  });

  testWidgets('customer review shows its replacement founder in the detail', (
    tester,
  ) async {
    const employee = Session(id: 'employee', role: UserRole.employee);
    final repository = MockRepository(
      employee,
      store: DemoStore()
        ..records['reviews'] = [
          const Record(
            id: 'customer-review',
            title: '申请查看客户字段',
            ownerId: 'employee',
            fields: {
              'reviewState': '待审',
              'reviewKind': 'CUSTOMER_ACCESS',
              'approvalMode': 'CUSTOMER_TEAM',
              'reviewerId': 'backup',
              'reviewerName': '林岚',
              'customerReviewer': {
                'role': 'FALLBACK',
                'name': '林岚',
                'previous_name': '陈明',
              },
            },
          ),
        ],
    );
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          ...localTestOverrides(),
          sessionProvider.overrideWith((ref) => employee),
          repositoryProvider.overrideWithValue(repository),
        ],
        child: MaterialApp(
          theme: appTheme(),
          home: const DetailPage('reviews', 'customer-review'),
        ),
      ),
    );
    await tester.pumpAndSettle();
    expect(find.text('审核人'), findsOneWidget);
    expect(find.text('直属上级审核'), findsNothing);
    expect(find.text('林岚'), findsOneWidget);
    expect(find.text('审核人已变更'), findsOneWidget);
    expect(find.textContaining('申请已转交林岚'), findsOneWidget);
  });
}
