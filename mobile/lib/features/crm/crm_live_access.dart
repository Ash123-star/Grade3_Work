part of 'crm_live_workspace.dart';

class _AccessApplication extends StatefulWidget {
  const _AccessApplication(this.scope, this.id, this.name, this.visible);
  final _Scope scope;
  final String id, name;
  final Set<String> visible;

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

  Map<String, String> get requestable => {
    for (final e in customerFieldLabels.entries)
      if (!widget.visible.contains(e.key)) 'field:${e.key}': e.value,
  };
  Map<String, String> get allFields => {
    for (final e in customerFieldLabels.entries) 'field:${e.key}': e.value,
  };
  Set<String> get visibleResources => {
    for (final key in widget.visible) 'field:$key',
  };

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
    title: '申请更多字段',
    subtitle: widget.name,
    back: () => Navigator.pop(context),
    dock: CrmButton(
      '提交查看申请',
      busy || resources.isEmpty || reason.trim().isEmpty ? null : submit,
      primary: true,
    ),
    body: Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        crmSection('客户字段模板'),
        crmSmall(
          '已可见 ${widget.visible.length} 项 · 可申请 ${requestable.length} 项',
        ),
        const SizedBox(height: 10),
        if (requestable.isEmpty) ...[
          crmHint('当前客户字段均已可见'),
          const SizedBox(height: 10),
        ],
        PaperTree(
          _fieldTree(allFields, visible: visibleResources),
          resources,
          expanded,
          update: busy || requestable.isEmpty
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
