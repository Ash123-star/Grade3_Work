part of 'crm_live_workspace.dart';

String _shown(CrmRow row, String key, [String fallback = '未填写']) {
  final value = crmValue(row, key);
  return value.isEmpty ? fallback : value;
}

Widget _contactLine(String label, String value) => Padding(
  padding: const EdgeInsets.only(top: 8),
  child: crmText('$label：$value', 14),
);

String _businessDay(Object? value) {
  final date = DateTime.tryParse('${value ?? ''}');
  if (date == null) return '未记录';
  return date
      .toUtc()
      .add(const Duration(hours: 8))
      .toIso8601String()
      .split('T')
      .first;
}

class _Customer extends StatefulWidget {
  const _Customer(this.scope, this.id, this.profileChanged);
  final _Scope scope;
  final String id;
  final VoidCallback profileChanged;

  @override
  State<_Customer> createState() => _CustomerState();
}

class _CustomerState extends State<_Customer> with WidgetsBindingObserver {
  final projection = ValueNotifier<CrmRow?>(null);
  var navigation = GlobalKey<NavigatorState>();
  Timer? boundary;
  Object? failure;
  int request = 0;
  bool background = false;
  bool choosingAttachment = false;
  Completer<bool>? pickerCheck;

  // Android pauses the app while DocumentsUI owns the screen. Keep only this
  // round trip mounted, and gate uploads and visibility on fresh permissions.
  Future<List<SelectedAttachment>?> chooseAttachment(
    Future<List<SelectedAttachment>?> Function() open,
  ) async {
    choosingAttachment = true;
    try {
      final files = await open();
      if (pickerCheck != null && !await pickerCheck!.future) return null;
      return mounted && projection.value != null ? files : null;
    } finally {
      choosingAttachment = false;
    }
  }

  void finishPickerCheck(bool allowed) {
    pickerCheck?.complete(allowed);
    pickerCheck = null;
  }

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    refresh();
  }

  void invalidate([Object? error]) {
    finishPickerCheck(false);
    request++;
    boundary?.cancel();
    setState(() {
      failure = error;
      projection.value = null;
      navigation = GlobalKey<NavigatorState>();
    });
    widget.profileChanged();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.hidden ||
        state == AppLifecycleState.paused) {
      if (!background) {
        background = true;
        if (choosingAttachment) {
          request++;
          setState(() => pickerCheck ??= Completer<bool>());
        } else {
          invalidate();
        }
      }
    } else if (state == AppLifecycleState.resumed && background) {
      background = false;
      refresh();
    }
  }

  Future<CrmRow?> refresh() async {
    if (!mounted || background) return null;
    final ticket = ++request;
    final elapsed = Stopwatch()..start();
    try {
      final value = await widget.scope.api.customer(widget.id);
      if (!mounted || request != ticket) return null;
      boundary?.cancel();
      if (value['nextAccessChangeAt'] != null) {
        final until = DateTime.parse(value['nextAccessChangeAt']);
        final checked = DateTime.parse(value['accessCheckedAt']);
        final remaining = until.difference(checked) - elapsed.elapsed;
        if (remaining <= Duration.zero) {
          invalidate(
            const ApiFailure(FailureKind.validation, '授权期限已变化，正在重新核对'),
          );
          boundary = Timer(const Duration(milliseconds: 100), refresh);
          return null;
        }
        boundary = Timer(remaining, () {
          invalidate();
          refresh();
        });
      }
      if (pickerCheck != null &&
          (value['customer']['status'] == 'ARCHIVED' ||
              (!widget.scope.founder && value['canAppendProgress'] != true))) {
        invalidate(const ApiFailure(FailureKind.forbidden, '已无法为此客户写跟进'));
        return null;
      }
      setState(() {
        finishPickerCheck(true);
        failure = null;
        projection.value = value;
      });
      return value;
    } catch (e) {
      if (mounted && request == ticket) invalidate(e);
      return null;
    }
  }

  @override
  void dispose() {
    finishPickerCheck(false);
    WidgetsBinding.instance.removeObserver(this);
    boundary?.cancel();
    projection.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    void back() => Navigator.of(context).pop();
    if (projection.value == null) {
      return CrmFrame(
        title: '客户详情',
        subtitle: '客户手帐',
        back: back,
        body: failure == null
            ? const LinearProgressIndicator()
            : _failure(failure, refresh),
      );
    }
    // Replacing this navigator also destroys drafts and previews for this customer.
    return Offstage(
      offstage: pickerCheck != null,
      child: NavigatorPopHandler<Object?>(
        onPopWithResult: (_) => navigation.currentState?.maybePop(),
        child: Navigator(
          key: navigation,
          onGenerateRoute: (_) => MaterialPageRoute<void>(
            builder: (_) => ValueListenableBuilder<CrmRow?>(
              valueListenable: projection,
              builder: (_, data, _) => data == null
                  ? const SizedBox.shrink()
                  : _CustomerContent(
                      widget.scope,
                      widget.id,
                      data,
                      refresh,
                      widget.profileChanged,
                      back,
                    ),
            ),
          ),
        ),
      ),
    );
  }
}

