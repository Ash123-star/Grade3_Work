part of 'crm_live_workspace.dart';

String _attachmentExt(String name) {
  final dot = name.lastIndexOf('.');
  if (dot < 0 || dot == name.length - 1) return '';
  return name.substring(dot + 1).toUpperCase();
}

bool _isFollowupImage(String name) =>
    RegExp(r'\.(png|jpe?g|webp|gif)$', caseSensitive: false).hasMatch(name);

class _FileStyle {
  const _FileStyle(this.label, this.fill, this.color, this.border);
  final String label;
  final Color fill, color, border;
}

_FileStyle _fileStyle(String ext) {
  switch (ext) {
    case 'PDF':
      return const _FileStyle(
        'PDF',
        Color(0xFFFFE7E5),
        Color(0xFFB42318),
        Color(0xFFF5B8B2),
      );
    case 'DOC':
    case 'DOCX':
      return const _FileStyle(
        'W',
        Color(0xFFE8F1FF),
        Color(0xFF1D4F91),
        Color(0xFFB9D3FA),
      );
    case 'XLS':
    case 'XLSX':
    case 'CSV':
      return const _FileStyle(
        'X',
        Color(0xFFE7F6EC),
        Color(0xFF1F7A45),
        Color(0xFFB8E2C6),
      );
    case 'PNG':
    case 'JPG':
    case 'JPEG':
    case 'WEBP':
    case 'GIF':
      return const _FileStyle(
        '图片',
        Color(0xFFFFF6D6),
        Color(0xFF7A5A12),
        Color(0xFFEAD28B),
      );
    default:
      return _FileStyle(
        ext.isEmpty || ext.length > 4 ? 'FILE' : ext,
        const Color(0xFFF1EBDE),
        CrmTone.muted,
        PaperTokens.edge,
      );
  }
}

class _FileGlyph extends StatelessWidget {
  const _FileGlyph(this.ext);
  final String ext;

  @override
  Widget build(BuildContext context) {
    final style = _fileStyle(ext);
    final long = style.label.length > 1;
    return Container(
      width: 38,
      height: 42,
      alignment: Alignment.center,
      decoration: BoxDecoration(
        color: style.fill,
        borderRadius: BorderRadius.circular(10),
        border: Border.all(color: style.border),
      ),
      child: Text(
        style.label,
        style: PaperTokens.text(long ? 9 : 15, true, style.color),
      ),
    );
  }
}

class _FollowupAttachmentSection extends StatelessWidget {
  const _FollowupAttachmentSection({
    required this.files,
    required this.onUnavailable,
    this.scope,
  });
  final List<CrmRow> files;
  final VoidCallback onUnavailable;
  final _Scope? scope;

  @override
  Widget build(BuildContext context) {
    if (files.isEmpty) return const SizedBox.shrink();
    final textScale = MediaQuery.textScalerOf(context).scale(14) / 14;
    final height = 68.0 + (textScale.clamp(1.0, 2.0) - 1.0) * 24.0;
    return SizedBox(
      height: height,
      child: ListView.separated(
        scrollDirection: Axis.horizontal,
        itemCount: files.length,
        separatorBuilder: (_, _) => const SizedBox(width: 8),
        itemBuilder: (context, index) {
          final file = files[index];
          if (_isFollowupImage(crmValue(file, 'filename'))) {
            return Center(
              child: _AttachmentThumb(
                file: file,
                scope: scope,
                onUnavailable: onUnavailable,
              ),
            );
          }
          return SizedBox(
            width: 168,
            child: _FollowupFileTile(
              file: file,
              scope: scope,
              onUnavailable: onUnavailable,
            ),
          );
        },
      ),
    );
  }
}

Future<void> _openAttachmentPreview(
  BuildContext context,
  CrmRow file,
  _Scope? scope,
  VoidCallback onUnavailable,
) {
  final page = _AttachmentPreviewPage(file: file, onUnavailable: onUnavailable);
  if (scope != null) return scope.open<void>(context, page);
  return Navigator.of(
    context,
  ).push<void>(MaterialPageRoute<void>(builder: (_) => page));
}

class _AttachmentThumb extends ConsumerStatefulWidget {
  const _AttachmentThumb({
    required this.file,
    required this.onUnavailable,
    this.scope,
  });
  final CrmRow file;
  final VoidCallback onUnavailable;
  final _Scope? scope;

  @override
  ConsumerState<_AttachmentThumb> createState() => _AttachmentThumbState();
}

class _AttachmentThumbState extends ConsumerState<_AttachmentThumb> {
  final cancel = CancelToken();
  late final Future<DownloadedAttachment> thumb = ref
      .read(repositoryProvider)
      .downloadAttachment(crmValue(widget.file, 'id'), cancelToken: cancel);

