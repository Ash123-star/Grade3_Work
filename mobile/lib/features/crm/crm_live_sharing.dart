part of 'crm_live_workspace.dart';

const _shareFields = {
  'name': '客户名称',
  'kind': '客户类型',
  'phone': '联系电话',
  'email': '联系邮箱',
  'externalId': '商城外部编号',
  'note': '备注',
  'status': '客户状态',
  'ownerName': '我方跟进负责人',
  'ownerId': '负责人关联信息',
  'contacts': '企业联系人',
  'gender': '性别',
  'birthDate': '生日',
  'wechat': '微信号',
  'address': '地址',
  'creditCode': '信用代码',
  'industry': '行业',
  'companyScale': '企业规模',
  'website': '网站',
  'companyProfile': '企业简介',
  'source': '来源',
  'occupation': '职业',
  'employer': '单位',
  'jobTitle': '职务',
  'preferences': '偏好与注意事项',
  'cooperation': '合作意向与需求',
  'lifecycleStage': '生命周期',
  'tags': '标签',
  'lastFollowUpAt': '最近跟进时间',
};

const _shareCollections = {
  'collection:followup': '允许跟进',
  'collection:tasks': '关联任务（只读）',
  'collection:entries': '全部补充资料',
  'collection:progress': '全部跟进记录',
  'collection:memberSummary': '会员金额摘要',
  'collection:memberHistory': '会员流水明细',
};

DateTime _shanghaiWall(DateTime instant) =>
    instant.toUtc().add(const Duration(hours: 8));
String _shanghaiInstant(DateTime wall) => DateTime.utc(
  wall.year,
  wall.month,
  wall.day,
  wall.hour,
  wall.minute,
).subtract(const Duration(hours: 8)).toIso8601String();

Future<DateTime?> _pickShareTime(
  BuildContext context,
  String label,
  DateTime? wall,
) {
  final d = wall ?? _shanghaiWall(DateTime.now());
  return showPremiumDateTimePicker(
    context,
    title: '$label（上海时间）',
    initial: DateTime(d.year, d.month, d.day, d.hour, d.minute),
    firstDate: DateTime(2000),
    lastDate: DateTime(2100),
  );
}

String _actor(CrmRow row) => [
  _shown(row, 'actorName', '未知员工'),
  row['actorPosition'],
].whereType<String>().join(' · ');

String _crmTime(Object? value) {
  final time = DateTime.tryParse('$value');
  return time == null ? '未填写' : _followupTime(_shanghaiWall(time));
}

const _basicFields = [
  'field:name',
  'field:kind',
  'field:status',
  'field:gender',
  'field:birthDate',
  'field:occupation',
  'field:employer',
  'field:jobTitle',
  'field:industry',
  'field:companyScale',
  'field:creditCode',
  'field:website',
  'field:companyProfile',
];
const _linkFields = [
  'field:phone',
  'field:email',
  'field:wechat',
  'field:address',
];
List<PaperNode> _fieldTree(Map<String, String> options) {
  final groups = {
    '基础身份信息': _basicFields,
    '联系方式与地址': _linkFields,
    '商业属性与备注': [
      'field:source',
      'field:lifecycleStage',
      'field:tags',
      'field:externalId',
      'field:note',
      'field:preferences',
      'field:cooperation',
    ],
    '对接员工': ['field:ownerName', 'field:ownerId', 'field:lastFollowUpAt'],
    '企业联系人': [
      'field:contacts',
      ...options.keys.where((k) => k.startsWith('contact:')),
    ],
    '补充资料': [
      'collection:entries',
      ...options.keys.where((k) => k.startsWith('entry:')),
    ],
    '会员权益': ['collection:memberSummary', 'collection:memberHistory'],
    '跟进历史': [
      'collection:progress',
      ...options.keys.where((k) => k.startsWith('progress:')),
    ],
    '跟进与任务': ['collection:followup', 'collection:tasks'],
  };
  return [
    for (final g in groups.entries)
      if (g.value.any(options.containsKey))
        PaperNode(
          'group:${g.key}',
          g.key,
          children: [
            for (final k in g.value)
              if (options.containsKey(k))
                PaperNode(
                  k,
                  options[k]!,
                  note: switch (k) {
                    'collection:followup' => '成为对接人，可提交跟进记录',
                    'collection:progress' ||
                    'collection:entries' ||
                    'field:contacts' => '含后续新增条目',
                    _ => '',
                  },
                ),
          ],
        ),
  ];
}

class _SharePage extends StatefulWidget {
  const _SharePage(this.scope, this.customerId, this.detail);
  final _Scope scope;
  final String customerId;
  final CrmRow detail;
  @override
  State<_SharePage> createState() => _SharePageState();
}

