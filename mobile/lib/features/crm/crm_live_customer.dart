part of 'crm_live_workspace.dart';

const _memberStates = {'ACTIVE': '有效', 'EXPIRED': '已到期', 'DISABLED': '已停用'};
const _benefitKinds = {
  'ANNUAL_CARD': '演出年卡',
  'MALL_MEMBER': '会员权益',
  'OTHER': '其他权益',
};
const _orderStates = {
  'PENDING_PAYMENT': '待支付',
  'PAID': '已支付',
  'COMPLETED': '已完成',
  'CANCELLED': '已取消',
  'REFUNDED': '已退款',
  'PARTIALLY_REFUNDED': '部分退款',
};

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

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    refresh();
  }

  void invalidate([Object? error]) {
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
        invalidate();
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
      setState(() {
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
    return NavigatorPopHandler<Object?>(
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
  int businessTab = 0;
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
      _ProfileForm(widget.scope, profile: row, refreshDetail: refreshDetail),
    );
    if (!mounted || saved == null) return;
    widget.profileChanged();
    refresh();
  }

  Future<void> memberForm(CrmRow? member) async {
    final saved = await widget.scope.open<bool>(
      context,
      _ValueForm(
        title: member == null ? '绑定商城会员' : '编辑商城会员',
        fields: const [
          _ValueField('mallMemberId', '商城会员 ID', 200, required: true),
          _ValueField(
            'level',
            '会员等级（可自定义）',
            100,
            suggestions: ['普通会员', '银卡', '金卡', '黑卡'],
          ),
          _ValueField('joinedAt', '加入日期', 10, date: true),
          _ValueField('expiresAt', '到期日期', 10, date: true),
          _ValueField('status', '会员状态', 16, choices: _memberStates),
        ],
        initial: member ?? const {'status': 'ACTIVE'},
        dateRange: ('joinedAt', 'expiresAt'),
        submit: (body, _) => widget.scope.api.saveMembership(id, {
          ...body,
          'joinedAt': body['joinedAt'] == '' ? null : body['joinedAt'],
          'expiresAt': body['expiresAt'] == '' ? null : body['expiresAt'],
          'version': member?['version'] ?? 0,
        }),
        onConflict: refresh,
      ),
    );
    if (mounted && saved == true) refresh();
  }

  Future<void> grant() async {
    final saved = await widget.scope.open<bool>(
      context,
      _ValueForm(
        title: '发放权益',
        fields: const [
          _ValueField('kind', '权益类别', 16, choices: _benefitKinds),
          _ValueField('name', '权益名称', 200, required: true),
          _ValueField('validFrom', '有效期开始', 10, required: true, date: true),
          _ValueField('validTo', '有效期结束', 10, required: true, date: true),
          _ValueField('maxUses', '可用次数（不填不限次）', 6, maximum: 100000),
        ],
        initial: const {'kind': 'ANNUAL_CARD'},
        dateRange: ('validFrom', 'validTo'),
        submit: (body, key) => widget.scope.api.createBenefit(id, body, key),
      ),
    );
    if (mounted && saved == true) refresh();
  }

  Future<void> progress() async {
    final saved = await widget.scope.open<bool>(
      context,
      _FollowupForm(widget.scope, id),
    );
    if (mounted && saved == true) refresh();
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
    await widget.scope.open<bool>(context, _SharePage(widget.scope, id, data));
    if (mounted) refresh();
  }

  Future<void> requestChange(CrmRow data, String type, [CrmRow? entry]) async {
    final row = data['customer'] as CrmRow;
    final allowed = (data['editableFields'] as List? ?? [])
        .whereType<String>()
        .toSet();
    final fields = type == 'PROFILE'
        ? _profileFields.where((f) => allowed.contains(f.key)).toList()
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
            if (!fields.every((f) => rights.contains(f.key))) return null;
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
              if (_formText(old[f.key]) != body[f.key])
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
      showAppNotice(context, '申请已提交，正式档案尚未改变。', NoticeTone.success);
      refresh();
    }
  }

  Future<void> requests() async {
    await widget.scope.open<void>(context, _CustomerRequests(widget.scope, id));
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
              if (_formText(current[f.key]) != body[f.key])
                f.key: f.key == 'isPrimary'
                    ? body[f.key] == 'true'
                    : body[f.key],
          };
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
      showAppNotice(context, '申请已提交，正式档案尚未改变。', NoticeTone.success);
      refresh();
    }
  }

  Widget archive(CrmRow row, CrmRow data) => Column(
    crossAxisAlignment: CrossAxisAlignment.stretch,
    children: [
      if (row['kind'] != 'INDIVIDUAL' && row.containsKey('contacts')) ...[
        crmSection('企业联系人'),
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
                          crmText(_shown(contact, 'name'), 18, bold: true),
                          if (primary) crmStatusPill('主联系人', accent: true),
                          if (contact['decisionRole'] != null)
                            crmStatusPill(
                              _contactFields
                                      .firstWhere(
                                        (f) => f.key == 'decisionRole',
                                      )
                                      .choices[contact['decisionRole']] ??
                                  '未指定',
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
                          (data['editableContactIds'] as List? ?? []).contains(
                            contact['id'],
                          ))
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
      crmSection(
        row['kind'] == 'ENTERPRISE' ? '企业资料' : '客户资料',
        action: widget.scope.founder && data['canEditProfile'] != false
            ? CrmButton('编辑档案', () => edit(row), plain: true)
            : row['status'] != 'ARCHIVED' &&
                  (data['editableFields'] as List? ?? []).any(
                    (k) => _profileFields.any((f) => f.key == k),
                  )
            ? CrmButton(
                '申请修改资料',
                () => requestChange(data, 'PROFILE'),
                plain: true,
              )
            : null,
      ),
      if (['phone', 'email', 'externalId', 'note'].any(row.containsKey))
        crmFields([
          if (row.containsKey('phone'))
            (
              row['kind'] == 'ENTERPRISE' ? '企业联系电话' : '联系电话',
              _shown(row, 'phone'),
            ),
          if (row.containsKey('email'))
            (
              row['kind'] == 'ENTERPRISE' ? '企业联系邮箱' : '联系邮箱',
              _shown(row, 'email'),
            ),
          if (row.containsKey('externalId'))
            ('商城外部 ID', _shown(row, 'externalId', '未设置')),
          if (row.containsKey('note')) ('备注', _shown(row, 'note', '无')),
        ])
      else
        crmHint('暂无其他已分享的基础资料'),
      if (_profileFields.any(
        (f) =>
            !{'name', 'phone', 'email', 'externalId', 'note'}.contains(f.key) &&
            _formText(row[f.key]).isNotEmpty,
      ))
        crmFields([
          for (final f in _profileFields)
            if (!{
                  'name',
                  'phone',
                  'email',
                  'externalId',
                  'note',
                }.contains(f.key) &&
                _formText(row[f.key]).isNotEmpty)
              (f.label, f.choices[row[f.key]] ?? _formText(row[f.key])),
        ]),
      if (row.containsKey('ownerName')) ...[
        crmSection('我方跟进信息'),
        crmFields([('我方跟进负责人', _shown(row, 'ownerName', '未分配'))]),
      ],
      crmSection(
        '补充资料',
        action: widget.scope.founder
            ? CrmButton('新增资料', entryForm, plain: true)
            : row['status'] != 'ARCHIVED' && data['canProposeEntry'] == true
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
                  if (widget.scope.founder)
                    CrmButton('编辑', () => entryForm(entry), plain: true)
                  else if (row['status'] != 'ARCHIVED' &&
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
      if (widget.scope.founder) ...[
        crmGap,
        CrmButton('分享资料', () => share(data), primary: true),
      ],
      if (!widget.scope.founder) CrmButton('我的修改申请', requests, plain: true),
    ],
  );

  Future<void> debitMemberValue() async {
    String? receipt;
    final saved = await widget.scope.open<bool>(
      context,
      _ValueForm(
        title: '登记权益消费',
        submitLabel: '确认扣减',
        reloadDraft: widget.refresh,
        initial: {
          'day': _businessDay(DateTime.now()),
          'quantity': 1,
          'type': 'SERVICE',
        },
        fields: const [
          _ValueField('day', '业务日期', 10, date: true, required: true),
          _ValueField(
            'type',
            '消费类型',
            16,
            choices: {
              'SERVICE': '服务',
              'ACTIVITY': '活动',
              'GOODS': '实物',
              'OTHER': '其他',
            },
          ),
          _ValueField('content', '消费内容', 500, required: true),
          _ValueField('quantity', '数量', 7, required: true, maximum: 1000000),
          _ValueField('amount', '兑现价值（元）', 17, required: true),
          _ValueField('reason', '扣减原因', 500, required: true),
        ],
        submit: (body, key) async {
          if (!RegExp(
                r'^[0-9]{1,14}(\.[0-9]{1,2})?$',
              ).hasMatch(body['amount']) ||
              !RegExp('[1-9]').hasMatch(body['amount']) ||
              (body['quantity'] ?? 0) < 1) {
            throw const ApiFailure(
              FailureKind.validation,
              '请输入正数金额（最多两位小数）和正整数数量',
            );
          }
          final command = Map<String, dynamic>.from(body);
          command['businessAt'] = '${command.remove('day')}T00:00:00+08:00';
          final result = await widget.scope.api.debitMemberValue(
            id,
            command,
            key,
          );
          receipt = crmValue(result, 'id');
        },
      ),
    );
    if (mounted && saved == true) {
      await widget.refresh();
      if (mounted) {
        showAppNotice(context, '已登记消费，交易编号 $receipt', NoticeTone.success);
      }
    }
  }

  Widget membership(CrmRow data, bool active) {
    if (data['memberValueEnabled'] == true) {
      final value = data['memberValue'] as CrmRow?;
      final end = value == null ? '' : crmValue(value, 'expiresOn');
      return Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          if (value != null) ...[
            crmSection('会员权益'),
            crmFields([
              ('会员期限', end.isEmpty ? '待补' : end),
              if (end.isNotEmpty &&
                  end.compareTo(_businessDay(DateTime.now())) < 0)
                ('状态', '期限已结束，余额仍可用'),
              ('权益总额（元）', crmValue(value, 'total')),
              ('累计已用（元）', crmValue(value, 'used')),
              ('可用余额（元）', crmValue(value, 'balance')),
            ]),
            if (active && value['canDebit'] == true)
              CrmButton('登记权益消费', debitMemberValue, primary: true),
          ],
          if (data['canReadMemberHistory'] == true) ...[
            crmSection('权益流水'),
            _Paged(
              query: data,
              load: (cursor) => widget.scope.api.memberHistory(id, cursor),
              empty: '暂无权益流水',
              row: (row) => crmFields([
                (
                  '交易类型',
                  const {
                        'CREDIT': '订单入账',
                        'OPENING_USED': '期初已用',
                        'DEBIT': '消费',
                        'REVERSAL': '冲正',
                      }[row['kind']] ??
                      '其他',
                ),
                ('金额（元）', crmValue(row, 'amount')),
                ('业务日期', _businessDay(row['businessAt'])),
                ('经办人', crmValue(row, 'actorName')),
                if (row['detail'] case final CrmRow detail)
                  for (final field in [
                    ('内容', 'content'),
                    ('原因', 'reason'),
                    ('来源订单', 'orderNo'),
                  ])
                    if (crmValue(detail, field.$2).isNotEmpty)
                      (field.$1, crmValue(detail, field.$2)),
                ('交易编号', crmValue(row, 'id')),
              ]),
            ),
          ],
        ],
      );
    }
    final writable =
        active && (widget.scope.founder || widget.scope.administrator);
    final member = data['membership'] as CrmRow?;
    final benefits = crmRows(data['benefits']);
    final expiry = member?['expiresAt'] as String?;
    final status =
        member?['status'] == 'ACTIVE' &&
            expiry != null &&
            expiry.compareTo(_businessDay(DateTime.now())) < 0
        ? 'EXPIRED'
        : member?['status'];
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        crmSection(
          '商城会员',
          action: writable
              ? CrmButton(
                  member == null ? '绑定会员' : '编辑会员',
                  () => memberForm(member),
                  plain: true,
                )
              : null,
        ),
        if (member == null)
          crmHint('暂无绑定商城会员')
        else
          crmFields([
            ('会员 ID', crmValue(member, 'mallMemberId')),
            ('会员等级', _shown(member, 'level')),
            ('资格状态', _memberStates[status] ?? '未知'),
            ('加入日期', _shown(member, 'joinedAt')),
            ('到期日期', _shown(member, 'expiresAt', '未设置')),
          ]),
        crmSection(
          '客户权益',
          action: writable ? CrmButton('发放权益', grant, plain: true) : null,
        ),
        if (benefits.isEmpty) crmHint('暂无权益'),
        for (final benefit in benefits)
          _tile(
            crmValue(benefit, 'name'),
            '${_benefitKinds[benefit['kind']] ?? '权益'} · ${_benefitStatus(benefit)}\n'
            '${crmValue(benefit, 'validFrom')} 至 ${crmValue(benefit, 'validTo')}',
            () async {
              await widget.scope.open<void>(
                context,
                _Benefit(widget.scope, id, benefit, writable),
              );
              if (mounted) refresh();
            },
          ),
      ],
    );
  }

  Widget business(CrmRow profile, bool hasMember) => Column(
    crossAxisAlignment: CrossAxisAlignment.stretch,
    children: [
      CrmSegments(
        ['线下业务', '商城订单'],
        businessTab,
        (next) => setState(() => businessTab = next),
      ),
      crmGap,
      if (businessTab == 0)
        _Records(widget.scope, profile, employee: false, embedded: true)
      else
        _Orders(widget.scope, id, hasMember),
    ],
  );

  Widget followups(CrmRow data, bool active) => Column(
    crossAxisAlignment: CrossAxisAlignment.stretch,
    children: [
      if (active && data['canAppendProgress'] == true)
        CrmButton('登记客户参与', () async {
          final saved = await widget.scope.open<String>(
            context,
            _Change(widget.scope, customerId: id),
          );
          if (mounted && saved != null) await widget.refresh();
        }),
      crmSection(
        '跟进记录',
        action:
            active &&
                (widget.scope.founder || data['canAppendProgress'] == true)
            ? CrmButton('写跟进', progress, plain: true)
            : null,
      ),
      if (crmRows(data['progress']).isEmpty) crmHint('暂无跟进记录'),
      for (final stage in crmRows(data['progress'])) ...[
        CrmSurface(
          Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              crmText(crmValue(stage, 'stage'), 16, bold: true),
              crmSmall(_businessDay(stage['createdAt'])),
              if (stage['followUpType'] != null)
                crmSmall(
                  _FollowupFormState.methods[stage['followUpType']] ?? '其他',
                ),
              if (DateTime.tryParse('${stage['nextFollowUpAt']}')
                  case final next?)
                crmSmall('下次跟进：${_followupTime(next.toLocal())}'),
              if (crmValue(stage, 'note').isNotEmpty) ...[
                crmGap,
                SelectableText(crmValue(stage, 'note'), style: crmStyle(14)),
              ],
              for (final file in crmRows(stage['attachments']))
                _FollowupFileView(file, onUnavailable: refresh),
            ],
          ),
        ),
        crmGap,
      ],
    ],
  );

  @override
  Widget build(BuildContext context) {
    final data = widget.data;
    final profile = data['customer'] as CrmRow;
    final active = profile['status'] != 'ARCHIVED';
    final sections = [
      '档案',
      if (data['memberValue'] != null ||
          data['canReadMemberHistory'] == true ||
          (data['memberValueEnabled'] != true &&
              data.containsKey('membership')))
        '会员',
      if (widget.scope.administrator || widget.scope.founder) '业务',
      '跟进',
      '任务',
    ];
    final section = sections[tab.clamp(0, sections.length - 1)];
    return CrmFrame(
      title: _shown(profile, 'name', '已分享客户资料'),
      subtitle: widget.scope.founder
          ? '${profile['kind'] == 'ENTERPRISE' ? '企业客户' : '个人客户'} · ${active ? '正常' : '已归档'}'
          : '仅显示已向你分享的内容',
      back: widget.back,
      scroll: scroll,
      onRefresh: refreshDetail,
      dock: CrmSegments(sections, tab.clamp(0, sections.length - 1), (next) {
        if (next == tab) return;
        if (scroll.hasClients) scroll.jumpTo(0);
        setState(() => tab = next);
      }, dock: true),
      body: AnimatedSwitcher(
        duration: MediaQuery.disableAnimationsOf(context)
            ? Duration.zero
            : const Duration(milliseconds: 180),
        switchInCurve: Curves.easeOutCubic,
        child: KeyedSubtree(
          key: ValueKey(section),
          child: switch (section) {
            '会员' => membership(data, active),
            '业务' => business(profile, data['membership'] != null),
            '跟进' => followups(data, active),
            '任务' => _Paged(
              query: data,
              load: (cursor) => widget.scope.api.linkedTasks(id, cursor),
              empty: '暂无可见的关联任务',
              row: (row) => _tile(
                crmValue(row, 'title'),
                '${taskCompletionLabel(row)} · ${_shown(row, 'ownerName')} · ${_dateTimeText(row['deadline'])}',
                () => widget.scope.open<void>(
                  context,
                  _LinkedTask(widget.scope.api, crmValue(row, 'id')),
                ),
              ),
            ),
            _ => archive(profile, data),
          },
        ),
      ),
    );
  }
}

