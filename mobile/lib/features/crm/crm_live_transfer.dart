part of 'crm_live_workspace.dart';

class _TransferPage extends ConsumerStatefulWidget {
  const _TransferPage(
    this.scope,
    this.search,
    this.kind,
    this.filters, {
    required this.allowExport,
  });
  final bool allowExport;
  final Map<String, String> filters;
  final _Scope scope;
  final String search, kind;
  @override
  ConsumerState<_TransferPage> createState() => _TransferState();
}

class _TransferState extends ConsumerState<_TransferPage> {
  final cancel = CancelToken();
  int tab = 0, format = 0, shown = 10;
  bool busy = false, committing = false, changed = false;
  String message = '', failure = '', key = '';
  CrmRow? preview, receipt;
  @override
  void initState() {
    super.initState();
    if (!widget.scope.founder) tab = 1;
  }

  @override
  void dispose() {
    cancel.cancel();
    super.dispose();
  }

  Future<void> run(Future<void> Function() action) async {
    if (busy) return;
    setState(() {
      busy = true;
      failure = '';
      message = '';
    });
    try {
      await action();
    } catch (e) {
      if (mounted && !cancel.isCancelled) {
        setState(() => failure = e is ApiFailure ? e.message : '暂时无法处理，请重试');
      }
    } finally {
      if (mounted) {
        setState(() {
          busy = false;
          committing = false;
        });
      }
    }
  }

  Future<void> choose() => run(() async {
    final file = await ref.read(crmImportPickerProvider)();
    if (file == null || !mounted) return;
    if (file.bytes.isEmpty || file.bytes.length > 1048576) {
      throw const ApiFailure(FailureKind.validation, '请选择1MB以内的文件');
    }
    final value = await widget.scope.api.previewCustomers(file, cancel);
    if (!mounted) return;
    setState(() {
      preview = value;
      receipt = null;
      shown = 10;
      key = 'customer-import-${DateTime.now().microsecondsSinceEpoch}';
    });
  });
  Future<void> saveFile({bool template = false}) => run(() async {
    final ext = template || format == 0 ? 'xlsx' : 'csv';
    final bytes = await widget.scope.api.customerFile(
      template: template,
      search: widget.search,
      kind: widget.kind,
      filters: widget.filters,
      format: ext,
      cancel: cancel,
    );
    if (!mounted) return;
    final saved = await ref.read(attachmentSaverProvider)(
      template ? '客户导入模板.xlsx' : '客户基础资料.$ext',
      bytes,
    );
    if (mounted) {
      setState(
        () => message = kIsWeb
            ? '下载已交给浏览器，请查看下载列表'
            : saved == null
            ? '已取消保存，可重新下载'
            : '文件已保存',
      );
    }
  });
  Future<void> confirm() => run(() async {
    committing = true;
    final value = await widget.scope.api.confirmCustomers(
      '${preview!['id']}',
      (preview!['invalid'] as num) > 0,
      key,
    );
    if (!mounted) return;
    setState(() {
      receipt = value;
      changed = true;
    });
  });
  void close() {
    if (!committing) Navigator.of(context).pop(changed);
  }