  @override
  void dispose() {
    cancel.cancel();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final name = crmValue(widget.file, 'filename');
    return Semantics(
      button: true,
      label: '查看图片 $name',
      child: SizedBox(
        width: 68,
        height: 68,
        child: PaperTap(
          onTap: () => _openAttachmentPreview(
            context,
            widget.file,
            widget.scope,
            widget.onUnavailable,
          ),
          fill: const Color(0xFFFFF9E8),
          border: PaperTokens.edge,
          radius: 15,
          padding: const EdgeInsets.all(2),
          child: ClipRRect(
            borderRadius: BorderRadius.circular(12),
            child: FutureBuilder<DownloadedAttachment>(
              future: thumb,
              builder: (_, snapshot) {
                if (snapshot.hasData) {
                  return Image.memory(
                    snapshot.requireData.bytes,
                    fit: BoxFit.cover,
                    cacheWidth: 144,
                    errorBuilder: (_, _, _) =>
                        const Center(child: _FileGlyph('PNG')),
                  );
                }
                return Center(
                  child: snapshot.hasError
                      ? const _FileGlyph('PNG')
                      : const PaperSpinner(),
                );
              },
            ),
          ),
        ),
      ),
    );
  }
}

class _FollowupFileTile extends StatelessWidget {
  const _FollowupFileTile({
    required this.file,
    required this.onUnavailable,
    this.scope,
  });
  final CrmRow file;
  final VoidCallback onUnavailable;
  final _Scope? scope;

  @override
  Widget build(BuildContext context) {
    final name = crmValue(file, 'filename');
    final ext = _attachmentExt(name);
    return Semantics(
      button: true,
      label: '预览附件 $name',
      child: PaperTap(
        onTap: () =>
            _openAttachmentPreview(context, file, scope, onUnavailable),
        fill: const Color(0xFFFFF9E8),
        border: PaperTokens.edge,
        radius: 15,
        padding: const EdgeInsets.symmetric(horizontal: 9, vertical: 8),
        child: Row(
          spacing: 9,
          children: [
            _FileGlyph(ext),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    name.isEmpty ? '未命名附件' : name,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: PaperTokens.text(13, true),
                  ),
                  if (ext.isNotEmpty)
                    Padding(
                      padding: const EdgeInsets.only(top: 2),
                      child: Text(
                        ext,
                        style: PaperTokens.text(12, false, PaperTokens.muted),
                      ),
                    ),
                ],
              ),
            ),
            const PaperIcon(PaperGlyph.arrow, size: 16),
          ],
        ),
      ),
    );
  }
}

Widget followupFileView(CrmRow file, {required VoidCallback onUnavailable}) =>
    Padding(
      padding: const EdgeInsets.only(top: 10),
      child: _FollowupFileTile(file: file, onUnavailable: onUnavailable),
    );

class _AttachmentPreviewPage extends ConsumerStatefulWidget {
  const _AttachmentPreviewPage({
    required this.file,
    required this.onUnavailable,
  });
  final CrmRow file;
  final VoidCallback onUnavailable;

  @override
  ConsumerState<_AttachmentPreviewPage> createState() =>
      _AttachmentPreviewPageState();
}

