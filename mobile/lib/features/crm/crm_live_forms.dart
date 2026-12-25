part of 'crm_live_workspace.dart';

class _ValueField {
  const _ValueField(
    this.key,
    this.label,
    this.limit, {
    this.required = false,
    this.date = false,
    this.multiline = false,
    this.choices = const {},
  });
  final String key, label;
  final int limit;
  final bool required, date, multiline;
  final Map<String, String> choices;
}

const _profileFields = [
  _ValueField('name', '客户名称', 100, required: true),
  _ValueField('phone', '联系电话', 32),
  _ValueField('email', '联系邮箱', 200),
  _ValueField('externalId', '商城外部 ID', 200),
  _ValueField('note', '备注', 2000, multiline: true),
  _ValueField('gender', '性别', 16, choices: {'男': '男', '女': '女'}),
  _ValueField('birthDate', '生日', 10, date: true),
  _ValueField('wechat', '微信号', 64),
  _ValueField('address', '地址', 255),
  _ValueField(
    'source',
    '客户来源',
    32,
    choices: {
      'MALL': '商城',
      'OUTREACH': '主动联系',
      'PARTNER_REFERRAL': '伙伴推荐',
      'OTHER': '其他',
    },
  ),
  _ValueField('sourceOther', '具体客户来源', 100, required: true),
  _ValueField('occupation', '职业', 100),
  _ValueField('employer', '单位', 200),
  _ValueField('jobTitle', '职务', 100),
  _ValueField('preferences', '偏好与注意事项', 2000, multiline: true),
  _ValueField('cooperation', '合作意向与需求', 2000, multiline: true),
  _ValueField(
    'lifecycleStage',
    '生命周期',
    32,
    choices: {
      'LEAD': '线索',
      'PROSPECT': '潜客',
      'ACTIVE_CUSTOMER': '活跃客户',
      'AT_RISK': '流失风险',
      'ARCHIVED': '归档',
    },
  ),
  _ValueField('tags', '标签', 640),
  _ValueField('creditCode', '信用代码', 18),
  _ValueField('industry', '所属行业', 64),
  _ValueField(
    'companyScale',
    '企业规模',
    16,
    choices: {'MICRO': '微型', 'SMALL': '小型', 'MEDIUM': '中型', 'LARGE': '大型'},
  ),
  _ValueField('website', '网站', 255),
  _ValueField('companyProfile', '企业简介', 1000, multiline: true),
];
const _companyOnly = {
  'creditCode',
  'industry',
  'companyScale',
  'website',
  'companyProfile',
};
bool _applies(String key, String kind) => kind == 'ENTERPRISE'
    ? !{
        'gender',
        'birthDate',
        'occupation',
        'employer',
        'jobTitle',
      }.contains(key)
    : !_companyOnly.contains(key);
String _formText(Object? value) =>
    value is List ? value.join('、') : value?.toString() ?? '';
List<String> _tags(String value) => value
    .split(RegExp('[、,，]'))
    .map((s) => s.trim())
    .where((s) => s.isNotEmpty)
    .toList();
const _contactFields = [
  _ValueField('name', '联系人姓名', 100, required: true),
  _ValueField('role', '职务', 100),
  _ValueField('phone', '联系电话', 32),
  _ValueField('email', '联系邮箱', 200),
  _ValueField('wechat', '联系微信', 64),
  _ValueField(
    'decisionRole',
    '决策角色',
    32,
    choices: {
      'DECISION_MAKER': '决策人',
      'INFLUENCER': '影响人',
      'PROCUREMENT': '采购',
      'FINANCE': '财务',
      'OTHER': '其他',
    },
  ),
  _ValueField('decisionRoleOther', '具体决策角色', 100, required: true),
  _ValueField('isPrimary', '主联系人', 5, choices: {'true': '是', 'false': '否'}),
  _ValueField('note', '联系人备注', 500, multiline: true),
];

final _phonePattern = RegExp(
  r'^(?:(?:\+?86[- ]?)?1[3-9]\d{9}|0\d{2,3}[- ]?\d{7,8}(?:-\d{1,6})?|\+[1-9][0-9 -]{6,30})$',
);
final _digitPattern = RegExp(r'\d');