class _CustomerContent extends StatefulWidget {
  const _CustomerContent(
    this.scope,
    this.id,
    this.data,
    this.refresh,
    this.profileChanged,
    this.back,
  );
  final _Scope scope;
  final String id;
  final CrmRow data;
  final Future<CrmRow?> Function() refresh;
  final VoidCallback profileChanged, back;
  @override
  State<_CustomerContent> createState() => _CustomerContentState();
}

class _CustomerContentState extends State<_CustomerContent> {
  int tab = 0;
  final followDraft = <String, dynamic>{}, editDraft = <String, dynamic>{};
  @override
  void didUpdateWidget(_CustomerContent old) {
    super.didUpdateWidget(old);
    if (widget.data['canAppendProgress'] != true && !widget.scope.founder) {
      followDraft.clear();
    }
    if (widget.data['customer']['version'] != old.data['customer']['version']) {
      editDraft.clear();
    }
  }

  final scroll = ScrollController();
  String get id => widget.id;

  @override
  void dispose() {
    scroll.dispose();
    super.dispose();
  }

  void refresh() => widget.refresh();

  Future<void> refreshDetail() async {
    await widget.refresh();
    if (mounted) widget.profileChanged();
  }

  Future<void> edit(CrmRow row) async {
    final saved = await widget.scope.open<CrmRow>(
      context,
      _ProfileForm(
        widget.scope,
        draft: editDraft,
        profile: row,
        refreshDetail: refreshDetail,
      ),
    );
    if (!mounted || saved == null) return;
    widget.profileChanged();
    refresh();
  }

  Future<void> progress() async {
    final saved = await widget.scope.open<CrmRow>(
      context,
      _FollowupForm(
        widget.scope,
        id,
        followDraft,
        widget.data['memberPeriod'] as CrmRow?,
      ),
    );
    if (!mounted || saved == null) return;
    if (saved['status'] == 'PENDING_REVIEW') {
      showAppNotice(
        context,
        '跟进已提交，${saved['reviewerName'] == null ? '等待分配审核人' : '等待${saved['reviewerName']}审核'}。',
        NoticeTone.success,
      );
    }
    refresh();
  }

  Future<void> entryForm([CrmRow? entry]) async {
    final saved = await widget.scope.open<bool>(
      context,
      _ValueForm(
        title: entry == null ? '新增资料' : '编辑资料',
        fields: const [
          _ValueField('title', '资料名称', 100, required: true),
          _ValueField('content', '资料内容', 4000, required: true, multiline: true),
        ],
        initial: entry ?? const {},
        onConflict: refresh,
        submit: (body, key) async {
          await widget.scope.api.saveEntry(
            id,
            {...body, 'version': entry?['version'] ?? 0},
            entryId: entry?['id'] as String?,
            key: key,
          );
        },
      ),
    );
    if (mounted && saved == true) refresh();
  }

  Future<void> share(CrmRow data) async {
    final changed = await widget.scope.open<bool>(
      context,
      _SharePage(widget.scope, id, data),
    );
    if (mounted) {
      if (changed == true) paperNotice(context, '已确认授权');
      await refreshDetail();
    }
  }

  Future<void> requestChange(CrmRow data, String type, [CrmRow? entry]) async {
    final row = data['customer'] as CrmRow;
    final allowed = (data['editableFields'] as List? ?? [])
        .whereType<String>()
        .toSet();
    final fields = type == 'PROFILE'
        ? _profileFields
              .where((f) => allowed.contains(_otherFields[f.key] ?? f.key))
              .toList()
        : const [
            _ValueField('title', '资料名称', 100, required: true),
            _ValueField(
              'content',
              '资料内容',
              4000,
              required: true,
              multiline: true,
            ),
          ];
    var old = type == 'PROFILE' ? row : entry ?? <String, dynamic>{};
    var version = entry?['version'] ?? data['expectedVersion'];
    CrmRow values() => {for (final f in fields) f.key: _formText(old[f.key])};
    final submitted = await widget.scope.open<bool>(
      context,
      _ValueForm(
        title: type == 'PROFILE'
            ? '申请修改资料'
            : entry == null
            ? '提议新增条目'
            : '申请修改条目',
        submitLabel: '提交审核',
        fields: [
          ...fields,
          const _ValueField(
            'reason',
            '修改理由',
            500,
            required: true,
            multiline: true,
          ),
        ],
        initial: values(),
        reloadDraft: () async {
          final latest = await widget.refresh();
          if (latest == null) return null;
          final profile = latest['customer'] as CrmRow;
          if (profile['status'] == 'ARCHIVED') return null;
          version = latest['expectedVersion'];
          if (type == 'PROFILE') {
            final rights = (latest['editableFields'] as List? ?? []);
            if (!fields.every(
              (f) => rights.contains(_otherFields[f.key] ?? f.key),
            )) {
              return null;
            }
            old = profile;
          } else if (entry != null) {
            final entryId = entry['id'];
            if (!(latest['editableEntryIds'] as List? ?? []).contains(
              entryId,
            )) {
              return null;
            }
            final current = crmRows(
              latest['entries'],
            ).where((e) => e['id'] == entryId).firstOrNull;
            if (current == null) return null;
            old = current;
            version = current['version'];
          } else if (latest['canProposeEntry'] != true) {
            return null;
          }
          return values();
        },
        submit: (body, key) async {
          final changes = <String, dynamic>{
            for (final f in fields)
              if (body.containsKey(f.key) &&
                  _formText(old[f.key]) != body[f.key])
                f.key: f.key == 'tags' ? _tags(body[f.key]) : body[f.key],
          };
          if (changes.isEmpty) {
            throw const ApiFailure(FailureKind.validation, '尚未修改任何字段');
          }
          await widget.scope.api.submitCustomerChangeRequest(id, {
            'changeType': type,
            'expectedVersion': version,
            'reason': body['reason'],
            'changes': changes,
            if (entry != null) 'entryId': entry['id'],
          }, key);
        },
      ),
    );
    if (mounted && submitted == true) {
      paperNotice(context, '申请已提交，正式档案尚未改变。');
      refresh();
    }
  }