class _AttachmentPreviewPageState
    extends ConsumerState<_AttachmentPreviewPage> {
  CrmRow? data;
  Object? failure;
  bool loading = true, downloading = false;
  String? status;
  CancelToken? downloadToken;

  String get id => crmValue(widget.file, 'id');
  String get name => crmValue(widget.file, 'filename');

  @override
  void initState() {
    super.initState();
    _load();
  }

  @override
  void dispose() {
    downloadToken?.cancel();
    super.dispose();
  }

  bool _unavailableFailure(Object error) =>
      error is ApiFailure &&
      [
        FailureKind.notFound,
        FailureKind.forbidden,
        FailureKind.unauthorized,
      ].contains(error.kind);

  void _unavailable() {
    if (!mounted) return;
    showAppNotice(context, '附件已不可访问，正在刷新。', NoticeTone.warning);
    if (ModalRoute.of(context)?.isCurrent == true) {
      Navigator.of(context).maybePop();
    }
    widget.onUnavailable();
  }

  Future<void> _load() async {
    setState(() {
      loading = true;
      failure = null;
    });
    try {
      final result = await ref.read(liveCrmApiProvider).previewAttachment(id);
      if (!mounted) return;
      setState(() {
        data = result;
        loading = false;
      });
    } catch (e) {
      if (!mounted) return;
      if (_unavailableFailure(e)) {
        setState(() => loading = false);
        _unavailable();
        return;
      }
      setState(() {
        failure = e;
        loading = false;
      });
    }
  }

  Future<void> _download() async {
    if (downloading) return;
    final epoch = ref.read(sessionEpochProvider);
    final cancellation = CancelToken();
    downloadToken?.cancel();
    downloadToken = cancellation;
    setState(() {
      downloading = true;
      status = null;
    });
    try {
      final file = await ref
          .read(repositoryProvider)
          .downloadAttachment(id, cancelToken: cancellation);
      if (!mounted ||
          cancellation.isCancelled ||
          epoch != ref.read(sessionEpochProvider)) {
        return;
      }
      final saved = await ref.read(attachmentSaverProvider)(
        file.name,
        file.bytes,
      );
      if (!mounted || epoch != ref.read(sessionEpochProvider)) return;
      setState(() => status = null);
      showAppNotice(
        context,
        saved == null ? '已取消保存' : '附件已保存',
        saved == null ? NoticeTone.info : NoticeTone.success,
      );
    } catch (e) {
      if (!mounted || cancellation.isCancelled) return;
      if (_unavailableFailure(e)) {
        _unavailable();
      } else {
        setState(() => status = _error(e));
      }
    } finally {
      if (mounted) setState(() => downloading = false);
    }
  }

  String get _displayName {
    final current = name.isNotEmpty
        ? name
        : crmValue(data ?? const {}, 'filename');
    return current.isEmpty ? '附件' : current;
  }

  @override
  Widget build(BuildContext context) => CrmFrame(
    title: '附件预览',
    subtitle: _displayName,
    back: () => Navigator.of(context).maybePop(),
    backLabel: '返回',
    dock: CrmButton(
      downloading ? '正在保存…' : '下载到本地',
      downloading ? null : _download,
      primary: true,
    ),
    body: Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      spacing: 12,
      children: [
        if (status != null) crmHint(status!, error: true),
        if (loading)
          const Padding(
            padding: EdgeInsets.only(top: 24),
            child: PaperFeedback(PaperState.loading, '正在加载预览'),
          )
        else if (failure != null)
          PaperFeedback(
            PaperState.error,
            _error(failure),
            action: '重新加载',
            onTap: () {
              _load();
            },
          )
        else if (data != null)
          _preview(data!),
      ],
    ),
  );

  Widget _preview(CrmRow value) {
    if (value['previewAvailable'] != true) {
      final message = crmValue(value, 'message');
      return PaperCard(
        padding: const EdgeInsets.symmetric(horizontal: 20, vertical: 30),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.center,
          spacing: 10,
          children: [
            const _FileGlyph('FILE'),
            Text('暂不支持应用内预览', style: PaperTokens.text(16, true)),
            Text(
              message.isEmpty ? '可下载到本地查看' : message,
              textAlign: TextAlign.center,
              style: PaperTokens.text(
                13,
                false,
                PaperTokens.muted,
              ).copyWith(height: 1.6),
            ),
          ],
        ),
      );
    }
    final notice = crmValue(value, 'notice');
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      spacing: 12,
      children: [
        if (notice.isNotEmpty) crmHint(notice),
        switch (crmValue(value, 'kind')) {
          'IMAGE' => _imagePages(value, zoom: true),
          'PDF' => _imagePages(value, zoom: false),
          'WORD' => _word(value),
          'SHEET' => _sheet(value),
          'TEXT' => _text(value),
          _ => PaperCard(child: Text('暂不支持应用内预览', style: PaperTokens.text(14))),
        },
      ],
    );
  }

  Widget _imagePages(CrmRow value, {required bool zoom}) {
    final pages = crmRows(value['pages']);
    if (pages.isEmpty) return crmHint('没有可预览的页面');
    final total = value['totalPages'];
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      spacing: 12,
      children: [
        for (final (index, page) in pages.indexed)
          _imagePage(
            page['image'],
            zoom: zoom,
            badge: total == null ? '' : '${page['page'] ?? index + 1} / $total',
          ),
      ],
    );
  }

  Widget _imagePage(Object? source, {required bool zoom, String badge = ''}) {
    final bytes = _decodeImage(source);
    if (bytes == null) {
      return PaperCard(child: crmHint('页面无法显示，请下载到本地查看'));
    }
    final image = Image.memory(
      bytes,
      fit: BoxFit.contain,
      errorBuilder: (_, _, _) => Padding(
        padding: const EdgeInsets.all(16),
        child: crmHint('图片无法显示，请下载到本地查看'),
      ),
    );
    return Stack(
      clipBehavior: Clip.none,
      children: [
        Container(
          padding: EdgeInsets.all(zoom ? 8 : 6),
          decoration: BoxDecoration(
            color: zoom ? const Color(0xFFEAE3D5) : const Color(0xFFF4EFE4),
            borderRadius: BorderRadius.circular(18),
            border: Border.all(color: PaperTokens.edge),
            boxShadow: const [
              BoxShadow(
                color: Color(0x0D5F471B),
                blurRadius: 12,
                offset: Offset(0, 4),
              ),
            ],
          ),
          child: ClipRRect(
            borderRadius: BorderRadius.circular(12),
            child: ColoredBox(
              color: zoom ? const Color(0xFFE6DFD1) : Colors.white,
              child: zoom
                  ? ConstrainedBox(
                      constraints: const BoxConstraints(maxHeight: 540),
                      child: Center(
                        child: InteractiveViewer(
                          minScale: 1,
                          maxScale: 5,
                          boundaryMargin: const EdgeInsets.all(28),
                          child: image,
                        ),
                      ),
                    )
                  : image,
            ),
          ),
        ),
        if (badge.isNotEmpty)
          Positioned(
            right: 14,
            top: 14,
            child: Container(
              padding: const EdgeInsets.symmetric(horizontal: 9, vertical: 4),
              decoration: BoxDecoration(
                color: const Color(0xB32C2518),
                borderRadius: BorderRadius.circular(999),
              ),
              child: Text(
                badge,
                style: PaperTokens.text(11, true, Colors.white),
              ),
            ),
          ),
      ],
    );
  }

  Widget _word(CrmRow value) {
    final blocks = crmRows(value['blocks']);
    final children = <Widget>[];
    for (final block in blocks) {
      if (block['type'] == 'table') {
        children.add(_previewTable(_stringRows(block['rows'])));
      } else {
        final text = crmValue(block, 'text');
        if (text.isEmpty) continue;
        children.add(
          Text(
            text,
            style: block['type'] == 'heading'
                ? PaperTokens.text(17, true)
                : PaperTokens.text(14).copyWith(height: 1.7),
          ),
        );
      }
    }
    if (children.isEmpty) return crmHint('文档没有可展示内容');
    return PaperCard(
      padding: const EdgeInsets.fromLTRB(18, 20, 18, 22),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        spacing: 12,
        children: children,
      ),
    );
  }

  Widget _sheet(CrmRow value) {
    final sheets = crmRows(value['sheets']);
    if (sheets.isEmpty) return crmHint('表格没有可展示内容');
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      spacing: 12,
      children: [
        for (final sheet in sheets) ...[
          crmSmall(
            crmValue(sheet, 'name').isEmpty ? '工作表' : crmValue(sheet, 'name'),
          ),
          PaperCard(
            padding: const EdgeInsets.all(10),
            child: _previewTable(_stringRows(sheet['rows'])),
          ),
        ],
      ],
    );
  }

  Widget _text(CrmRow value) => PaperCard(
    child: SelectableText(
      crmValue(value, 'text'),
      style: PaperTokens.text(14).copyWith(height: 1.65),
    ),
  );
}

