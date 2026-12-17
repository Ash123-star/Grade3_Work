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
        _Search('查找客户名称 *', (v) => setState(() => search = v.trim())),
        if (search.isEmpty)
          crmHint('输入客户名称后搜索，仅显示可申请的名称。')
        else
          _Paged(
            query: search,
            load: (cursor) => widget.scope.api.discover(cursor, search),
            empty: '未找到客户',
            row: (row) =>
                _tile(crmValue(row, 'name'), '申请访问', () => apply(row)),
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
  final expanded = <String>{};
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
        PaperTree(
          _fieldTree({
            ..._shareCollections,
            for (final e in _shareFields.entries) 'field:${e.key}': e.value,
          }),
          resources,
          expanded,
          update: busy
              ? null
              : (v) => setState(() {
                  resources
                    ..clear()
                    ..addAll(v);
                }),
          toggle: (k) => setState(() {
            if (!expanded.remove(k)) expanded.add(k);
          }),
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
          decoration: const PaperInput(labelText: '申请原因', suffixText: '*'),
          onChanged: (v) => setState(() => reason = v),
        ),
        if (error != null) crmHint(error!, error: true),
      ],
    ),
  );
}