String? _checkValue(_ValueField field, String text) {
  final value = text.trim();
  if (value.isEmpty) return field.required ? '请填写${field.label}' : null;
  if (field.key == 'name' && _digitPattern.hasMatch(value)) {
    return '${field.label}不能包含数字';
  }
  if (field.key == 'phone' && !_phonePattern.hasMatch(value)) {
    return '请输入有效的联系电话';
  }
  if (field.key == 'email' &&
      !RegExp(r'^[^@\s]+@[^@\s]+\.[^@\s]+$').hasMatch(value)) {
    return '请填写有效邮箱';
  }
  if (field.key == 'wechat' && RegExp(r'\s').hasMatch(value)) {
    return '微信号不能包含空格';
  }
  if (field.key == 'creditCode' && !RegExp(r'^[0-9A-Z]{18}$').hasMatch(value)) {
    return '信用代码应为 18 位数字或大写字母';
  }
  if (field.key == 'website') {
    final uri = Uri.tryParse(value);
    if (uri == null ||
        !{'http', 'https'}.contains(uri.scheme) ||
        uri.host.isEmpty) {
      return '网址需以 http:// 或 https:// 开头';
    }
  }
  if (field.date) {
    final date = DateTime.tryParse(value);
    if (!RegExp(r'^\d{4}-\d{2}-\d{2}$').hasMatch(value) ||
        date == null ||
        date.year < 1900 ||
        date.year > 2100 ||
        date.toIso8601String().split('T').first != value) {
      return '请输入有效日期（YYYY-MM-DD）';
    }
    if (field.key == 'birthDate' &&
        value.compareTo(_businessDay(DateTime.now())) > 0) {
      return '生日不能晚于今天';
    }
  }
  return null;
}

class _CrmChoices extends StatelessWidget {
  const _CrmChoices(this.field, this.value, this.change, {this.empty = '未选择'});
  final _ValueField field;
  final String value, empty;
  final ValueChanged<String>? change;

  @override
  Widget build(BuildContext context) => Column(
    crossAxisAlignment: CrossAxisAlignment.start,
    children: [
      PaperLabel(field.label, requiredField: field.required),
      Wrap(
        spacing: 6,
        children: [
          for (final option in {
            if (!field.required) '': empty,
            ...field.choices,
          }.entries)
            PaperChip(
              option.value,
              option.key == value,
              change == null ? null : () => change!(option.key),
            ),
        ],
      ),
    ],
  );
}

const _otherFields = {
  'sourceOther': 'source',
  'decisionRoleOther': 'decisionRole',
};

String _choiceLabel(_ValueField field, CrmRow row) {
  final value = _formText(row[field.key]);
  final label = field.choices[value] ?? value;
  final explanation = _formText(row['${field.key}Other']);
  return value == 'OTHER' && explanation.isNotEmpty
      ? '其他（$explanation）'
      : label;
}

Widget _conditionalField(
  _ValueField field,
  Map<String, TextEditingController> controllers,
  bool enabled,
) {
  final selected = controllers[_otherFields[field.key]];
  if (selected == null) return const SizedBox.shrink();
  return ValueListenableBuilder(
    valueListenable: selected,
    builder: (_, value, _) => value.text == 'OTHER'
        ? _field(field, controllers[field.key]!, enabled)
        : const SizedBox.shrink(),
  );
}