class _SharePageState extends State<_SharePage> {
  final selected = <String>{}, people = <String, CrmRow>{};
  final search = TextEditingController();
  final recipients = <String>{};
  final opened = <String>{'company'}, scroll = ScrollController();
  int step = 0, preset = 3;
  final expandedDepartments = <String>{}, expandedTeams = <String>{};
  List<CrmRow> grants = [], windows = [], rows = [];
  DateTime starts = _shanghaiWall(DateTime.now());
  DateTime? ends;
  final reason = TextEditingController();
  final keys = <String, String>{};
  late CrmRow detail = widget.detail;
  bool loading = true, busy = false, review = false, blocked = false;
  Timer? debounce;
  String? error;
  int version = 0;
  List<CrmRow> all = [];
  bool loaded = false;
  Set<String> existing(String id) => grants
      .where((g) => g['recipientId'] == id)
      .map((g) => crmValue(g, 'resource'))
      .toSet();

  @override
  void initState() {
    super.initState();
    load();
  }

  @override
  void dispose() {
    debounce?.cancel();
    scroll.dispose();
    search.dispose();
    reason.dispose();
    super.dispose();
  }

  Future<void> load() async {
    setState(() {
      loading = true;
      loaded = false;
      error = null;
    });
    try {
      final current = await widget.scope.api.customer(widget.customerId);
      final permissions = await widget.scope.api.grants(widget.customerId);
      final shares = await widget.scope.api.shareWindows(widget.customerId);
      final staff = await widget.scope.api.allPeople();
      if (!mounted) return;
      detail = current;
      grants = permissions;
      windows = shares;
      blocked = false;
      version = (current['customer']['version'] as num).toInt();
      loaded = true;
      selected.removeWhere((resource) => !resources.containsKey(resource));
      for (final g in grants) {
        final id = crmValue(g, 'recipientId');
        people[id] = {
          'id': id,
          'name': g['recipientName'] ?? '已分享成员',
          'status': g['recipientStatus'],
        };
      }
      review = false;
      all = staff
          .where((r) => r['status'] == 'ACTIVE' && r['role'] != 'FOUNDER')
          .toList();
      for (final r in all) {
        people[crmValue(r, 'id')] = r;
      }
      recipients.retainAll(all.map((r) => crmValue(r, 'id')));
      findPeople();
    } catch (e) {
      if (mounted) {
        error = _error(e);
        blocked =
            e is ApiFailure &&
            [
              FailureKind.forbidden,
              FailureKind.notFound,
              FailureKind.unauthorized,
            ].contains(e.kind);
        if (blocked) {
          selected.clear();
          recipients.clear();
          rows = [];
          grants = [];
          windows = [];
          reason.clear();
          people.clear();
        }
      }
    } finally {
      if (mounted) setState(() => loading = false);
    }
  }

  void findPeople() {
    debounce?.cancel();
    if (mounted) {
      setState(
        () => rows = _staffMatches(
          all,
          search.text,
          expandedDepartments,
          expandedTeams,
        ),
      );
    }
  }

  Map<String, String> get resources => {
    ..._shareCollections,

    for (final f in _shareFields.entries)
      if ((detail['customer'] as CrmRow).containsKey(f.key))
        'field:${f.key}': f.value,
    for (final c in crmRows(detail['customer']['contacts']))
      if (c['id'] != null) 'contact:${c['id']}': '联系人 · ${c['name']}',
    for (final e in crmRows(detail['entries']))
      'entry:${e['id']}': '资料 · ${e['title']}',
    for (final p in crmRows(detail['progress']))
      'progress:${p['id']}':
          '跟进 · ${p['stage']} · ${_businessDay(p['createdAt'])}',
  };

  Future<void> close() async {
    if (busy) return;
    if (step > 0) {
      go(step - 1);
      return;
    }
    final dirty =
        selected.isNotEmpty ||
        recipients.isNotEmpty ||
        reason.text.trim().isNotEmpty;
    if (dirty &&
        !await _confirmClose(context, '放弃本次选择？', '已保存的分享不会受到影响。', '放弃选择')) {
      return;
    }
    if (mounted) Navigator.of(context).pop();
  }