  Future<void> requestFields() async {
    final row = widget.data['customer'] as CrmRow;
    final visible = <String>{
      for (final key in customerFieldLabels.keys)
        if (row.containsKey(key)) key,
    };
    final receipt = await widget.scope.open<CrmRow>(
      context,
      _AccessApplication(
        widget.scope,
        id,
        _shown(row, 'name', '已分享客户资料'),
        visible,
      ),
    );
    if (!mounted || receipt == null) return;
    showAppNotice(context, '查看申请已提交', NoticeTone.success);
  }

  Future<void> requests() async {
    await widget.scope.open<void>(context, _CustomerRequests(widget.scope));
    if (mounted) refresh();
  }

  Future<void> requestContact(CrmRow data, int index) async {
    var contacts = crmRows((data['customer'] as CrmRow)['contacts']);
    var current = contacts[index];
    final contactId = current['id'];
    var version = data['expectedVersion'];
    var all = (data['editableFields'] as List? ?? []).contains('contacts');
    final submitted = await widget.scope.open<bool>(
      context,
      _ValueForm(
        title: '申请修改联系人',
        submitLabel: '提交审核',
        fields: [
          ..._contactFields,
          const _ValueField(
            'reason',
            '修改理由',
            500,
            required: true,
            multiline: true,
          ),
        ],
        initial: current,
        reloadDraft: () async {
          final latest = await widget.refresh();
          if (latest == null ||
              !(latest['editableContactIds'] as List? ?? []).contains(
                contactId,
              )) {
            return null;
          }
          final profile = latest['customer'] as CrmRow;
          if (profile['status'] == 'ARCHIVED') return null;
          contacts = crmRows(profile['contacts']);
          final match = contacts.where((c) => c['id'] == contactId).firstOrNull;
          if (match == null) return null;
          current = match;
          all = (latest['editableFields'] as List? ?? []).contains('contacts');
          version = latest['expectedVersion'];
          return current;
        },
        submit: (body, key) async {
          final updated = {
            ...current,
            for (final f in _contactFields)
              if (body.containsKey(f.key) &&
                  _formText(current[f.key]) != body[f.key])
                f.key: f.key == 'isPrimary'
                    ? body[f.key] == 'true'
                    : body[f.key],
          };
          if (updated['decisionRole'] != 'OTHER') {
            updated.remove('decisionRoleOther');
          }
          final changes = all
              ? [for (final c in contacts) c['id'] == contactId ? updated : c]
              : [updated];
          await widget.scope.api.submitCustomerChangeRequest(id, {
            'changeType': 'PROFILE',
            'expectedVersion': version,
            'reason': body['reason'],
            'changes': {'contacts': changes},
          }, key);
        },
      ),
    );
    if (mounted && submitted == true) {
      paperNotice(context, '申请已提交，正式档案尚未改变。');
      refresh();
    }
  }