Widget _field(
  _ValueField field,
  TextEditingController controller,
  bool enabled,
) => Padding(
  padding: const EdgeInsets.only(bottom: 12),
  child: field.choices.isNotEmpty
      ? FormField<String>(
          key: ValueKey('${field.key}:${controller.text}'),
          initialValue: controller.text,
          enabled: enabled,
          validator: (v) => _checkValue(field, v ?? ''),
          builder: (state) => Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              _CrmChoices(
                field,
                state.value ?? '',
                enabled
                    ? (v) {
                        state.didChange(v);
                        controller.text = v;
                      }
                    : null,
              ),
              if (state.hasError)
                Text(
                  state.errorText!,
                  style: PaperTokens.text(13, false, PaperTokens.red),
                ),
            ],
          ),
        )
      : field.key == 'tags'
      ? _TagField(controller, enabled)
      : Builder(
          builder: (context) => TextFormField(
            controller: controller,
            enabled: enabled,
            maxLength: field.limit,
            minLines: field.multiline ? 3 : 1,
            maxLines: field.multiline ? 5 : 1,
            readOnly: field.date,
            onTap: !field.date || !enabled
                ? null
                : () async {
                    final selected = await showPremiumDatePicker(
                      context,
                      initial: DateTime.tryParse(controller.text),
                      firstDate: DateTime(1900),
                      lastDate: field.key == 'birthDate'
                          ? DateTime.parse(_businessDay(DateTime.now()))
                          : DateTime(2100, 12, 31),
                      title: '选择${field.label}',
                    );
                    if (selected != null && context.mounted) {
                      controller.text = selected
                          .toIso8601String()
                          .split('T')
                          .first;
                    }
                  },
            keyboardType: field.key == 'email'
                ? TextInputType.emailAddress
                : field.key == 'phone'
                ? TextInputType.phone
                : field.multiline
                ? TextInputType.multiline
                : TextInputType.text,
            validator: (value) => _checkValue(field, value ?? ''),
            decoration: PaperInput(
              prefixIcon: field.date ? null : const PaperPencil(),
              labelText: field.required ? null : field.label,
              label: field.required
                  ? Wrap(
                      children: [
                        Text(field.label),
                        Text(
                          ' *',
                          semanticsLabel: '必填',
                          style: PaperTokens.text(14, true, PaperTokens.red),
                        ),
                      ],
                    )
                  : null,
              suffixIcon: !field.date
                  ? null
                  : ValueListenableBuilder(
                      valueListenable: controller,
                      builder: (_, value, _) =>
                          !field.required && value.text.isNotEmpty
                          ? IconButton(
                              tooltip: '清除${field.label}',
                              onPressed: enabled ? controller.clear : null,
                              icon: const Icon(Icons.clear),
                            )
                          : const Icon(Icons.calendar_today_outlined),
                    ),
              counterText: '',
            ),
          ),
        ),
);

const _commonCustomerTags = ['重点客户', '待跟进', '活动意向', '已到访'];

class _TagField extends StatelessWidget {
  const _TagField(this.controller, this.enabled);
  final TextEditingController controller;
  final bool enabled;

  void change(String tag, bool enabled) {
    final tags = _tags(controller.text).toSet();
    if (enabled && tags.length < 20) {
      tags.add(tag);
    } else if (!enabled) {
      tags.remove(tag);
    }
    controller.text = tags.join('、');
  }

  Future<void> add(BuildContext context) async {
    var value = '';
    final tag = await showDialog<String>(
      context: context,
      useRootNavigator: false,
      builder: (context) => AlertDialog(
        title: const Text('新增标签'),
        content: TextField(
          autofocus: true,
          maxLength: 30,
          decoration: const PaperInput(labelText: '标签名称'),
          onChanged: (text) => value = text.trim(),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context),
            child: const Text('取消'),
          ),
          TextButton(
            onPressed: () => Navigator.pop(context, value),
            child: const Text('添加'),
          ),
        ],
      ),
    );
    if (context.mounted &&
        tag != null &&
        tag.isNotEmpty &&
        !RegExp('[、,，]').hasMatch(tag)) {
      change(tag, true);
    }
  }

  @override
  Widget build(BuildContext context) => ValueListenableBuilder(
    valueListenable: controller,
    builder: (_, value, _) {
      final tags = _tags(value.text).toSet();
      return Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          crmSmall('标签'),
          PaperFilterGrid(
            children: [
              for (final tag in {..._commonCustomerTags, ...tags})
                PaperFilter(
                  multiple: true,
                  label: Text(tag),
                  selected: tags.contains(tag),
                  onSelected:
                      enabled && (tags.length < 20 || tags.contains(tag))
                      ? (next) => change(tag, next)
                      : null,
                ),
              if (enabled && tags.length < 20)
                PaperChip('新增标签', false, () => add(context)),
            ],
          ),
        ],
      );
    },
  );
}

