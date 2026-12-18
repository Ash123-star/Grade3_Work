import 'models.dart';
import 'task_display.dart';

/// 离线演示使用与服务端相同的七列含义；正式环境始终由服务器筛选。
List<String> taskColumnValues(Record record, String column) {
  final f = record.fields;
  final values = switch (column) {
    '任务名称' => [record.title],
    '标签' => taskTagNames(f),
    '参与人' => taskParticipantNames(f),
    '完成情况' => [taskCompletionLabel(f)],
    _ => [taskColumnDate(record, column) ?? ''],
  };
  return values.isEmpty ? [''] : values;
}

String? taskColumnDate(Record record, String column) {
  final f = record.fields;
  final raw = switch (column) {
    '开始时间' => f['startAt'] ?? f['start_at'],
    '截止时间' => f['deadline'],
    _ => f['dispatchAt'] ?? f['dispatched_at'],
  };
  final time = DateTime.tryParse('$raw')?.toUtc().add(const Duration(hours: 8));
  if (time == null) return null;
  return '${time.year}-${time.month.toString().padLeft(2, '0')}-${time.day.toString().padLeft(2, '0')} ${time.hour.toString().padLeft(2, '0')}:${time.minute.toString().padLeft(2, '0')}';
}

PageResult taskManagementPage(List<Record> visible, Query query) {
  const columns = ['任务名称', '标签', '参与人', '完成情况', '开始时间', '截止时间', '派发时间'];
  final search = query.search.trim().toLowerCase();
  final rows = visible.where((r) {
    if (search.isNotEmpty &&
        !columns.any(
          (c) => taskColumnValues(
            r,
            c,
          ).any((v) => v.toLowerCase().contains(search)),
        )) {
      return false;
    }
    if (!query.filters.entries.every(
      (e) =>
          e.value.isEmpty || taskColumnValues(r, e.key).any(e.value.contains),
    )) {
      return false;
    }
    return query.dates.entries.every((e) {
      final date = taskColumnDate(r, e.key)?.split(' ').first;
      if (date == null) return false;
      final comparison = date.compareTo(e.value);
      return e.key == '开始时间'
          ? comparison >= 0
          : e.key == '截止时间'
          ? comparison <= 0
          : comparison == 0;
    });
  }).toList();
  final offset = int.tryParse(query.cursor ?? '0') ?? 0;
  final page = rows.skip(offset).take(query.limit).toList();
  return PageResult(
    page,
    total: rows.length,
    nextCursor: offset + page.length < rows.length
        ? '${offset + page.length}'
        : null,
  );
}