  Widget? _archiveActions(CrmRow row, CrmRow data) {
    if (row['status'] == 'ARCHIVED' || data['readOnly'] == true) return null;
    if (widget.scope.founder) {
      return data['canEditProfile'] != false
          ? CrmButton('编辑档案', () => edit(row), plain: true)
          : null;
    }
    final editable = (data['editableFields'] as List? ?? []).any(
      (k) => _profileFields.any((f) => f.key == k),
    );
    return Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        if (editable) ...[
          CrmButton(
            '申请修改资料',
            () => requestChange(data, 'PROFILE'),
            plain: true,
            height: 38,
            size: 13,
          ),
          const SizedBox(width: 4),
        ],
        CrmButton('申请更多字段', requestFields, plain: true, height: 38, size: 13),
      ],
    );
  }

  Widget archive(CrmRow row, CrmRow data, {Widget? member}) => Column(
    crossAxisAlignment: CrossAxisAlignment.stretch,
    children: [
      crmSection('客户档案', action: _archiveActions(row, data)),

      PaperFold(
        '基本信息',
        crmFields([
          for (final f in _profileFields)
            if (!{
                  'phone',
                  'email',
                  'note',
                  'externalId',
                  'preferences',
                  'cooperation',
                }.contains(f.key) &&
                _formText(row[f.key]).isNotEmpty)
              if (!_otherFields.containsKey(f.key))
                (f.label, _choiceLabel(f, row)),
          if (!row.containsKey('name') && row.containsKey('kind'))
            ('类型', row['kind'] == 'ENTERPRISE' ? '企业' : '个人'),
        ]),
        open: true,
      ),
      if ([
        'preferences',
        'cooperation',
      ].any((k) => crmValue(row, k).isNotEmpty)) ...[
        const SizedBox(height: 16),
        PaperFold(
          '偏好与需求',
          crmFields([
            if (crmValue(row, 'preferences').isNotEmpty)
              ('偏好', crmValue(row, 'preferences')),
            if (crmValue(row, 'cooperation').isNotEmpty)
              ('合作需求', crmValue(row, 'cooperation')),
          ]),
        ),
      ],
      if (['phone', 'email', 'externalId', 'note'].any(row.containsKey)) ...[
        const SizedBox(height: 16),
        PaperFold(
          '联系方式',
          crmFields([
            for (final f in _profileFields)
              if ({'phone', 'email', 'externalId', 'note'}.contains(f.key) &&
                  row.containsKey(f.key))
                (f.label, _shown(row, f.key)),
          ]),
          count: [
            'phone',
            'email',
            'externalId',
            'note',
          ].where(row.containsKey).length,
        ),
      ],
      if (row['kind'] != 'INDIVIDUAL' && row.containsKey('contacts')) ...[
        const SizedBox(height: 16),
        PaperFold(
          '企业联系人',
          Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              if (crmRows(row['contacts']).isEmpty) crmHint('暂无可见的企业联系人'),
              for (final primary in [true, false])
                for (final (index, contact) in crmRows(row['contacts']).indexed)
                  if ((contact['isPrimary'] == true) == primary) ...[
                    CrmSurface(
                      Padding(
                        padding: const EdgeInsets.symmetric(vertical: 10),
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.stretch,
                          children: [
                            Wrap(
                              spacing: 8,
                              runSpacing: 6,
                              crossAxisAlignment: WrapCrossAlignment.center,
                              children: [
                                crmText(
                                  _shown(contact, 'name'),
                                  18,
                                  bold: true,
                                ),
                                if (primary)
                                  crmStatusPill('主联系人', accent: true),
                                if (contact['decisionRole'] != null)
                                  crmStatusPill(
                                    _choiceLabel(
                                      _contactFields.firstWhere(
                                        (f) => f.key == 'decisionRole',
                                      ),
                                      contact,
                                    ),
                                  ),
                              ],
                            ),
                            _contactLine('职务', _shown(contact, 'role')),
                            _contactLine('电话', _shown(contact, 'phone')),
                            _contactLine('邮箱', _shown(contact, 'email')),
                            if (contact['wechat'] != null)
                              _contactLine('微信', _shown(contact, 'wechat')),
                            if (contact['note'] != null)
                              _contactLine('备注', _shown(contact, 'note')),
                            if (!widget.scope.founder &&
                                row['status'] != 'ARCHIVED' &&
                                (data['editableContactIds'] as List? ?? [])
                                    .contains(contact['id']))
                              CrmButton(
                                '申请修改此联系人',
                                () => requestContact(data, index),
                                plain: true,
                              ),
                          ],
                        ),
                      ),
                    ),
                    crmGap,
                  ],
            ],
          ),
          open: true,
          count: crmRows(row['contacts']).length,
        ),
      ],
      if (_owners(row).isNotEmpty) ...[
        const SizedBox(height: 16),
        PaperFold(
          '对接员工',
          _OwnerRoster(_owners(row)),
          open: true,
          count: _owners(row).length,
        ),
      ],
      if (member != null) ...[const SizedBox(height: 16), member],
      crmSection(
        '补充资料',
        action: row['status'] == 'ARCHIVED' || data['readOnly'] == true
            ? null
            : widget.scope.founder
            ? CrmButton('新增资料', entryForm, plain: true)
            : data['canProposeEntry'] == true
            ? CrmButton(
                '提议新增条目',
                () => requestChange(data, 'ENTRY_CREATE'),
                plain: true,
              )
            : null,
      ),
      if (crmRows(data['entries']).isEmpty) crmHint('暂无补充资料'),
      for (final entry in crmRows(data['entries'])) ...[
        CrmSurface(
          Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Row(
                children: [
                  Expanded(
                    child: crmText(crmValue(entry, 'title'), 15, bold: true),
                  ),
                  if (row['status'] != 'ARCHIVED' &&
                      data['readOnly'] != true &&
                      widget.scope.founder)
                    CrmButton('编辑', () => entryForm(entry), plain: true)
                  else if (row['status'] != 'ARCHIVED' &&
                      data['readOnly'] != true &&
                      (data['editableEntryIds'] as List? ?? []).contains(
                        entry['id'],
                      ))
                    CrmButton(
                      '申请修改',
                      () => requestChange(data, 'ENTRY_UPDATE', entry),
                      plain: true,
                    ),
                ],
              ),
              SelectableText(crmValue(entry, 'content'), style: crmStyle(14)),
            ],
          ),
        ),
        crmGap,
      ],
    ],
  );

  Widget membership(CrmRow data, bool active) {
    final period = data['memberPeriod'] as CrmRow?;
    final value = data['memberValue'] as CrmRow?;
    if (period == null && value == null) {
      final legacy = data['membership'] as CrmRow?;
      if (legacy != null) {
        final memberId = crmValue(legacy, 'mallMemberId');
        return crmFields([
          if (memberId.isNotEmpty) ('会员编号', memberId),
          ('说明', '历史会员只读记录，新期请由 Web 端导入确认'),
        ]);
      }
      return crmHint('暂无会员信息');
    }
    final end =
        (value?['endsOn'] ?? value?['expiresOn'] ?? period?['endsOn'] ?? '')
            .toString();
    final expired =
        end.isNotEmpty && end.compareTo(_businessDay(DateTime.now())) < 0;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        crmFields([
          if (value?['memberNo'] != null)
            ('会员编号', crmValue(value!, 'memberNo')),
          ('有效期至', end.isEmpty ? '待补' : end),
          if (expired) ('状态', '已到期'),
          if (value != null) ...[
            if (value['total'] != null) ('权益总额（元）', crmValue(value, 'total')),
            if (value['used'] != null) ('累计已用（元）', crmValue(value, 'used')),
            if (!expired && value['balance'] != null)
              ('可用余额（元）', crmValue(value, 'balance')),
          ],
          if (!expired && period?['banquetUsed'] is bool)
            ('宴请权益', period!['banquetUsed'] == true ? '已使用' : '剩余 1 次'),
        ]),
      ],
    );
  }

  String actorFilter = '', methodFilter = '';
  DateTime? fromDay, toDay;
  Future<void> filterLogs(List<CrmRow> rows) async {
    var actor = actorFilter,
        method = methodFilter,
        start = fromDay,
        end = toDay;
    final actors = {
      for (final r in rows)
        if (crmValue(r, 'actorId').isNotEmpty)
          crmValue(r, 'actorId'): _actor(r),
    };
    final apply = await paperSheet<bool>(
      context,
      '筛选跟进记录',
      (c) => StatefulBuilder(
        builder: (c, update) => Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            if (actors.isNotEmpty) ...[
              const PaperLabel('跟进人'),
              Wrap(
                spacing: 6,
                children: [
                  for (final e in {'': '全部', ...actors}.entries)
                    PaperChip(
                      e.value,
                      actor == e.key,
                      () => update(() => actor = e.key),
                    ),
                ],
              ),
            ],
            const PaperLabel('沟通方式'),
            Wrap(
              spacing: 6,
              children: [
                for (final e in {
                  '': '不限',
                  ..._FollowupFormState.methods,
                }.entries)
                  PaperChip(
                    e.value,
                    method == e.key,
                    () => update(() => method = e.key),
                  ),
              ],
            ),
            const PaperLabel('提交日期（上海时间）'),
            PaperDateRange(
              start: start,
              end: end,
              pick: (ctx, day, label) => showPremiumDatePicker(
                ctx,
                initial: day,
                firstDate: DateTime(1900),
                lastDate: DateTime(2100, 12, 31),
                title: label,
              ),
              changed: (a, b) => update(() {
                start = a;
                end = b;
              }),
            ),
            crmGap,
            crmActions(
              PaperButton(
                '重置',
                () => update(() {
                  actor = method = '';
                  start = end = null;
                }),
                action: PaperAction.secondary,
              ),
              PaperButton(
                '应用筛选',
                PaperDateRange.valid(start, end)
                    ? () => Navigator.pop(c, true)
                    : null,
              ),
            ),
          ],
        ),
      ),
    );
    if (mounted && apply == true) {
      setState(() {
        actorFilter = actor;
        methodFilter = method;
        fromDay = start;
        toDay = end;
      });
    }
  }

  Widget followups(CrmRow data, bool active) {
    final all = crmRows(data['progress']);
    final filtered = all.where((r) {
      final day = _businessDay(r['createdAt']);
      return (actorFilter.isEmpty || r['actorId'] == actorFilter) &&
          (methodFilter.isEmpty || r['followUpType'] == methodFilter) &&
          (fromDay == null ||
              day.compareTo(fromDay!.toIso8601String().split('T').first) >=
                  0) &&
          (toDay == null ||
              day.compareTo(toDay!.toIso8601String().split('T').first) <= 0);
    }).toList();
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        if (crmRows(data['pendingProgress']).isNotEmpty) crmSection('待审与近期驳回'),
        for (final p in crmRows(data['pendingProgress']))
          _tile(
            '${p['status'] == 'REJECTED' ? '已驳回' : '待审核'} · ${p['stage']}',
            '${_actor(p)} · ${_crmTime(p['createdAt'])}\n${p['status'] == 'REJECTED' ? '驳回原因：${p['rejectReason']}' : '审核人：${p['reviewerName'] ?? '待分配'}'}',
            () async {
              await context.push(
                '/me/reviews/${Uri.encodeComponent(crmValue(p, 'reviewId'))}',
              );
              if (mounted) refresh();
            },
          ),
        crmSection(
          '已通过 · ${filtered.length} 条',
          action: CrmButton('筛选记录', () => filterLogs(all), plain: true),
        ),
        if (filtered.isEmpty) crmHint(all.isEmpty ? '暂无跟进记录' : '没有符合条件的记录'),
        PaperTimeline([for (final stage in filtered) _summary(stage)]),
      ],
    );
  }

  Widget _summary(CrmRow stage) {
    final files = crmRows(stage['attachments']);
    final count = files.length;
    final method = _FollowupFormState.methods[stage['followUpType']];
    final meta = [
      _actor(stage),
      ?method,
      _crmTime(stage['createdAt']),
    ].join(' · ');
    void openDetail() => widget.scope.open<void>(
      context,
      _FollowupDetail(
        stage,
        _shown(widget.data['customer'] as CrmRow, 'name', '已分享客户资料'),
        refresh,
        widget.scope,
      ),
    );
    return Container(
      decoration: BoxDecoration(
        color: Colors.white,
        borderRadius: BorderRadius.circular(14),
        border: Border.all(color: PaperTokens.edge),
      ),
      clipBehavior: Clip.antiAlias,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Material(
            color: Colors.transparent,
            child: InkWell(
              onTap: openDetail,
              child: Padding(
                padding: const EdgeInsets.fromLTRB(14, 14, 14, 12),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  spacing: 6,
                  children: [
                    Text(
                      crmValue(stage, 'stage'),
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: PaperTokens.text(16, true),
                    ),
                    Text(
                      meta,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: PaperTokens.text(13, false, PaperTokens.muted),
                    ),
                    if (crmValue(stage, 'note').isNotEmpty)
                      Text(
                        crmValue(stage, 'note'),
                        maxLines: 2,
                        overflow: TextOverflow.ellipsis,
                        style: PaperTokens.text(14),
                      ),
                    Row(
                      children: [
                        Expanded(
                          child: Text(
                            count == 0 ? '' : '附件 $count 份',
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: PaperTokens.text(
                              13,
                              false,
                              PaperTokens.muted,
                            ),
                          ),
                        ),
                        Text('查看详情', style: PaperTokens.text(13, true)),
                        const PaperIcon(PaperGlyph.arrow, size: 16),
                      ],
                    ),
                  ],
                ),
              ),
            ),
          ),
          if (files.isNotEmpty) ...[
            const Divider(height: 1, color: PaperTokens.edge),
            Padding(
              padding: const EdgeInsets.fromLTRB(12, 10, 12, 12),
              child: _FollowupAttachmentSection(
                files: files,
                scope: widget.scope,
                onUnavailable: () {
                  refresh();
                },
              ),
            ),
          ],
        ],
      ),
    );
  }

  bool archiving = false;
  Future<void> archiveCustomer(CrmRow profile) async {
    if (archiving ||
        !widget.scope.founder ||
        profile['createdBy'] != widget.scope.actorId) {
      return;
    }
    if (!await _confirmClose(context, '确认归档客户？', '归档后停止跟进，保留历史资料。', '确认归档') ||
        !mounted) {
      return;
    }
    setState(() => archiving = true);
    try {
      // PUT replaces core fields. Carry them over; omit contacts and extensions
      // so their current IDs and grants are preserved. Never send owner IDs.
      await widget.scope.api.updateCustomer(id, {
        'version': profile['version'],
        'status': 'ARCHIVED',
      });
      if (mounted) {
        widget.profileChanged();
        widget.back();
      }
    } catch (e) {
      if (mounted) {
        paperNotice(context, _error(e));
        await refreshDetail();
      }
    } finally {
      if (mounted) setState(() => archiving = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final data = widget.data;
    final profile = data['customer'] as CrmRow;
    final active = profile['status'] != 'ARCHIVED' && data['readOnly'] != true;
    final name = _shown(profile, 'name', '已分享客户资料');
    final org = profile['kind'] == 'ENTERPRISE';
    final member =
        data['memberPeriod'] != null ||
        data['memberValue'] != null ||
        data['membership'] != null ||
        crmRows(data['benefits']).isNotEmpty;
    final canWrite =
        active &&
        (data['canAppendProgress'] == true ||
            widget.scope.founder && data['canAppendProgress'] == null);
    return CrmFrame(
      title: '客户详情',
      subtitle: '',
      back: widget.back,
      backLabel: '返回客户目录',
      scroll: scroll,
      onRefresh: refreshDetail,
      header: Column(
        children: [
          Row(
            spacing: 14,
            children: [
              PaperAvatar(
                name,
                size: 58,
                organization: org,
                tint: org ? PaperTokens.mint : PaperTokens.lemon,
              ),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      name,
                      style: PaperTokens.text(20, true),
                      maxLines: 2,
                      overflow: TextOverflow.ellipsis,
                    ),
                    crmSmall(
                      !profile.containsKey('kind')
                          ? '仅显示已分享的内容'
                          : org
                          ? '企业客户'
                          : '个人客户',
                    ),
                  ],
                ),
              ),
            ],
          ),
          if (!active) ...[crmGap, crmHint('客户已归档，可查看资料和历史记录。')],
          const SizedBox(height: 8),
          PaperTabs(const ['客户资料', '跟进记录', '关联任务'], tab, (next) {
            if (scroll.hasClients) scroll.jumpTo(0);
            setState(() => tab = next);
          }, size: 14),
          const Divider(height: 1, color: CrmTone.line),
        ],
      ),
      dock: active
          ? Row(
              spacing: 10,
              children: [
                Expanded(
                  child: CrmButton(
                    widget.scope.founder ? '分享授权' : '我的申请',
                    widget.scope.founder ? () => share(data) : requests,
                  ),
                ),
                if (canWrite)
                  Expanded(child: CrmButton('写跟进', progress, primary: true)),
              ],
            )
          : null,
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          crmGap,
          if (tab == 0) ...[
            archive(
              profile,
              data,
              member: member
                  ? PaperFold('会员权益', membership(data, active), open: true)
                  : null,
            ),
            if (active &&
                widget.scope.founder &&
                profile['createdBy'] == widget.scope.actorId)
              PaperButton(
                '归档客户',
                archiving ? null : () => archiveCustomer(profile),
                action: PaperAction.danger,
              ),
          ] else if (tab == 1)
            followups(data, active)
          else ...[
            crmHint('关联任务仅供查看'),
            crmGap,
            _Paged(
              query: data,
              load: (cursor) => widget.scope.api.linkedTasks(id, cursor),
              empty: '暂无可查看的关联任务',
              row: (r) => Padding(
                padding: const EdgeInsets.only(bottom: 10),
                child: CrmSurface(
                  Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      crmText(_shown(r, 'title', '关联任务'), 16, bold: true),
                      crmGap,
                      crmFields([
                        (
                          '参与人',
                          (r['participants'] as List? ?? const [])
                              .whereType<Map>()
                              .map((p) => p['name'])
                              .join('、'),
                        ),
                        ('截止日期', _businessDay(r['deadline'])),
                        (
                          '完成情况',
                          taskCompletionLabel(Map<String, dynamic>.from(r)),
                        ),
                      ]),
                      CrmButton(
                        '查看详情',
                        () => widget.scope.open(
                          context,
                          DetailPage(
                            'tasks',
                            crmValue(r, 'id'),
                            customerId: id,
                            readOnly: true,
                          ),
                        ),
                      ),
                    ],
                  ),
                ),
              ),
            ),
          ],
        ],
      ),
    );
  }
}

