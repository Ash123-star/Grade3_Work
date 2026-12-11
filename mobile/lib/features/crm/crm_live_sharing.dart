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
  'tier': '等级',
  'lifecycleStage': '生命周期',
  'tags': '标签',
  'lastFollowUpAt': '最近跟进时间',
};

const _shareCollections = {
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
  final expandedDepartments = <String>{}, expandedTeams = <String>{};
  List<CrmRow> grants = [], windows = [], rows = [];
  DateTime starts = _shanghaiWall(DateTime.now());
  DateTime? ends;
  bool delegable = false;
  final reason = TextEditingController();
  final keys = <String, String>{};
  late CrmRow detail = widget.detail;
  bool loading = true,
      busy = false,
      searching = false,
      review = false,
      blocked = false;
  Timer? debounce;
  String? error;
  int version = 0, requestNumber = 0;
  bool loaded = false;
  int? next;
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
      await findPeople();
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

  Future<void> findPeople({bool more = false}) async {
    final number = ++requestNumber;
    final query = search.text.trim();
    setState(() {
      searching = true;
      error = null;
    });
    try {
      final page = await widget.scope.api.people(more ? next ?? 0 : 0, query);
      if (!mounted || number != requestNumber) return;
      final eligible = page.rows
          .where((p) => p['status'] == 'ACTIVE' && p['role'] != 'FOUNDER')
          .toList();
      setState(() {
        if (!more) {
          expandedDepartments.clear();
          expandedTeams.clear();
        }
        final seen = <String>{};
        rows = [
          for (final row in [...(more ? rows : <CrmRow>[]), ...eligible])
            if (seen.add(crmValue(row, 'id'))) row,
        ];
        next = page.next;
        for (final row in eligible) {
          people[crmValue(row, 'id')] = row;
          if (query.isNotEmpty) {
            final organization = PersonOrganization(_organizationPerson(row));
            expandedDepartments.add(organization.departmentKey);
            expandedTeams.add(organization.branchKey);
          }
        }
      });
    } catch (e) {
      if (mounted && number == requestNumber) setState(() => error = _error(e));
    } finally {
      if (mounted && number == requestNumber) setState(() => searching = false);
    }
  }

  Map<String, String> get resources => {
    ..._shareCollections,
    'collection:memberDebit': '允许登记会员消费',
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
          'delegable': delegable,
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

  @override
  Widget build(BuildContext context) => PopScope(
    canPop: false,
    onPopInvokedWithResult: (popped, _) {
      if (!popped) close();
    },
    child: CrmFrame(
      title: '分享资料',
      subtitle: '客户资料授权',
      back: close,
      dock: SizedBox(
        width: double.infinity,
        child: CrmButton(
          busy ? '正在保存…' : '分享给${recipients.length}位同事',
          busy ||
                  !loaded ||
                  loading ||
                  review ||
                  blocked ||
                  recipients.isEmpty ||
                  selected.isEmpty ||
                  reason.text.trim().isEmpty
              ? null
              : save,
          primary: true,
        ),
      ),
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          if (loading) const LinearProgressIndicator(),
          if (error != null) ...[
            crmHint(error!, error: true),
            crmGap,
            if (review || !loaded) CrmButton(review ? '核对最新权限' : '重新加载', load),
            if (review) crmSmall('会保留你的选择。核对最新资料后，再确认是否保存。'),
          ],
          if (!loading && !blocked) ...[
            crmSection('选择可见资料'),
            for (final resource in resources.entries)
              CheckboxListTile(
                contentPadding: EdgeInsets.zero,
                title: crmText(resource.value, 14),
                value: selected.contains(resource.key),
                controlAffinity: ListTileControlAffinity.leading,
                onChanged: busy
                    ? null
                    : (value) => setState(() {
                        value == true
                            ? selected.add(resource.key)
                            : selected.remove(resource.key);
                      }),
              ),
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
                busy ? null : () => setState(() => ends = null),
              ),
            CheckboxListTile(
              title: const Text('允许委派读取权限'),
              value: delegable,
              onChanged: busy
                  ? null
                  : (v) => setState(() => delegable = v == true),
            ),
            TextField(
              controller: reason,
              enabled: !busy,
              maxLength: 500,
              onChanged: (_) => setState(() {}),
              decoration: const InputDecoration(labelText: '共享原因'),
            ),
            crmSection('选择同事'),
            TextField(
              controller: search,
              enabled: !busy,
              onSubmitted: (_) {
                debounce?.cancel();
                findPeople();
              },
              onChanged: (_) {
                debounce?.cancel();
                requestNumber++;
                setState(() {
                  rows = [];
                  next = null;
                  searching = true;
                });
                debounce = Timer(
                  const Duration(milliseconds: 300),
                  () => findPeople(),
                );
              },
              decoration: InputDecoration(
                labelText: '搜索姓名、部门或团队',
                suffixIcon: IconButton(
                  tooltip: '搜索同事',
                  onPressed: busy ? null : () => findPeople(),
                  icon: const Icon(Icons.search),
                ),
              ),
            ),
            if (recipients.isNotEmpty)
              Padding(
                padding: const EdgeInsets.symmetric(vertical: 8),
                child: Wrap(
                  spacing: 6,
                  children: [
                    for (final id in recipients)
                      InputChip(
                        label: Text(crmValue(people[id] ?? {}, 'name')),
                        onDeleted: busy
                            ? null
                            : () => setState(() => recipients.remove(id)),
                      ),
                  ],
                ),
              ),
            if (searching) const LinearProgressIndicator(),
            if (!searching && rows.isEmpty) crmHint('没有匹配的在职同事'),
            crmHint('按部门和团队展开选择'),
            OrganizationDirectory(
              keyPrefix: 'share-colleagues',
              people: rows.map(_organizationPerson).toList(),
              expandedDepartments: expandedDepartments,
              expandedTeams: expandedTeams,
              showCounts: next == null,
              onDepartmentToggle: (id) => setState(() {
                if (!expandedDepartments.remove(id)) {
                  expandedDepartments.add(id);
                }
              }),
              onTeamToggle: (id) => setState(() {
                if (!expandedTeams.remove(id)) expandedTeams.add(id);
              }),
              personBuilder: (record) {
                final person = record.fields;
                return CheckboxListTile(
                  contentPadding: EdgeInsets.zero,
                  title: crmText(crmValue(person, 'name'), 14),
                  subtitle: Text(
                    [
                          PersonOrganization(record).department,
                          PersonOrganization(record).team,
                        ]
                        .whereType<String>()
                        .where((v) => v.isNotEmpty)
                        .join(' / '),
                  ),
                  value: recipients.contains(person['id']),
                  controlAffinity: ListTileControlAffinity.leading,
                  onChanged: busy
                      ? null
                      : (v) => setState(() {
                          v == true
                              ? recipients.add(crmValue(person, 'id'))
                              : recipients.remove(person['id']);
                        }),
                );
              },
            ),
            if (next != null)
              CrmButton(
                '加载更多同事',
                searching || busy ? null : () => findPeople(more: true),
              ),
            crmSection('共享记录'),
            if (grants.isEmpty && windows.isEmpty) crmHint('还没有分享给同事'),
            for (final user
                in grants.map((g) => crmValue(g, 'recipientId')).toSet())
              ListTile(
                title: Text(crmValue(people[user] ?? {}, 'name')),
                subtitle: Text(
                  '历史永久授权：${existing(user).map((r) => resources[r] ?? r).join('、')}',
                ),
              ),
            for (final w in windows)
              ListTile(
                title: Text(crmValue(w, 'recipientName')),
                subtitle: Text(
                  '${(w['resources'] as List).map((r) => resources[r] ?? r).join('、')}\n'
                  '${_followupTime(_shanghaiWall(DateTime.parse(w['startsAt'])))} 至 '
                  '${w['endsAt'] == null ? '长期' : _followupTime(_shanghaiWall(DateTime.parse(w['endsAt'])))}（上海时间）',
                ),
              ),
          ],
        ],
      ),
    ),
  );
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
        showAppNotice(context, '附件已不可访问，正在更新客户资料。', NoticeTone.warning);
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
      ListTile(
        contentPadding: EdgeInsets.zero,
        minVerticalPadding: 12,
        leading: image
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
            : const Icon(
                Icons.insert_drive_file_outlined,
                color: CrmTone.accent,
              ),
        title: crmText(crmValue(widget.file, 'filename'), 14),
        subtitle: crmSmall(
          busy
              ? '正在读取…'
              : image
              ? '图片预览'
              : '下载并保存',
        ),
        trailing: busy
            ? const SizedBox(
                width: 20,
                height: 20,
                child: CircularProgressIndicator(strokeWidth: 2),
              )
            : Icon(image ? Icons.zoom_in : Icons.download_outlined),
        onTap: busy ? null : download,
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
  const _FollowupForm(this.scope, this.customer);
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
    'BANQUET': '宴请',
    'EVENT': '活动',
    'CALLBACK': '回访',
    'OTHER': '其他',
  };
  String method = 'OTHER';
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
    stage.dispose();
    note.dispose();
    super.dispose();
  }

  Future<void> close() async {
    if (saving) return;
    if ((stage.text.isNotEmpty || note.text.isNotEmpty || files.isNotEmpty) &&
        !await _confirmClose(
          context,
          '放弃这次跟进？',
          '已填写的内容尚未提交，退出后不会保存。',
          '放弃跟进',
        )) {
      return;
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
      final chosen = images
          ? await pickImages()
          : await ref.read(attachmentPickerProvider)(false);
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
      if (next != null) 'nextFollowUpAt': next!.toUtc().toIso8601String(),
      'attachmentIds': files.map((f) => f.saved!.id).toList()..sort(),
    };
    setState(() {
      saving = true;
      error = null;
    });
    try {
      await widget.scope.api.addProgress(
        widget.customer,
        body,
        keys.putIfAbsent(jsonEncode(body), newCalendarCommandKey),
      );
      if (mounted) {
        Navigator.of(context).pop(true);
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
      subtitle: '即时保存，不修改客户正式档案',
      back: close,
      dock: SizedBox(
        width: double.infinity,
        child: CrmButton(
          saving
              ? '正在提交…'
              : uploading || picking
              ? '附件上传中…'
              : '提交跟进',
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
            PremiumDropdownField<String>(
              initialValue: method,
              sheetTitle: '跟进方式',
              decoration: const InputDecoration(labelText: '跟进方式'),
              items: [
                for (final m in methods.entries)
                  DropdownMenuItem(value: m.key, child: Text(m.value)),
              ],
              onChanged: saving || denied
                  ? null
                  : (v) => setState(() => method = v ?? 'OTHER'),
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
            _field(
              const _ValueField('stage', '本次跟进', 100, required: true),
              stage,
              !saving && !denied,
            ),
            Wrap(
              spacing: 8,
              children: [
                for (final label in ['电话沟通', '到访接待', '活动服务', '后续回访'])
                  ActionChip(
                    label: Text(label),
                    onPressed: saving || denied
                        ? null
                        : () => setState(() => stage.text = label),
                  ),
              ],
            ),
            crmGap,
            _field(
              const _ValueField('note', '跟进内容', 1000, multiline: true),
              note,
              !saving && !denied,
            ),
            crmSection('附件（选填）'),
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
              CrmSurface(
                Column(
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
                    crmText(safeAttachmentName(file.file.name), 14, bold: true),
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
                    Wrap(
                      spacing: 8,
                      children: [
                        if (file.error != null)
                          CrmButton(
                            '重试上传',
                            saving || file.sending || denied
                                ? null
                                : () => upload(file),
                            plain: true,
                          ),
                        CrmButton(
                          '移除',
                          saving
                              ? null
                              : () => setState(() {
                                  file.token?.cancel();
                                  files.remove(file);
                                }),
                          plain: true,
                        ),
                      ],
                    ),
                  ],
                ),
              ),
            ],
          ],
        ),
      ),
    ),
  );
}
