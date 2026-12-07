part of 'crm_live_workspace.dart';

class _Discovery extends StatefulWidget {
  const _Discovery(this.scope);
  final _Scope scope;

  @override
  State<_Discovery> createState() => _DiscoveryState();
}

class _DiscoveryState extends State<_Discovery> {
  String search = '';

  Future<void> apply(CrmRow row) async {
    final receipt = await widget.scope.open<CrmRow>(
      context,
      _AccessApplication(
        widget.scope,
        crmValue(row, 'id'),
        crmValue(row, 'name'),
      ),
    );
    if (!mounted || receipt == null) return;
    showAppNotice(
      context,
      receipt['reviewerConfigured'] == true ? '读取申请已提交' : '读取申请已提交，等待配置审核人',
      NoticeTone.success,
    );
  }

  @override
  Widget build(BuildContext context) => CrmFrame(
    title: '申请访问客户',
    subtitle: '客户名称目录',
    back: () => Navigator.pop(context),
    body: Column(
      children: [
        _Search('查找客户名称', (v) => setState(() => search = v)),
        _Paged(
          query: search,
          load: (cursor) => widget.scope.api.discover(cursor, search),
          empty: '未找到客户',
          row: (row) => _tile(
            crmValue(row, 'name'),
            '客户编号：${crmValue(row, 'id')}',
            () => apply(row),
          ),
        ),
      ],
    ),
  );
}

class _AccessApplication extends StatefulWidget {
  const _AccessApplication(this.scope, this.id, this.name);
  final _Scope scope;
  final String id, name;

  @override
  State<_AccessApplication> createState() => _AccessApplicationState();
}

class _AccessApplicationState extends State<_AccessApplication> {
  final resources = <String>{}, keys = <String, String>{};
  String reason = '';
  DateTime? end;
  bool busy = false;
  String? error;

  Future<void> submit() async {
    if (busy || resources.isEmpty || reason.trim().isEmpty) return;
    setState(() {
      busy = true;
      error = null;
    });
    try {
      final body = {
        'resources': resources.toList()..sort(),
        'reason': reason.trim(),
        'endsAt': end == null ? null : _shanghaiInstant(end!),
      };
      final receipt = await widget.scope.api.requestAccess(
        widget.id,
        body,
        keys.putIfAbsent(jsonEncode(body), newCalendarCommandKey),
      );
      if (mounted) Navigator.pop(context, receipt);
    } catch (e) {
      if (mounted) setState(() => error = _error(e));
    } finally {
      if (mounted) setState(() => busy = false);
    }
  }

  @override
  Widget build(BuildContext context) => CrmFrame(
    title: '申请读取资料',
    subtitle: widget.name,
    back: () => Navigator.pop(context),
    dock: CrmButton(
      '提交读取申请',
      busy || resources.isEmpty || reason.trim().isEmpty ? null : submit,
      primary: true,
    ),
    body: Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        crmSection('读取范围'),
        for (final option in {
          ..._shareCollections,
          for (final field in _shareFields.entries)
            'field:${field.key}': field.value,
        }.entries)
          CheckboxListTile(
            title: Text(option.value),
            value: resources.contains(option.key),
            onChanged: busy
                ? null
                : (v) => setState(
                    () => v == true
                        ? resources.add(option.key)
                        : resources.remove(option.key),
                  ),
          ),
        CrmButton(
          '结束时间（上海）：${end == null ? '长期' : _followupTime(end!)}',
          busy
              ? null
              : () async {
                  final v = await _pickShareTime(context, '结束时间', end);
                  if (mounted && v != null) setState(() => end = v);
                },
        ),
        if (end != null)
          CrmButton('改为长期', busy ? null : () => setState(() => end = null)),
        TextField(
          enabled: !busy,
          maxLength: 500,
          decoration: const InputDecoration(labelText: '申请原因'),
          onChanged: (v) => setState(() => reason = v),
        ),
        if (error != null) crmHint(error!, error: true),
      ],
    ),
  );
}