class _OwnerRoster extends StatefulWidget {
  const _OwnerRoster(this.owners);
  final List<CrmRow> owners;

  @override
  State<_OwnerRoster> createState() => _OwnerRosterState();
}

class _OwnerRosterState extends State<_OwnerRoster> {
  bool expanded = false;
  static const _collapsedCount = 4;

  @override
  Widget build(BuildContext context) {
    final owners = widget.owners;
    final hidden = owners.length > _collapsedCount;
    final shown = expanded || !hidden
        ? owners
        : owners.take(_collapsedCount).toList();
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        for (final (i, owner) in shown.indexed) ...[
          if (i > 0) const Divider(height: 1, color: PaperTokens.edge),
          Padding(
            padding: const EdgeInsets.symmetric(vertical: 7),
            child: Row(
              spacing: 10,
              children: [
                PaperAvatar(
                  _shown(owner, 'name', '员工'),
                  size: 34,
                  tint: PaperTokens.lemon,
                ),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        _shown(owner, 'name', '未知员工'),
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: PaperTokens.text(14, true),
                      ),
                      if (crmValue(owner, 'positionLabel').isNotEmpty)
                        Text(
                          crmValue(owner, 'positionLabel'),
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          style: PaperTokens.text(12, false, PaperTokens.muted),
                        ),
                    ],
                  ),
                ),
              ],
            ),
          ),
        ],
        if (hidden)
          Padding(
            padding: const EdgeInsets.only(top: 4),
            child: CrmButton(
              expanded ? '收起' : '展开全部 ${owners.length} 人',
              () => setState(() => expanded = !expanded),
              plain: true,
              height: 40,
              size: 13,
            ),
          ),
      ],
    );
  }
}