Future<bool> _confirmClose(
  BuildContext context,
  String title,
  String message,
  String confirm,
) async =>
    await showDialog<bool>(
      context: context,
      useRootNavigator: false,
      builder: (context) => AlertDialog(
        title: Text(title),
        content: Text(message),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context, false),
            child: const Text('取消'),
          ),
          TextButton(
            onPressed: () => Navigator.pop(context, true),
            child: Text(confirm),
          ),
        ],
      ),
    ) ??
    false;

List<CrmRow> _reconcileContacts(
  List<CrmRow> before,
  List<CrmRow> draft,
  List<CrmRow> latest,
  List<(String, String)> differences,
) {
  final original = {for (final c in before) c['id']: c};
  final mine = {
    for (final c in draft)
      if (c['id'] != null) c['id']: c,
  };
  final result = <CrmRow>[];
  String describe(CrmRow c) => [
    for (final f in _contactFields)
      if (_formText(c[f.key]).isNotEmpty) '${f.label}：${_formText(c[f.key])}',
  ].join('，');
  for (final current in latest) {
    final id = current['id'], old = original[id], edited = mine[id];
    if (old == null) {
      result.add(current);
    } else if (edited == null) {
      differences.add(('移除联系人', '新版：${describe(current)}\n我的：移除'));
    } else {
      final merged = Map<String, dynamic>.from(current);
      for (final f in _contactFields) {
        final k = f.key;
        if (_formText(edited[k]) == _formText(old[k])) continue;
        if (_formText(edited[k]) != _formText(current[k])) {
          differences.add((
            '${current['name']} · ${f.label}',
            '新版：${_formText(current[k])}\n我的：${_formText(edited[k])}',
          ));
        }
        merged[k] = edited[k];
      }
      result.add(merged);
    }
  }
  final currentIds = latest.map((c) => c['id']).toSet();
  for (final c in draft) {
    if (c['id'] == null) {
      result.add(c);
    } else if (!currentIds.contains(c['id']) &&
        _contactFields.any(
          (f) => _formText(c[f.key]) != _formText(original[c['id']]?[f.key]),
        )) {
      differences.add(('联系人已被移除，不会恢复', describe(c)));
    }
  }
  return result;
}

List<CrmRow> _owners(CrmRow? row) {
  if (row == null) return [];
  if (row['owners'] is List) return [...crmRows(row['owners'])];
  if (row['ownerId'] == null && row['ownerName'] == null) return [];
  return [
    {'id': row['ownerId'], 'name': row['ownerName']},
  ];
}

String _ownerNames(List<CrmRow> owners, {bool positions = false}) =>
    owners.isEmpty
    ? '未分配'
    : owners
          .map(
            (o) =>
                '${_shown(o, 'name', '未知员工')}${positions && o['positionLabel'] != null ? '（${o['positionLabel']}）' : ''}',
          )
          .join(' / ');

List<String> _ownerIds(List<CrmRow> owners) =>
    owners.map((o) => crmValue(o, 'id')).toList();

class _ProfileForm extends StatefulWidget {
  const _ProfileForm(
    this.scope, {
    this.profile,
    this.refreshDetail,
    this.onTransfer,
    required this.draft,
  });
  final _Scope scope;
  final CrmRow? profile;
  final CrmRow draft;
  final Future<void> Function()? refreshDetail, onTransfer;
  @override
  State<_ProfileForm> createState() => _ProfileFormState();
}

class _ProfileFormState extends State<_ProfileForm> {
  final form = GlobalKey<FormState>();
  final scroll = ScrollController();
  final text = {
    for (final field in _profileFields) field.key: TextEditingController(),
  };
  final keys = <String, String>{};
  String? confirmedDuplicate;
  bool busy = false, conflict = false, passThrough = false;
  String? error;
  late List<CrmRow> owners;
  late String kind, initial;
  late List<CrmRow> contacts;
  late CrmRow? source;
  List<(String, String)>? comparison;

  @override
  void initState() {
    super.initState();
    restore(widget.profile);
    if (widget.draft.isNotEmpty &&
        widget.draft['version'] == source?['version']) {
      kind = widget.draft['kind'] as String;
      contacts = crmRows(widget.draft['contacts']);
      for (final e in text.entries) {
        e.value.text = _formText(widget.draft[e.key]);
      }
    }
  }

