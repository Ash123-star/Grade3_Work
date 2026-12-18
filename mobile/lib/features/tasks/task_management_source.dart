import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:pandora_mobile/core/state/providers.dart';
import 'package:pandora_mobile/data/models/models.dart';

/// 每次只请求当前页；表格与日历分别使用各自的列表契约。
final taskManagementLoaderProvider =
    Provider<Future<PageResult> Function(Query)>((ref) {
      final repository = ref.watch(repositoryProvider);
      return (query) => repository.list('tasks/management', query);
    });

final taskManagementOptionsProvider =
    Provider<Future<List<String>> Function(String)>((ref) {
      final repository = ref.watch(repositoryProvider);
      return (column) async => (await repository.list(
        'tasks/management/options',
        Query(search: column),
      )).items.map((r) => r.title).toList();
    });