class _FollowupDetail extends StatelessWidget {
  const _FollowupDetail(this.stage, this.customer, this.refresh, this.scope);
  final CrmRow stage;
  final String customer;
  final VoidCallback refresh;
  final _Scope scope;
  @override
  Widget build(BuildContext context) {
    final files = crmRows(stage['attachments']);
    final details = stage['details'] as Map? ?? const {};
    final other = details['followUpOther']?.toString().trim() ?? '';
    final note = crmValue(stage, 'note').trim();
    final method = _FollowupFormState.methods[stage['followUpType']] ?? '其他';
    return CrmFrame(
      title: '跟进详情',
      subtitle: customer,
      back: () => Navigator.pop(context),
      backLabel: '返回跟进记录',
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        spacing: 16,
        children: [
          PaperCard(
            note: true,
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              spacing: 6,
              children: [
                Text(
                  crmValue(stage, 'stage'),
                  style: PaperTokens.text(19, true),
                ),
                Text(
                  _crmTime(stage['createdAt']),
                  style: PaperTokens.text(13, false, PaperTokens.muted),
                ),
              ],
            ),
          ),
          PaperCard(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              spacing: 8,
              children: [
                Text('跟进人：${_actor(stage)}', style: PaperTokens.text(14)),
                if (stage['approvedByName'] != null)
                  Text(
                    '审核人：${stage['approvedByName']}',
                    style: PaperTokens.text(14),
                  ),
                if (stage['followUpType'] != null)
                  Text(
                    method == '其他' && other.isNotEmpty
                        ? '沟通方式：其他（$other）'
                        : '沟通方式：$method',
                    style: PaperTokens.text(14),
                  ),
                if (DateTime.tryParse('${stage['nextFollowUpAt']}')
                    case final next?)
                  Text(
                    '下次跟进：${_followupTime(_shanghaiWall(next))}',
                    style: PaperTokens.text(14),
                  ),
              ],
            ),
          ),
          for (final entry in {
            '跟进内容': note,
            '客户反馈': details['feedback'],
            '合作结果': details['outcome'],
            '下一步计划': details['nextPlan'],
          }.entries)
            if ((entry.value ?? '').toString().trim().isNotEmpty)
              PaperCard(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    PaperLabel(entry.key),
                    SelectableText(
                      entry.value.toString(),
                      style: PaperTokens.text(15),
                    ),
                  ],
                ),
              ),
          if (files.isNotEmpty)
            Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                PaperLabel('附件 · ${files.length} 份'),
                const SizedBox(height: 8),
                _FollowupAttachmentSection(
                  files: files,
                  scope: scope,
                  onUnavailable: refresh,
                ),
              ],
            ),
        ],
      ),
    );
  }
}