  void restore(CrmRow? row) {
    source = row;
    kind = row?['kind'] == 'ENTERPRISE' ? 'ENTERPRISE' : 'INDIVIDUAL';
    owners = _owners(row);
    contacts = [...crmRows(row?['contacts'])];
    for (final entry in text.entries) {
      entry.value.text = _formText(row?[entry.key]);
    }

    initial = jsonEncode(payload());
  }

  @override
  void dispose() {
    scroll.dispose();
    for (final controller in text.values) {
      controller.dispose();
    }
    super.dispose();
  }

  CrmRow payload() => {
    'kind': kind,
    for (final entry in text.entries)
      if (_applies(entry.key, kind) &&
          (entry.key != 'sourceOther' || text['source']!.text == 'OTHER'))
        entry.key: entry.key == 'tags'
            ? _tags(entry.value.text)
            : entry.value.text.trim(),

    'contacts': contacts,
    if (source != null) ...{
      'status': source!['status'],
      'version': source!['version'],
    },
  };

  Future<void> close() async {
    if (busy || passThrough) return;
    final dirty = initial != jsonEncode(payload());
    if (dirty) {
      final result = await _leaveDraft(context, '保留这次填写的内容？', '放弃修改');
      if (result == null || !mounted) return;
      widget.draft.clear();
      if (result) widget.draft.addAll(payload());
    }
    if (mounted) Navigator.of(context).pop();
  }

  Future<void> contact([int? index]) async {
    final current = index == null ? null : contacts[index];
    CrmRow? draft;
    final accepted = await widget.scope.open<bool>(
      context,
      _ValueForm(
        title: index == null ? '新增联系人' : '编辑联系人',
        fields: _contactFields,
        initial: current ?? const {},
        submit: (body, _) async {
          draft = {if (current?['id'] != null) 'id': current!['id'], ...body};
          draft!['isPrimary'] = body['isPrimary'] == 'true';
        },
      ),
    );
    if (!mounted || accepted != true || draft == null) return;
    setState(() {
      if (index == null) {
        contacts.add(draft!);
      } else {
        contacts[index] = draft!;
      }
    });
  }

  Future<void> removeContact(int index) async {
    if (await _confirmClose(context, '移除此联系人？', '保存档案后生效。', '移除') && mounted) {
      setState(() => contacts.removeAt(index));
    }
  }

  Future<void> discardAfterDenial() async {
    final refresh = widget.refreshDetail;
    Navigator.of(context).pop();
    await refresh?.call();
  }

  Future<void> reload() async {
    if (busy || source == null) return;
    setState(() => busy = true);
    try {
      final value = await widget.scope.api.customer(crmValue(source!, 'id'));
      if (!mounted) return;
      final latest = value['customer'] as CrmRow;
      if (latest['id'] != source!['id'] ||
          latest['kind'] != kind ||
          latest['version'] is! int ||
          !widget.scope.founder ||
          value['canEditProfile'] != true) {
        await discardAfterDenial();
        return;
      }
      final old = source!;
      if (kind == 'ENTERPRISE') {
        bool complete(Object? rows) {
          if (rows is! List) return false;
          final ids = <String>{};
          return rows.every(
            (row) =>
                row is CrmRow &&
                row['id'] is String &&
                (row['id'] as String).isNotEmpty &&
                ids.add(row['id'] as String),
          );
        }

        if (!complete(old['contacts']) || !complete(latest['contacts'])) {
          setState(() => error = '联系人列表不完整，无法安全合并，请返回详情重新核对。');
          return;
        }
      }
      final mine = {for (final e in text.entries) e.key: e.value.text};
      final mineOwners = owners;
      final mineContacts = contacts;
      setState(() {
        restore(latest);
        final differences = <(String, String)>[];
        for (final field in _profileFields.where(
          (f) => _applies(f.key, kind),
        )) {
          if (mine[field.key] == _formText(old[field.key])) continue;
          if (mine[field.key] != text[field.key]!.text) {
            differences.add((
              field.label,
              '新版：${text[field.key]!.text}\n我的：${mine[field.key]}',
            ));
          }
          text[field.key]!.text = mine[field.key]!;
        }
        if (!listEquals(_ownerIds(mineOwners), _ownerIds(owners))) {
          differences.add((
            '我方跟进负责人',
            '新版：${_ownerNames(owners)}\n我的：${_ownerNames(mineOwners)}',
          ));
          if (!listEquals(_ownerIds(mineOwners), _ownerIds(_owners(old)))) {
            owners = mineOwners;
          }
        }
        contacts = _reconcileContacts(
          crmRows(old['contacts']),
          mineContacts,
          contacts,
          differences,
        );
        comparison = differences;
        error = null;
      });
    } on ApiFailure catch (e) {
      if (!mounted) return;
      if ([401, 403, 404].contains(e.statusCode)) {
        await discardAfterDenial();
      } else {
        setState(() => error = _error(e));
      }
    } catch (e) {
      if (mounted) setState(() => error = _error(e));
    } finally {
      if (mounted) setState(() => busy = false);
    }
  }