List<List<String>> _stringRows(Object? raw) {
  if (raw is! List) return const [];
  return [
    for (final row in raw)
      if (row is List) [for (final cell in row) '$cell'] else <String>[],
  ];
}

Widget _previewTable(List<List<String>> rows) {
  if (rows.isEmpty) return crmHint('空表');
  final columns = rows.fold<int>(
    0,
    (max, row) => row.length > max ? row.length : max,
  );
  if (columns == 0) return crmHint('空表');
  return SingleChildScrollView(
    scrollDirection: Axis.horizontal,
    child: ClipRRect(
      borderRadius: BorderRadius.circular(8),
      child: Table(
        defaultColumnWidth: const IntrinsicColumnWidth(),
        border: TableBorder.all(color: PaperTokens.edge),
        children: [
          for (final row in rows)
            TableRow(
              children: [
                for (var column = 0; column < columns; column++)
                  Container(
                    constraints: const BoxConstraints(
                      minWidth: 64,
                      maxWidth: 220,
                    ),
                    padding: const EdgeInsets.symmetric(
                      horizontal: 10,
                      vertical: 8,
                    ),
                    child: Text(
                      column < row.length ? row[column] : '',
                      style: PaperTokens.text(13),
                    ),
                  ),
              ],
            ),
        ],
      ),
    ),
  );
}

Uint8List? _decodeImage(Object? source) {
  if (source is! String) return null;
  final comma = source.indexOf(',');
  if (comma < 0) return null;
  try {
    return base64Decode(source.substring(comma + 1));
  } catch (_) {
    return null;
  }
}