  Future<void> save() async {
    if (busy ||
        review ||
        loading ||
        !loaded ||
        recipients.isEmpty ||
        selected.isEmpty ||
        reason.text.trim().isEmpty) {
      return;
    }
    if (ends != null &&
        _shanghaiInstant(ends!).compareTo(_shanghaiInstant(starts)) <= 0) {
      setState(() => error = '结束时间必须晚于开始时间');
      return;
    }
    setState(() {
      busy = true;
      error = null;
    });
    final targets = recipients.toList();
    var completed = 0;
    try {
      for (final user in targets) {
        final body = {
          'recipientId': user,
          'version': version,
          'resources': selected.toList()..sort(),
          'reason': reason.text.trim(),
          'startsAt': _shanghaiInstant(starts),
          'endsAt': ends == null ? null : _shanghaiInstant(ends!),
        };
        final result = await widget.scope.api.share(
          widget.customerId,
          body,
          keys.putIfAbsent(jsonEncode(body), newCalendarCommandKey),
        );
        if (!mounted) return;
        version = (result['version'] as num).toInt();
        completed++;
        recipients.remove(user);
      }
      if (mounted) Navigator.of(context).pop(true);
    } catch (e) {
      if (!mounted) return;
      setState(() {
        error =
            '${completed > 0 ? '已保存$completed位同事，剩余尚未完成。' : ''}${_error(e)}';
        review = e is ApiFailure && e.statusCode == 409;
        blocked =
            e is ApiFailure &&
            [
              FailureKind.forbidden,
              FailureKind.notFound,
              FailureKind.unauthorized,
            ].contains(e.kind);
        if (blocked) {
          selected.clear();
          recipients.clear();
          rows = [];
          grants = [];
          windows = [];
          reason.clear();
          people.clear();
        }
      });
    } finally {
      if (mounted) setState(() => busy = false);
    }
  }

  Future<void> pickTime(bool start) async {
    final value = await _pickShareTime(
      context,
      start ? '开始时间' : '结束时间',
      start ? starts : ends,
    );
    if (mounted && value != null) {
      setState(() => start ? starts = value : ends = value);
    }
  }

  void go(int next) {
    FocusScope.of(context).unfocus();
    if (scroll.hasClients) scroll.jumpTo(0);
    setState(() {
      step = next;
      error = null;
    });
  }

  List<PaperNode> staffNodes() {
    final teams = <String, Map<String, List<PaperNode>>>{};
    final titles = <String, String>{};
    for (final r in rows) {
      final org = PersonOrganization(_organizationPerson(r));
      titles[org.departmentKey] = org.department;
      titles[org.branchKey] = org.team;
      (teams
              .putIfAbsent(org.departmentKey, () => {})
              .putIfAbsent(org.branchKey, () => []))
          .add(
            PaperNode(
              crmValue(r, 'id'),
              crmValue(r, 'name'),
              note: _position(r),
            ),
          );
    }
    return [
      if (teams.isNotEmpty)
        PaperNode(
          'company',
          '全公司',
          children: [
            for (final dep in teams.entries)
              PaperNode(
                dep.key,
                titles[dep.key]!,
                children: [
                  for (final team in dep.value.entries)
                    PaperNode(
                      team.key,
                      titles[team.key]!,
                      children: team.value,
                    ),
                ],
              ),
          ],
        ),
    ];
  }