String _benefitStatus(CrmRow row) {
  if (row['status'] != 'ACTIVE') return '已停用';
  final today = _businessDay(DateTime.now());
  if (crmValue(row, 'validFrom').compareTo(today) > 0) return '未生效';
  if (crmValue(row, 'validTo').compareTo(today) < 0) return '已到期';
  return '有效';
}

class _Benefit extends StatefulWidget {
  const _Benefit(this.scope, this.customerId, this.benefit, this.active);
  final _Scope scope;
  final String customerId;
  final CrmRow benefit;
  final bool active;
  @override
  State<_Benefit> createState() => _BenefitState();
}

class _BenefitState extends State<_Benefit> {
  String get benefitId => crmValue(widget.benefit, 'id');
  Future<List<CrmRow>> load() =>
      widget.scope.api.redemptions(widget.customerId, benefitId);
  late Future<List<CrmRow>> history = load();
  void refresh() => setState(() {
    history = load();
  });

  Future<void> redeem() async {
    final saved = await crmSheet<bool>(
      context,
      (_) => _ValueForm(
        title: '确认核销一次',
        submitLabel: '确认核销',
        inSheet: true,
        fields: const [_ValueField('note', '核销说明', 500, multiline: true)],
        submit: (body, key) =>
            widget.scope.api.redeem(widget.customerId, benefitId, body, key),
      ),
      dismissible: false,
    );
    if (mounted && saved == true) refresh();
  }