  @override
  Widget build(BuildContext context) {
    final rows = crmRows(preview?['rows']);
    final problems = rows.where((r) => r['status'] != 'READY').toList();
    final visible = [
      ...problems,
      ...rows.where((r) => r['status'] == 'READY'),
    ].take(shown);
    final ready = (preview?['ready'] as num?)?.toInt() ?? 0;
    return PopScope(
      canPop: !committing,
      child: CrmFrame(
        title: widget.scope.founder ? '表格工具' : '导出客户',
        subtitle: tab == 0 ? '先预览再导入，保留现有资料' : '按当前筛选保存可见资料',
        back: close,
        body: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            if (!widget.allowExport) crmHint('已启用快捷筛选，仅可导入。要导出，请先取消目录中的快捷筛选。'),
            if (widget.scope.founder && widget.allowExport)
              CrmSegments(['导入客户', '导出客户'], tab, (v) {
                if (!busy) setState(() => tab = v);
              }),
            crmGap,
            if (failure.isNotEmpty)
              Padding(
                padding: const EdgeInsets.only(bottom: 12),
                child: crmText(failure, 14, color: CrmTone.red),
              ),
            if (message.isNotEmpty)
              Padding(
                padding: const EdgeInsets.only(bottom: 12),
                child: crmSmall(message),
              ),
            if (busy) ...[
              const LinearProgressIndicator(),
              crmGap,
              crmSmall(committing ? '正在保存客户，请稍候…' : '正在处理文件…'),
              crmGap,
            ],
            if (tab == 0) ...[
              if (receipt != null) ...[
                crmText('导入完成', 22, bold: true),
                crmGap,
                crmText('已导入 ${receipt!['imported']} 条客户', 18, bold: true),
                crmSmall(
                  '重复跳过 ${receipt!['duplicate']} 条 · 问题跳过 ${receipt!['invalid']} 条',
                ),
                crmGap,
                CrmButton('返回新增客户', close, primary: true),
                crmGap,
                CrmButton('继续导入', busy ? null : choose, plain: true),
              ] else ...[
                crmText('用现有表格批量录入', 19, bold: true),
                crmGap,
                crmSmall(
                  '支持Excel（.xlsx）和UTF-8 CSV，每批最多500条、1MB。只需填写客户名称，其他内容可选；客户类型留空按个人客户处理。',
                ),
                CrmButton(
                  '下载填写模板',
                  busy ? null : () => saveFile(template: true),
                  plain: true,
                ),
                crmGap,
                CrmButton(
                  preview == null ? '选择客户文件' : '重新选择文件',
                  busy ? null : choose,
                  primary: preview == null,
                ),
                if (preview != null) ...[
                  crmGap,
                  crmText('${preview!['filename']}', 15, bold: true),
                  crmSmall(
                    '可导入 $ready 条 · 重复 ${preview!['duplicate']} 条 · 问题 ${preview!['invalid']} 条',
                  ),
                  crmGap,
                  crmSmall('重复资料自动跳过，不覆盖旧资料。以下优先展示需要注意的行；确认前不会创建客户。预览1小时内有效。'),
                  crmGap,
                  for (final row in visible)
                    Container(
                      margin: const EdgeInsets.only(bottom: 8),
                      padding: const EdgeInsets.all(12),
                      decoration: crmBox(),
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          crmText(
                            '第 ${row['row']} 行 · ${(row['body'] as Map?)?['name'] ?? '未填写名称'}',
                            14,
                            bold: true,
                          ),
                          crmText(
                            '${row['message']}',
                            12,
                            color: row['status'] == 'INVALID'
                                ? CrmTone.red
                                : CrmTone.muted,
                          ),
                        ],
                      ),
                    ),
                  if (rows.length > shown)
                    CrmButton(
                      '再查看10行（共${rows.length}行）',
                      () => setState(() => shown += 10),
                      plain: true,
                    ),
                  crmGap,
                  CrmButton(
                    (preview!['invalid'] as num) > 0
                        ? '仅导入 $ready 条可用资料'
                        : '确认导入 $ready 条客户',
                    busy || ready == 0 ? null : confirm,
                    primary: true,
                  ),
                ],
              ],
            ] else ...[
              crmText('导出当前筛选的客户', 19, bold: true),
              crmGap,
              crmSmall(
                '范围：${widget.kind == 'ENTERPRISE'
                    ? '企业客户'
                    : widget.kind == 'INDIVIDUAL'
                    ? '个人客户'
                    : '全部可见客户'}${widget.search.isEmpty ? '' : ' · 搜索“${widget.search}”'}',
              ),
              crmGap,
              crmSmall(
                '导出所有匹配结果，最多2000条。仅包含你有权查看的基础资料；未授权字段留空，不包含私有条目、跟进附件及会员权益。',
              ),
              crmGap,
              CrmSegments(['Excel（推荐）', 'CSV'], format, (v) {
                if (!busy) setState(() => format = v);
              }),
              crmGap,
              CrmButton(
                '导出并保存文件',
                busy ? null : () => saveFile(),
                primary: true,
              ),
            ],
          ],
        ),
      ),
    );
  }
}