  void usePreset(int i) => setState(() {
    preset = i;
    if (i == 3) return;
    selected
      ..clear()
      ..addAll(
        [
          ..._basicFields,
          if (i > 0) ..._linkFields,
          if (i == 2) ...['collection:progress', 'collection:followup'],
        ].where(resources.containsKey),
      );
  });
  Future<void> revoke(CrmRow window) async {
    var why = '';
    final accepted = await paperSheet<bool>(
      context,
      '收回授权',
      (c) => StatefulBuilder(
        builder: (c, refresh) => Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            crmSmall('仅收回${window['recipientName']}的这次授权，不影响其他有效授权。'),
            TextField(
              maxLength: 500,
              decoration: const PaperInput(labelText: '收回原因 *'),
              onChanged: (v) => refresh(() => why = v.trim()),
            ),
            PaperButton(
              '确认收回',
              why.isEmpty ? null : () => Navigator.pop(c, true),
              action: PaperAction.danger,
            ),
          ],
        ),
      ),
    );
    if (!mounted || accepted != true || busy) return;
    setState(() => busy = true);
    try {
      final body = {'version': version, 'reason': why};
      final id = crmValue(window, 'id');
      await widget.scope.api.revokeShare(
        widget.customerId,
        id,
        body,
        keys.putIfAbsent(
          'revoke:$id:${jsonEncode(body)}',
          newCalendarCommandKey,
        ),
      );
      if (mounted) {
        showAppNotice(context, '已收回本次授权', NoticeTone.success);
        await load();
      }
    } catch (e) {
      if (mounted) {
        setState(() {
          error = _error(e);
          review = true;
        });
      }
    } finally {
      if (mounted) setState(() => busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final nodes = step == 0 ? staffNodes() : _fieldTree(resources);
    final choices = step == 0 ? recipients : selected;
    final title = ['选择成员', '设置权限', '核对授权'][step];
    final ready =
        loaded &&
        !busy &&
        !loading &&
        !review &&
        !blocked &&
        recipients.isNotEmpty &&
        (step == 0 ||
            selected.isNotEmpty &&
                reason.text.trim().isNotEmpty &&
                (ends == null || ends!.isAfter(starts)));
    final groups = [
      for (final n in nodes) ...[
        n.id,
        for (final child in n.children)
          if (child.children.isNotEmpty) ...[
            child.id,
            for (final team in child.children)
              if (team.children.isNotEmpty) team.id,
          ],
      ],
    ];
    final anyOpen = groups.any(opened.contains);
    return PopScope(
      canPop: false,
      onPopInvokedWithResult: (popped, _) {
        if (!popped) close();
      },
      child: CrmFrame(
        title: '分享授权',
        subtitle: '',
        scroll: scroll,
        back: close,
        dock: Row(
          spacing: 8,
          children: [
            Expanded(
              child: PaperTap(
                onTap: () => paperSheet<void>(
                  context,
                  '已选内容',
                  (c) => Column(
                    children: [
                      for (final id in recipients)
                        crmText(crmValue(people[id] ?? {}, 'name'), 15),
                      if (step > 0)
                        for (final k in selected)
                          crmSmall(resources[k] ?? '条目已失效'),
                    ],
                  ),
                ),
                child: Center(
                  child: crmText(
                    step == 0
                        ? '已选 ${recipients.length} 人'
                        : '${recipients.length} 人 · ${selected.length} 项',
                    13,
                  ),
                ),
              ),
            ),
            Expanded(
              flex: 2,
              child: PaperButton(
                step == 0
                    ? '下一步'
                    : step == 1
                    ? '核对授权'
                    : '分享给${recipients.length}位同事',
                ready
                    ? () {
                        if (step == 2) {
                          save();
                        } else {
                          go(step + 1);
                        }
                      }
                    : null,
                busy: busy,
              ),
            ),
          ],
        ),
        body: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            if (loading) const PaperFeedback(PaperState.loading, '正在读取权限'),
            if (error != null)
              PaperFeedback(
                PaperState.error,
                error!,
                action: review
                    ? '核对最新权限'
                    : !loaded
                    ? '重新加载'
                    : null,
                onTap: load,
              ),
            if (!loading && loaded && !blocked) ...[
              PaperItem(
                _shown(detail['customer'], 'name'),
                title,
                null,
                leading: PaperAvatar(_shown(detail['customer'], 'name')),
              ),
              PaperProgress((step + 1) / 3),
              crmGap,
              Wrap(
                spacing: 10,
                runSpacing: 6,
                children: [
                  for (final (i, label) in ['选择成员', '设置权限', '核对授权'].indexed)
                    PaperBrush(
                      '${i + 1} $label',
                      selected: step == i,
                      size: 13,
                    ),
                ],
              ),
              crmGap,
              if (step == 0) ...[
                PaperField(
                  '',
                  search,
                  search: true,
                  hint: '搜索姓名、部门或岗位',
                  enabled: !busy,
                  onChanged: (_) {
                    debounce?.cancel();
                    debounce = Timer(const Duration(milliseconds: 150), () {
                      if (!mounted) return;
                      expandedDepartments.clear();
                      expandedTeams.clear();
                      findPeople();
                      opened.addAll({
                        'company',
                        ...expandedDepartments,
                        ...expandedTeams,
                      });
                    });
                  },
                ),
                if (rows.isEmpty) crmHint('没有匹配的同事'),
                if (search.text.trim().isNotEmpty)
                  crmSmall('仅勾选搜索结果，其他已选成员保留。'),
              ],
              if (step == 1) ...[
                PaperOptions(
                  const ['基础查看', '客户联络', '客户跟进', '自定义'],
                  preset,
                  busy ? null : usePreset,
                  hints: const [
                    '仅含基础身份信息',
                    '基础信息和联系方式',
                    '含联络信息、全部跟进历史和跟进权，不含任务',
                    '逐项勾选资料或操作权限',
                  ],
                ),
                crmGap,
              ],
              if (step < 2) ...[
                Row(
                  children: [
                    Expanded(
                      child: PaperLabel(
                        step == 0 ? '分享成员' : '可见字段与操作',
                        requiredField: true,
                      ),
                    ),
                    CrmButton(
                      anyOpen ? '全部收起' : '全部展开',
                      () => setState(() {
                        if (anyOpen) {
                          opened.removeAll(groups);
                        } else {
                          opened.addAll(groups);
                        }
                      }),
                      plain: true,
                    ),
                  ],
                ),
                PaperTree(
                  nodes,
                  choices,
                  opened,
                  update: busy
                      ? null
                      : (v) => setState(() {
                          choices
                            ..clear()
                            ..addAll(v);
                          if (step == 1) preset = 3;
                        }),
                  toggle: (k) => setState(() {
                    if (!opened.remove(k)) opened.add(k);
                  }),
                ),
                crmGap,
              ],
              if (step == 0) ...[
                crmSection('已有授权'),
                if (grants.isEmpty && windows.isEmpty) crmHint('还没有分享给同事'),
                for (final user
                    in grants.map((g) => crmValue(g, 'recipientId')).toSet())
                  PaperFold(
                    crmValue(people[user] ?? {}, 'name'),
                    crmSmall(
                      '历史授权：${existing(user).map((r) => resources[r] ?? '历史条目').join('、')}',
                    ),
                  ),
                for (final w in windows)
                  PaperFold(
                    crmValue(w, 'recipientName'),
                    Column(
                      children: [
                        crmSmall(
                          (w['resources'] as List)
                              .map((k) => resources[k] ?? '历史条目')
                              .join('、'),
                        ),
                        crmSmall(
                          '${_followupTime(_shanghaiWall(DateTime.parse(w['startsAt'])))} 至 ${w['endsAt'] == null ? '长期' : _followupTime(_shanghaiWall(DateTime.parse(w['endsAt'])))}',
                        ),
                        if (w['revokedAt'] == null)
                          PaperButton(
                            '收回授权',
                            busy || review ? null : () => revoke(w),
                            action: PaperAction.danger,
                          )
                        else
                          crmSmall('已收回'),
                      ],
                    ),
                  ),
              ],
              if (step == 1) ...[
                crmSection('授权期限（上海时间）'),
                CrmButton(
                  '开始：${_followupTime(starts)}',
                  busy ? null : () => pickTime(true),
                ),
                CrmButton(
                  ends == null ? '结束：长期有效' : '结束：${_followupTime(ends!)}',
                  busy ? null : () => pickTime(false),
                ),
                if (ends != null)
                  CrmButton(
                    '改为长期',
                    () => setState(() => ends = null),
                    plain: true,
                  ),
                crmGap,
                TextField(
                  controller: reason,
                  enabled: !busy,
                  maxLength: 500,
                  onChanged: (_) => setState(() {}),
                  decoration: const PaperInput(
                    labelText: '共享原因',
                    suffixText: '*',
                  ),
                ),
                if (ends != null && !ends!.isAfter(starts))
                  crmHint('结束时间必须晚于开始时间', error: true),
              ],
              if (step == 2) ...[
                crmFields([
                  (
                    '分享给',
                    recipients.map((id) => people[id]?['name']).join('、'),
                  ),
                  ('授权范围', selected.map((k) => resources[k]).join('、')),
                  ('开始', _followupTime(starts)),
                  ('结束', ends == null ? '长期' : _followupTime(ends!)),
                  ('共享原因', reason.text.trim()),
                ]),
                if (selected.contains('collection:followup'))
                  crmHint('所选成员将成为对接人，可提交跟进记录。'),
                if (recipients.isEmpty || selected.isEmpty)
                  crmHint('请返回重新选择成员和权限。'),
              ],
            ],
          ],
        ),
      ),
    );
  }
}