  @override
  Widget build(BuildContext context) => FutureBuilder(
    key: ObjectKey(history),
    future: history,
    builder: (context, snapshot) {
      final rows = snapshot.data;
      final benefit = widget.benefit;
      final max = benefit['maxUses'] as int?;
      final remaining = max == null || rows == null
          ? null
          : (max - rows.length).clamp(0, max);
      final status = _benefitStatus(benefit);
      return CrmFrame(
        title: rows == null ? '客户权益' : crmValue(benefit, 'name'),
        subtitle: '使用记录',
        back: () => Navigator.of(context).pop(),
        dock: rows != null && widget.active && status == '有效' && remaining != 0
            ? SizedBox(
                width: double.infinity,
                child: CrmButton('核销一次', redeem, primary: true),
              )
            : null,
        body: snapshot.hasError
            ? _failure(snapshot.error, refresh)
            : rows == null
            ? const LinearProgressIndicator()
            : Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  crmFields([
                    (
                      '有效期',
                      '${crmValue(benefit, 'validFrom')} 至 ${crmValue(benefit, 'validTo')}',
                    ),
                    ('状态', status),
                    ('已核销', '${rows.length} 次'),
                    ('剩余次数', remaining == null ? '不限次' : '$remaining 次'),
                  ]),
                  crmSection('核销历史'),
                  if (rows.isEmpty) crmHint('暂无核销记录'),
                  if (rows.isNotEmpty)
                    crmTimeline([
                      for (final row in rows)
                        [
                          _businessDay(row['redeemedAt']),
                          _shown(row, 'note', '核销一次'),
                        ],
                    ]),
                ],
              ),
      );
    },
  );
}