  Future<void> save() async {
    if (busy || conflict || !(form.currentState?.validate() ?? false)) return;
    FocusScope.of(context).unfocus();
    final body = payload();
    final fingerprint = jsonEncode(body);
    if (confirmedDuplicate == fingerprint) body['confirmDuplicate'] = true;
    setState(() {
      busy = true;
      error = null;
    });
    try {
      final created = source == null
          ? await widget.scope.api.createCustomer(
              body,
              keys.putIfAbsent(jsonEncode(body), newCalendarCommandKey),
            )
          : await widget.scope.api.updateCustomer(
              crmValue(source!, 'id'),
              body,
            );
      if (!mounted) return;
      widget.draft.clear();
      passThrough = true;
      Navigator.of(context).pop(created);
    } on ApiFailure catch (e) {
      if (!mounted) return;
      if (source != null && [401, 403, 404].contains(e.statusCode)) {
        await discardAfterDenial();
        return;
      }
      if (e.code == 'CUSTOMER_POSSIBLE_DUPLICATE' &&
          confirmedDuplicate != fingerprint) {
        final confirmed = await _confirmClose(
          context,
          '可能已有同一客户',
          '本公司已有同名或联系方式相同的档案。可取消并在目录核对，确认是不同客户后再建档。',
          '仍然建档',
        );
        if (confirmed && mounted) {
          confirmedDuplicate = fingerprint;
          setState(() => busy = false);
          await save();
        }
      } else {
        setState(() {
          conflict =
              e.code == 'VERSION_CONFLICT' || e.code == 'CUSTOMER_ARCHIVED';
          error = e.code == 'VERSION_CONFLICT'
              ? '档案版本已变化，请读取新版并核对修改。'
              : _error(e);
        });
        if (conflict && scroll.hasClients) scroll.jumpTo(0);
      }
    } catch (e) {
      if (mounted) setState(() => error = _error(e));
    } finally {
      if (mounted) setState(() => busy = false);
    }
  }