class _FollowupUpload {
  _FollowupUpload(this.file);
  final SelectedAttachment file;
  UploadedAttachment? saved;
  bool sending = false;
  double? progress;
  String? error;
  CancelToken? token;
}

Widget followupFileView(CrmRow file, {required VoidCallback onUnavailable}) =>
    _FollowupFileView(file, onUnavailable: onUnavailable);

class _FollowupFileView extends ConsumerStatefulWidget {
  const _FollowupFileView(this.file, {required this.onUnavailable});
  final CrmRow file;
  final VoidCallback onUnavailable;
  @override
  ConsumerState<_FollowupFileView> createState() => _FollowupFileViewState();
}

class _FollowupFileViewState extends ConsumerState<_FollowupFileView> {
  bool busy = false;
  String? message;
  CancelToken? token;
  final thumbnailToken = CancelToken();
  bool get image => _isFollowupImage(crmValue(widget.file, 'filename'));
  late final thumbnail = ref
      .read(repositoryProvider)
      .downloadAttachment(
        crmValue(widget.file, 'id'),
        cancelToken: thumbnailToken,
      );
  @override
  void dispose() {
    token?.cancel();
    thumbnailToken.cancel();
    super.dispose();
  }

  Future<void> download() async {
    if (busy) return;
    final epoch = ref.read(sessionEpochProvider);
    final cancellation = CancelToken();
    token = cancellation;
    setState(() {
      busy = true;
      message = null;
    });
    try {
      final file = await ref
          .read(repositoryProvider)
          .downloadAttachment(
            crmValue(widget.file, 'id'),
            cancelToken: cancellation,
          );
      if (!mounted ||
          cancellation.isCancelled ||
          epoch != ref.read(sessionEpochProvider)) {
        return;
      }
      if (image) {
        await showDialog<void>(
          context: context,
          useRootNavigator: false,
          useSafeArea: true,
          builder: (context) => Dialog.fullscreen(
            child: Scaffold(
              appBar: AppBar(
                leading: CloseButton(onPressed: () => Navigator.pop(context)),
                title: Text(file.name),
              ),
              body: Center(
                child: InteractiveViewer(
                  minScale: 1,
                  maxScale: 5,
                  child: Image.memory(
                    file.bytes,
                    fit: BoxFit.contain,
                    errorBuilder: (_, _, _) => const Text('无法预览此图片'),
                  ),
                ),
              ),
            ),
          ),
        );
        return;
      }
      final saved = await ref.read(attachmentSaverProvider)(
        file.name,
        file.bytes,
      );
      if (mounted && epoch == ref.read(sessionEpochProvider)) {
        setState(() => message = saved == null ? '已取消保存' : '附件已保存');
      }
    } catch (e) {
      if (!mounted || cancellation.isCancelled) return;
      if (e is ApiFailure &&
          [
            FailureKind.notFound,
            FailureKind.forbidden,
            FailureKind.unauthorized,
          ].contains(e.kind)) {
        showAppNotice(context, '附件已不可访问，正在刷新。', NoticeTone.warning);
        widget.onUnavailable();
      } else {
        setState(() => message = _error(e));
      }
    } finally {
      if (mounted) setState(() => busy = false);
    }
  }