String _orderStatus(CrmRow row) => _orderStates[row['status']] ?? '状态待核对';

String _dateTimeText(Object? raw) {
  final value = DateTime.tryParse('$raw');
  return value == null
      ? '未记录'
      : _followupTime(value.toUtc().add(const Duration(hours: 8)));
}

class _LinkedTask extends StatefulWidget {
  const _LinkedTask(this.api, this.id);
  final LiveCrmApi api;
  final String id;
  @override
  State<_LinkedTask> createState() => _LinkedTaskState();
}

class _LinkedTaskState extends State<_LinkedTask> {
  late Future<CrmRow> task = widget.api.readTask(widget.id);
  void refresh() => setState(() => task = widget.api.readTask(widget.id));
  @override
  Widget build(BuildContext context) => CrmFrame(
    title: '任务详情',
    subtitle: '关联任务',
    back: () => Navigator.of(context).pop(),
    body: FutureBuilder(
      key: ObjectKey(task),
      future: task,
      builder: (_, snapshot) {
        if (snapshot.hasError) return _failure(snapshot.error, refresh);
        final value = snapshot.data;
        if (value == null) return const LinearProgressIndicator();
        return crmFields([
          ('任务名称', crmValue(value, 'title')),
          ('截止时间', _dateTimeText(value['deadline'])),
          (
            '参与人',
            crmRows(
              value['participants'],
            ).map((p) => crmValue(p, 'name')).join('、'),
          ),
          if (value['fields'] is CrmRow && value['fields']['content'] != null)
            ('任务内容', '${value['fields']['content']}'),
        ]);
      },
    ),
  );
}