class _CustomerRequests extends StatefulWidget {
  const _CustomerRequests(this.scope);
  final _Scope scope;
  @override
  State<_CustomerRequests> createState() => _CustomerRequestsState();
}

class _CustomerRequestsState extends State<_CustomerRequests> {
  late Future<List<CrmRow>> rows = load();
  final withdrawKeys = <String, String>{};
  bool busy = false;
  Future<List<CrmRow>> load() => widget.scope.api.myCustomerRequests();
  void refresh() => setState(() => rows = load());
  Future<void> refreshRequests() async {
    refresh();
    await rows.then<void>((_) {}, onError: (Object _) {});
  }

  Future<void> withdraw(String id) async {
    if (busy) return;
    setState(() => busy = true);
    try {
      await widget.scope.api.withdrawCustomerRequest(
        id,
        withdrawKeys.putIfAbsent(id, newCalendarCommandKey),
      );
      withdrawKeys.remove(id);
      if (mounted) refresh();
    } catch (e) {
      if (mounted) showAppNotice(context, _error(e), NoticeTone.warning);
    } finally {
      if (mounted) setState(() => busy = false);
    }
  }

  @override
  Widget build(BuildContext context) => CrmFrame(
    title: '我的申请',
    subtitle: '客户申请',
    back: () => Navigator.pop(context),
    onRefresh: refreshRequests,
    body: FutureBuilder(
      future: rows,
      builder: (context, s) {
        if (s.hasError) return _failure(s.error, refresh);
        if (!s.hasData) return const LinearProgressIndicator();
        if (s.requireData.isEmpty) return crmHint('暂无客户申请');
        return Column(
          children: [
            for (final r in s.requireData)
              ListTile(
                title: Text(customerReviewTitle(r['kind']) ?? '客户申请'),
                subtitle: Text(
                  [
                    const {
                          'PENDING': '待审',
                          'APPROVED': '已通过',
                          'REJECTED': '已驳回',
                          'SUPERSEDED': '已撤回或失效',
                        }[r['status']] ??
                        '未知',
                    if (DateTime.tryParse(crmValue(r, 'created_at'))
                        case final submittedAt?)
                      MaterialLocalizations.of(context).formatShortDate(
                        submittedAt.toLocal(),
                      ),
                    if (r['status'] == 'PENDING' &&
                        crmValue(r, 'reviewer_name').isNotEmpty)
                      '审核人 ${crmValue(r, 'reviewer_name')}',
                  ].join(' · '),
                ),
                onTap: () => context.push(
                  '/me/reviews/${Uri.encodeComponent(crmValue(r, 'id'))}',
                ),
                trailing: r['status'] == 'PENDING'
                    ? TextButton(
                        onPressed: busy
                            ? null
                            : () => withdraw(crmValue(r, 'id')),
                        child: const Text('撤回'),
                      )
                    : null,
              ),
          ],
        );
      },
    ),
  );
}