  @override
  Widget build(BuildContext context) => PopScope(
    canPop: passThrough,
    onPopInvokedWithResult: (didPop, _) {
      if (!didPop) close();
    },
    child: CrmFrame(
      title: source == null ? '新增客户' : '编辑客户档案',
      subtitle: '客户手帐',
      trailing:
          source == null && widget.scope.founder && widget.onTransfer != null
          ? PaperButton(
              '表格工具',
              busy ? null : widget.onTransfer,
              action: PaperAction.secondary,
              size: 14,
            )
          : null,
      back: close,
      scroll: scroll,
      dock: SizedBox(
        width: double.infinity,
        child: CrmButton(
          busy ? '处理中…' : '保存档案',
          busy || conflict ? null : save,
          primary: true,
        ),
      ),
      body: Form(
        key: form,
        autovalidateMode: AutovalidateMode.onUserInteraction,
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            if (error != null) ...[crmHint(error!, error: true), crmGap],
            if (conflict && comparison == null)
              CrmButton('读取新版', busy ? null : reload),
            if (comparison case final differences?) ...[
              crmSection('资料已更新，请核对最新值'),
              if (differences.isNotEmpty) crmFields(differences),
              CrmButton(
                '已核对，继续编辑',
                () => setState(() {
                  comparison = null;
                  conflict = false;
                }),
              ),
            ],
            CrmSegments(const ['个人客户', '企业客户'], kind == 'INDIVIDUAL' ? 0 : 1, (
              index,
            ) async {
              if (busy ||
                  source != null ||
                  (index == 0) == (kind == 'INDIVIDUAL')) {
                return;
              }
              if (index == 0 &&
                  contacts.isNotEmpty &&
                  !await _confirmClose(
                    context,
                    '改为个人客户？',
                    '保存后将移除企业联系人。',
                    '确认变更',
                  )) {
                return;
              }
              if (!mounted) return;
              setState(() {
                kind = index == 0 ? 'INDIVIDUAL' : 'ENTERPRISE';
                if (index == 0) contacts = [];
              });
            }),
            crmGap,
            for (final field in _profileFields.where(
              (f) => _applies(f.key, kind),
            )) ...[
              if (field.key == 'name') crmSection('基础身份与联系'),
              if (field.key == 'source') crmSection('商业属性'),
              if (field.key == 'creditCode') crmSection('企业信息'),
              if (_otherFields.containsKey(field.key))
                _conditionalField(field, text, !busy)
              else
                _field(field, text[field.key]!, !busy),
            ],
            crmSmall('对接员工由分享授权自动更新。'),
            if (kind == 'ENTERPRISE') ...[
              crmSection(
                '企业联系人',
                action: CrmButton(
                  '新增联系人',
                  busy || contacts.length >= 30 ? null : contact,
                  plain: true,
                ),
              ),
              for (var i = 0; i < contacts.length; i++)
                ListTile(
                  title: crmText(crmValue(contacts[i], 'name'), 15, bold: true),
                  subtitle: crmSmall(crmValue(contacts[i], 'role')),
                  onTap: busy ? null : () => contact(i),
                  trailing: IconButton(
                    tooltip: '移除联系人',
                    icon: const Icon(Icons.person_remove_outlined),
                    onPressed: busy ? null : () => removeContact(i),
                  ),
                ),
            ],
          ],
        ),
      ),
    ),
  );
}

class _ValueForm extends StatefulWidget {
  const _ValueForm({
    required this.title,
    required this.fields,
    required this.submit,
    this.initial = const {},
    this.submitLabel = '保存',
    this.onConflict,
    this.reloadDraft,
  });
  final String title, submitLabel;
  final List<_ValueField> fields;
  final CrmRow initial;
  final Future<void> Function(CrmRow, String) submit;
  final VoidCallback? onConflict;
  final Future<CrmRow?> Function()? reloadDraft;
  @override
  State<_ValueForm> createState() => _ValueFormState();
}

class _ValueFormState extends State<_ValueForm> {
  final form = GlobalKey<FormState>();
  final requests = <String, String>{};
  late final text = {
    for (final field in widget.fields)
      field.key: TextEditingController(
        text: crmValue(widget.initial, field.key),
      ),
  };
  late final initial = jsonEncode(payload());
  late CrmRow baseline = Map.of(widget.initial);
  CrmRow? comparison;
  bool busy = false, stale = false;
  String? error;

  @override
  void initState() {
    super.initState();
    initial;
  }

  @override
  void dispose() {
    for (final controller in text.values) {
      controller.dispose();
    }
    super.dispose();
  }

  CrmRow payload() => {
    for (final field in widget.fields)
      if (!_otherFields.containsKey(field.key) ||
          text[_otherFields[field.key]]?.text == 'OTHER')
        field.key: text[field.key]!.text.trim(),
  };

  Future<void> close() async {
    if (busy) return;
    if (initial != jsonEncode(payload()) &&
        !await _confirmClose(context, '放弃未保存的修改？', '退出后不会保存本次填写的内容。', '放弃修改')) {
      return;
    }
    if (mounted) Navigator.of(context).pop();
  }