  @override
  Widget build(BuildContext context) => Column(
    crossAxisAlignment: CrossAxisAlignment.stretch,
    children: [
      Padding(
        padding: const EdgeInsets.only(top: 10),
        child: PaperAttachment(
          crmValue(widget.file, 'filename'),
          busy: busy,
          open: image ? download : null,
          download: image ? null : download,
          status: busy ? '正在读取…' : null,
          preview: image
              ? SizedBox(
                  width: 46,
                  height: 46,
                  child: FutureBuilder(
                    future: thumbnail,
                    builder: (_, snapshot) => snapshot.hasData
                        ? Image.memory(
                            snapshot.requireData.bytes,
                            fit: BoxFit.cover,
                            cacheWidth: 128,
                            errorBuilder: (_, _, _) =>
                                const Icon(Icons.image_outlined),
                          )
                        : const Icon(Icons.image_outlined),
                  ),
                )
              : null,
        ),
      ),
      if (message != null) crmHint(message!),
    ],
  );
}

bool _isFollowupImage(String name) =>
    RegExp(r'\.(png|jpe?g|webp|gif)$', caseSensitive: false).hasMatch(name);

String _followupTime(DateTime date) =>
    date.toIso8601String().replaceFirst('T', ' ').substring(0, 16);

class _FollowupForm extends ConsumerStatefulWidget {
  const _FollowupForm(this.scope, this.customer, this.draft, this.period);
  final CrmRow draft;
  final CrmRow? period;
  final _Scope scope;
  final String customer;
  @override
  ConsumerState<_FollowupForm> createState() => _FollowupFormState();
}

class _FollowupFormState extends ConsumerState<_FollowupForm> {
  static const methods = {
    'PHONE': '电话',
    'WECHAT': '微信',
    'VISIT': '拜访',

    'CALLBACK': '回访',
    'OTHER': '其他',
  };
  String method = 'WECHAT';
  final extra = {
    for (final k in ['feedback', 'outcome', 'nextPlan', 'followUpOther'])
      k: TextEditingController(),
  };
  bool meal = false;
  @override
  void initState() {
    super.initState();
    final d = widget.draft;
    if (d.isEmpty) return;
    stage.text = crmValue(d, 'stage');
    note.text = crmValue(d, 'note');
    method = crmValue(d, 'method');
    next = d['next'] as DateTime?;
    for (final e in extra.entries) {
      e.value.text = crmValue(d, e.key);
    }
  }