class _Orders extends StatelessWidget {
  const _Orders(this.scope, this.customerId, this.hasMember);
  final _Scope scope;
  final String customerId;
  final bool hasMember;

  @override
  Widget build(BuildContext context) => _Paged(
    load: (cursor) => scope.api.orders(customerId, cursor),
    empty: hasMember ? '暂无已导入的商城订单' : '尚未绑定商城会员',
    row: (row) => _tile(
      '订单 ${crmValue(row, 'externalOrderId')}',
      '${_businessDay(row['orderedAt'])} · ${_orderStatus(row)}\n'
          '原始金额 ${crmValue(row, 'currency')} ${crmValue(row, 'amount')}',
      () => scope.open<void>(
        context,
        _Order(scope, customerId, crmValue(row, 'externalOrderId')),
      ),
    ),
  );
}

class _Order extends StatefulWidget {
  const _Order(this.scope, this.customerId, this.id);
  final _Scope scope;
  final String customerId, id;
  @override
  State<_Order> createState() => _OrderState();
}

class _OrderState extends State<_Order> {
  Future<CrmRow> load() => widget.scope.api.order(widget.customerId, widget.id);
  late Future<CrmRow> order = load();
  @override
  Widget build(BuildContext context) => CrmFrame(
    title: '订单详情',
    subtitle: '商城订单',
    back: () => Navigator.of(context).pop(),
    body: FutureBuilder(
      key: ObjectKey(order),
      future: order,
      builder: (context, snapshot) {
        if (snapshot.hasError) {
          return _failure(snapshot.error, () {
            setState(() {
              order = load();
            });
          });
        }
        final row = snapshot.data;
        if (row == null) return const LinearProgressIndicator();
        return crmFields([
          ('订单号', crmValue(row, 'externalOrderId')),
          ('订单状态', _orderStatus(row)),
          ('下单日期', _businessDay(row['orderedAt'])),
          ('原始订单金额', '${crmValue(row, 'currency')} ${crmValue(row, 'amount')}'),
          ('导入批次', _shown(row, 'importId', '未记录')),
          if (row['sourceRow'] != null) ('来源行号', _shown(row, 'sourceRow')),
        ]);
      },
    ),
  );
}