  Future<void> save() async {
    if (busy || stale || !(form.currentState?.validate() ?? false)) return;
    FocusScope.of(context).unfocus();
    final body = payload();
    setState(() {
      busy = true;
      error = null;
    });
    try {
      await widget.submit(
        body,
        requests.putIfAbsent(jsonEncode(body), newCalendarCommandKey),
      );
      if (mounted) Navigator.of(context).pop(true);
    } catch (e) {
      if (!mounted) return;
      if (widget.reloadDraft != null && e is ApiFailure) {
        if ([401, 403, 404].contains(e.statusCode)) {
          setState(() => stale = true);
          await widget.reloadDraft!();
          if (mounted) Navigator.of(context).pop(false);
          return;
        }
        if (e.code == 'CUSTOMER_ARCHIVED') {
          await widget.reloadDraft!();
          if (mounted) {
            paperNotice(context, _error(e));
            Navigator.of(context).pop(false);
          }
          return;
        }
        if (e.code == 'VERSION_CONFLICT') {
          setState(() => stale = true);
          final latest = await widget.reloadDraft!();
          if (!mounted) return;
          if (latest == null) {
            Navigator.of(context).pop(false);
            return;
          }
          for (final f in widget.fields.where((f) => f.key != 'reason')) {
            if (text[f.key]!.text == _formText(baseline[f.key])) {
              text[f.key]!.text = _formText(latest[f.key]);
            }
          }
          setState(() {
            baseline = Map.of(latest);
            comparison = latest;
            requests.clear();
          });
          return;
        }
      }
      setState(() {
        error = _error(e);
        stale =
            e is ApiFailure &&
            e.code == 'VERSION_CONFLICT' &&
            widget.onConflict != null;
      });
      if (stale) widget.onConflict!();
    } finally {
      if (mounted) setState(() => busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final actions = SizedBox(
      width: double.infinity,
      child: CrmButton(
        busy ? '处理中…' : widget.submitLabel,
        busy || stale ? null : save,
        primary: true,
      ),
    );
    final body = busy && stale && widget.reloadDraft != null
        ? const LinearProgressIndicator()
        : Form(
            key: form,
            autovalidateMode: AutovalidateMode.onUserInteraction,
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                if (error != null) ...[crmHint(error!, error: true), crmGap],
                if (comparison case final latest?) ...[
                  crmSection('资料已更新，请核对最新值'),
                  crmFields([
                    for (final f in widget.fields.where(
                      (f) => f.key != 'reason',
                    ))
                      (
                        f.label,
                        f.choices[_formText(latest[f.key])] ??
                            _shown(latest, f.key),
                      ),
                  ]),
                  CrmButton(
                    '已核对，继续编辑',
                    () => setState(() {
                      stale = false;
                      comparison = null;
                    }),
                    plain: true,
                  ),
                  crmGap,
                ],
                for (final field in widget.fields)
                  if (_otherFields.containsKey(field.key)) ...[
                    _conditionalField(field, text, !busy),
                  ] else if (field.choices.isEmpty ||
                      field.choices.length > 3) ...[
                    _field(field, text[field.key]!, !busy),
                  ] else ...[
                    crmSection(field.label),
                    CrmSegments(
                      field.choices.values.toList(),
                      field.choices.keys.toList().indexOf(
                        text[field.key]!.text,
                      ),
                      (index) {
                        if (!busy) {
                          setState(
                            () => text[field.key]!.text = field.choices.keys
                                .elementAt(index),
                          );
                        }
                      },
                    ),
                    crmGap,
                  ],
              ],
            ),
          );
    return PopScope(
      canPop: false,
      onPopInvokedWithResult: (didPop, _) {
        if (!didPop) close();
      },
      child: CrmFrame(
        title: widget.title,
        subtitle: '客户手帐',
        back: close,
        dock: actions,
        body: body,
      ),
    );
  }
}

Future<bool?> _leaveDraft(BuildContext context, String title, String discard) =>
    paperSheet<bool>(
      context,
      title,
      (c) => Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          crmSmall('草稿只在当前页面会话中保留，附件需重新选择。'),
          crmGap,
          PaperButton('保存草稿并返回', () => Navigator.pop(c, true)),
          PaperButton(
            discard,
            () => Navigator.pop(c, false),
            action: PaperAction.danger,
          ),
          PaperButton('取消', () => Navigator.pop(c), action: PaperAction.ghost),
        ],
      ),
    );