  Future<void> chooseMethod() async {
    final pick = await paperSheet<String>(
      context,
      '沟通方式',
      (c) => Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          for (final e in methods.entries)
            PaperButton(
              e.value,
              () => Navigator.pop(c, e.key),
              action: method == e.key
                  ? PaperAction.primary
                  : PaperAction.secondary,
            ),
        ],
      ),
    );
    if (mounted && pick != null) setState(() => method = pick);
  }

  DateTime? next;
  Future<void> chooseNext() async {
    final value = await showPremiumDateTimePicker(
      context,
      initial: next,
      firstDate: DateTime(2000),
      lastDate: DateTime(2100),
      title: '下次跟进时间',
    );
    if (value != null && mounted) setState(() => next = value);
  }

  final form = GlobalKey<FormState>();
  final stage = TextEditingController(), note = TextEditingController();
  final files = <_FollowupUpload>[];
  final keys = <String, String>{};
  bool saving = false, picking = false, denied = false;
  String? error;
  bool get uploading => files.any((f) => f.sending);
  bool get ready =>
      !saving && !picking && !denied && files.every((f) => f.saved != null);

  @override
  void dispose() {
    for (final f in files) {
      f.token?.cancel();
    }
    for (final c in extra.values) {
      c.dispose();
    }
    stage.dispose();
    note.dispose();
    super.dispose();
  }

  Future<void> close() async {
    if (saving || picking) return;
    if (stage.text.isNotEmpty ||
        note.text.isNotEmpty ||
        files.isNotEmpty ||
        meal ||
        next != null ||
        extra.values.any((v) => v.text.isNotEmpty)) {
      final result = await _leaveDraft(context, '保留这次跟进？', '放弃跟进');
      if (!mounted || result == null) return;
      widget.draft.clear();
      if (result) {
        widget.draft.addAll({
          'stage': stage.text,
          'note': note.text,
          'next': next,
          'method': method,
          for (final e in extra.entries) e.key: e.value.text,
        });
      }
    }
    if (mounted) {
      Navigator.of(context).pop();
    }
  }

  Future<void> pick({bool images = false}) async {
    setState(() {
      picking = true;
      error = null;
    });
    try {
      final customer = context.findAncestorStateOfType<_CustomerState>()!;
      final chosen = await customer.chooseAttachment(
        images ? pickImages : () => ref.read(attachmentPickerProvider)(false),
      );
      if (!mounted || chosen == null) return;
      if (files.length + chosen.length > 5) {
        setState(() => error = '一次最多添加5份附件，请减少选择后重试。');
        return;
      }
      for (final file in chosen) {
        file.validate();
      }
      final additions = [for (final file in chosen) _FollowupUpload(file)];
      setState(() => files.addAll(additions));
      for (final file in additions) {
        if (mounted) await upload(file);
      }
    } catch (e) {
      if (mounted) setState(() => error = _error(e));
    } finally {
      if (mounted) setState(() => picking = false);
    }
  }

  Future<List<SelectedAttachment>?> pickImages() async {
    final result = await FilePicker.platform.pickFiles(
      type: FileType.image,
      allowMultiple: true,
      withData: true,
    );
    if (result == null) return null;
    return [
      for (final file in result.files)
        if (file.bytes != null && _isFollowupImage(file.name))
          SelectedAttachment(file.name, file.bytes!)
        else
          throw const ApiFailure(
            FailureKind.validation,
            '请选择 PNG、JPEG、WebP 或 GIF 图片',
          ),
    ];
  }

  Future<void> upload(_FollowupUpload file) async {
    final token = CancelToken();
    setState(() {
      file.sending = true;
      file.error = null;
      file.token = token;
    });
    try {
      final saved = await ref
          .read(repositoryProvider)
          .uploadAttachment(
            file.file,
            cancelToken: token,
            onProgress: (sent, total) {
              if (mounted && !token.isCancelled) {
                setState(() => file.progress = total > 0 ? sent / total : null);
              }
            },
          );
      if (mounted && !token.isCancelled && files.contains(file)) {
        setState(() => file.saved = saved);
      }
    } catch (e) {
      if (mounted && !token.isCancelled) setState(() => file.error = _error(e));
    } finally {
      if (mounted) setState(() => file.sending = false);
    }
  }

  Future<void> save() async {
    if (!ready || !(form.currentState?.validate() ?? false)) return;
    FocusScope.of(context).unfocus();
    final body = <String, dynamic>{
      'stage': stage.text.trim(),
      'note': note.text.trim(),
      'followUpType': method,
      for (final e in extra.entries)
        if (e.value.text.trim().isNotEmpty &&
            (e.key != 'followUpOther' || method == 'OTHER'))
          e.key: e.value.text.trim(),
      if (meal && widget.period != null)
        'banquetPeriodId': widget.period!['id'],
      if (next != null) 'nextFollowUpAt': next!.toUtc().toIso8601String(),
      'attachmentIds': files.map((f) => f.saved!.id).toList()..sort(),
    };
    setState(() {
      saving = true;
      error = null;
    });
    try {
      final receipt = await widget.scope.api.addProgress(
        widget.customer,
        body,
        keys.putIfAbsent(jsonEncode(body), newCalendarCommandKey),
      );
      if (mounted) {
        widget.draft.clear();
        Navigator.of(context).pop(receipt);
      }
    } catch (e) {
      if (mounted) {
        setState(() {
          denied =
              e is ApiFailure &&
              [
                FailureKind.forbidden,
                FailureKind.notFound,
                FailureKind.unauthorized,
              ].contains(e.kind);
          if (denied) {
            widget.draft.clear();
            for (final c in extra.values) {
              c.clear();
            }
            stage.clear();
            note.clear();
            for (final file in files) {
              file.token?.cancel();
            }
            files.clear();
          }
          error = denied ? '这位客户已不可访问，跟进未能提交。请返回客户目录。' : _error(e);
        });
      }
    } finally {
      if (mounted) setState(() => saving = false);
    }
  }

  @override
  Widget build(BuildContext context) => PopScope(
    canPop: false,
    onPopInvokedWithResult: (popped, _) {
      if (!popped) close();
    },
    child: CrmFrame(
      title: '写跟进',
      subtitle: widget.scope.founder ? '即时保存，不修改客户正式档案' : '客户创建人审核通过后加入跟进记录',
      back: close,
      dock: SizedBox(
        width: double.infinity,
        child: CrmButton(
          saving
              ? '正在提交…'
              : uploading || picking
              ? '附件上传中…'
              : widget.scope.founder
              ? '提交跟进'
              : '提交审核',
          ready ? save : null,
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
            const PaperLabel('沟通方式', requiredField: true),
            PaperButton(
              '${methods[method]}',
              saving || denied ? null : chooseMethod,
              action: PaperAction.secondary,
            ),
            crmGap,
            if (method == 'OTHER')
              _field(
                const _ValueField('followUpOther', '请说明跟进方式', 100),
                extra['followUpOther']!,
                !saving && !denied,
              ),
            _field(
              const _ValueField('stage', '本次跟进', 100, required: true),
              stage,
              !saving && !denied,
            ),
            Wrap(
              spacing: 8,
              children: [
                for (final label in ['电话沟通', '到访接待', '后续回访'])
                  PaperChip(
                    label,
                    stage.text == label,
                    saving || denied
                        ? null
                        : () => setState(() => stage.text = label),
                  ),
              ],
            ),
            crmGap,
            _field(
              const _ValueField(
                'note',
                '跟进内容',
                1000,
                required: true,
                multiline: true,
              ),
              note,
              !saving && !denied,
            ),
            if (!widget.scope.founder && widget.period?['banquetUsed'] == false)
              PaperChoice(
                '报告宴请权益已使用',
                meal,
                saving || denied ? null : (v) => setState(() => meal = v),
              ),
            for (final e in const {
              'feedback': '客户反馈',
              'outcome': '合作结果',
              'nextPlan': '下一步计划',
            }.entries)
              _field(
                _ValueField(e.key, e.value, 1000),
                extra[e.key]!,
                !saving && !denied,
              ),
            CrmButton(
              next == null ? '选择下次跟进时间' : '下次跟进：${_followupTime(next!)}',
              saving || denied ? null : chooseNext,
            ),
            if (next != null)
              CrmButton(
                '清除跟进时间',
                saving || denied ? null : () => setState(() => next = null),
                plain: true,
              ),
            crmSection('附件'),
            crmSmall('最多5份，每份不超过10MB。上传完成后，随本次跟进一起提交。'),
            crmGap,
            Wrap(
              spacing: 8,
              children: [
                CrmButton(
                  '选择图片',
                  saving || picking || denied || files.length >= 5
                      ? null
                      : () => pick(images: true),
                ),
                CrmButton(
                  '添加附件',
                  saving || picking || denied || files.length >= 5
                      ? null
                      : () => pick(),
                ),
              ],
            ),
            for (final file in files) ...[
              crmGap,
              PaperAttachment(
                safeAttachmentName(file.file.name),
                preview: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    if (_isFollowupImage(file.file.name))
                      SizedBox(
                        height: 80,
                        child: Image.memory(
                          file.file.bytes,
                          fit: BoxFit.contain,
                          cacheWidth: 200,
                          errorBuilder: (_, _, _) =>
                              const Icon(Icons.image_outlined),
                        ),
                      ),

                    crmSmall(
                      '${(file.file.bytes.length / 1024).toStringAsFixed(1)} KB · ${file.saved != null
                          ? '已上传'
                          : file.sending
                          ? '上传中'
                          : '上传未完成'}',
                    ),
                    if (file.sending)
                      LinearProgressIndicator(value: file.progress),
                    if (file.error != null) crmHint(file.error!, error: true),
                  ],
                ),
                retry: file.error != null && !saving && !file.sending && !denied
                    ? () => upload(file)
                    : null,
                remove: saving
                    ? null
                    : () => setState(() {
                        file.token?.cancel();
                        files.remove(file);
                      }),
              ),
            ],
          ],
        ),
      ),
    ),
  );
}