class _CustomerRequests extends StatefulWidget {
  const _CustomerRequests(this.scope, this.id);
  final _Scope scope;
  final String id;
  @override
  State<_CustomerRequests> createState() => _CustomerRequestsState();
}

class _CustomerRequestsState extends State<_CustomerRequests> {
  late Future<List<CrmRow>> rows = load();
  bool busy = false;
  Future<List<CrmRow>> load() =>
      widget.scope.api.listCustomerChangeRequests(widget.id);
  void refresh() => setState(() => rows = load());
  Future<void> refreshRequests() async {
    refresh();
    await rows.then<void>((_) {}, onError: (Object _) {});
  }

  Future<void> withdraw(String id) async {
    if (busy) return;
    setState(() => busy = true);
    try {
      await widget.scope.api.withdrawCustomerChangeRequest(id);
      if (mounted) refresh();
    } catch (e) {
      if (mounted) showAppNotice(context, _error(e), NoticeTone.warning);
    } finally {
      if (mounted) setState(() => busy = false);
    }
  }

  @override
  Widget build(BuildContext context) => CrmFrame(
    title: '我的修改申请',
    subtitle: '客户资料',
    back: () => Navigator.pop(context),
    onRefresh: refreshRequests,
    body: FutureBuilder(
      future: rows,
      builder: (context, s) {
        if (s.hasError) return _failure(s.error, refresh);
        if (!s.hasData) return const LinearProgressIndicator();
        if (s.requireData.isEmpty) return crmHint('暂无修改申请');
        return Column(
          children: [
            for (final r in s.requireData)
              ListTile(
                title: Text(crmValue(r, 'reason')),
                subtitle: Text(
                  const {
                        'PENDING': '待审',
                        'APPROVED': '已通过',
                        'REJECTED': '已驳回',
                        'SUPERSEDED': '已撤回或失效',
                      }[r['status']] ??
                      '未知',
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
