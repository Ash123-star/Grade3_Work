import '../calendar/calendar_schedule.dart';
import 'dart:async';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:pandora_mobile/shared/widgets/cute_components.dart';
import 'package:pandora_mobile/core/state/providers.dart';
import 'package:pandora_mobile/core/state/local_state.dart';
import 'package:pandora_mobile/data/local/draft_store.dart';
import 'package:pandora_mobile/core/config.dart';
import 'package:pandora_mobile/core/errors/api_failure.dart';
import 'package:pandora_mobile/data/models/models.dart';
import 'package:pandora_mobile/data/models/log_edit_window.dart';
import 'package:pandora_mobile/data/models/task_display.dart';
import 'package:pandora_mobile/shared/widgets.dart';
import 'package:pandora_mobile/shared/widgets/paper_layout.dart';
import 'package:pandora_mobile/theme/app_theme.dart';
import 'package:pandora_mobile/shared/assets/generated_assets.dart';
import 'package:pandora_mobile/shared/widgets/attachment_widgets.dart';
import 'package:pandora_mobile/data/models/attachments.dart';
import 'package:pandora_mobile/data/models/diary_task_links.dart';
import 'package:pandora_mobile/shared/widgets/diary_task_links.dart';
import 'package:pandora_mobile/shared/pickers/premium_pickers.dart';
import 'package:pandora_mobile/shared/pickers/task_label_selector.dart';
import 'package:pandora_mobile/shared/pickers/organization_directory.dart';
import 'package:pandora_mobile/theme/home_paper_theme.dart';
import 'catalog.dart';

class FormPage extends ConsumerStatefulWidget {
  const FormPage(
    this.kind, {
    super.key,
    this.id,
    this.source,
    this.version = 1,
    this.restoreDiaryDraft = false,
    this.initialBusinessDate,
    this.scheduleConstraints,
  });
  final String kind;
  final String? id, source;
  final int version;
  final bool restoreDiaryDraft;
  final String? initialBusinessDate;
  final Map<String, dynamic>? scheduleConstraints;
  @override
  ConsumerState<FormPage> createState() => _FormPageState();
}

class _FormPageState extends ConsumerState<FormPage> {
  final form = GlobalKey<FormState>();
  final controllers = <String, TextEditingController>{};
  final passwordFocus = <String, FocusNode>{};
  final visiblePasswords = <String>{};
  late final ScreenSpec spec;
  final String idem = DateTime.now().microsecondsSinceEpoch.toString();
  Timer? timer;
  Timer? windowTimer;
  bool busy = false, saved = false, submitted = false, loadingExisting = false;
  bool loadFailed = false, conflict = false;
  DateTime? savedAt;
  late DateTime businessDate;
  late final String accountId;
  late final DraftStore draftStore;
  int editGeneration = 0;
  bool draftRestoring = false;
  Future<void> saveQueue = Future.value();
  String? error;
  String? selectedOwner;
  String? selectedDepartment;
  final collaborators = <String, Record>{};
  final participants = <String, Record>{};
  List<UploadedAttachment> uploadedAttachments = [];
  bool attachmentsReady = true;
  DateTime? calendarSeed;
  CalendarConstraints? calendarConstraints;
  String? calendarSeedError;
  late final int calendarEpoch;
  DateTime? deadline;
  DateTime? startAt;
  int? loadedVersion;
  String? serverDraftId;
  Record? original;
  bool get log => widget.kind == 'log-edit';
  bool get document => log || widget.kind == 'log-revise';
  bool get windowOpen =>
      !document ||
      original == null ||
      LogEditWindow(original!).canEditAt(DateTime.now());
  DraftLocation get draftLocation => log
      ? DraftLocation.diary(accountId, businessDate)
      : DraftLocation.revision(
          accountId,
          widget.id!,
          loadedVersion ?? widget.version,
        );
  @override
  void initState() {
    super.initState();
    spec = screens[widget.kind]!;
    businessDate = ref.read(logDateProvider);
    accountId = ref.read(sessionProvider).id;
    calendarEpoch = ref.read(sessionEpochProvider);
    if (widget.initialBusinessDate != null) {
      try {
        if (widget.kind != 'dispatch' || widget.id != null) {
          throw const FormatException('日期只用于新建任务');
        }
        calendarSeed = parseBusinessDate(widget.initialBusinessDate!);
        calendarConstraints = CalendarConstraints.parse(
          widget.scheduleConstraints,
        );
        if (!calendarConstraints!.contains(calendarSeed!)) {
          throw const FormatException('所选日期超出排期范围，请返回月历刷新');
        }
      } catch (e) {
        calendarSeedError = '$e';
      }
    }
    if (document) draftStore = ref.read(draftStoreProvider);
    for (final field in spec.fields) {
      controllers[field] = TextEditingController();
      if (field.contains('密码')) passwordFocus[field] = FocusNode();
    }
    if (log && widget.restoreDiaryDraft) restore();
    if (widget.id != null ||
        widget.source != null ||
        widget.kind == 'profile-edit') {
      loadExisting();
    }
    if (document) {
      windowTimer = Timer.periodic(const Duration(seconds: 1), (_) {
        if (mounted && !windowOpen) setState(() {});
      });
    }
  }

  Future<void> loadExisting({bool reload = false}) async {
    loadingExisting = true;
    loadFailed = false;
    try {
      if (widget.kind == 'note') {
        final target = PrivateNoteTarget.parse(widget.id ?? '');
        if (target == null) {
          throw const ApiFailure(FailureKind.validation, '请从对应详情进入私人备注');
        }
        if (target.accountId != accountId) {
          throw const ApiFailure(FailureKind.forbidden, '仅本人可以读取私人备注');
        }
      }
      final resource = widget.source != null
          ? 'ai-maps'
          : widget.kind == 'note'
          ? 'private-notes'
          : widget.kind == 'comment'
          ? 'logs'
          : spec.resource;
      final item = await ref
          .read(repositoryProvider)
          .detail(
            resource,
            widget.source ??
                widget.id ??
                serverDraftId ??
                ref.read(sessionProvider).id,
          );
      if (!mounted || ref.read(sessionProvider).id != accountId) return;
      original = item;
      loadedVersion = item.version;
      if (widget.kind == 'profile-edit') {
        controllers['姓名']!.text = item.fields['姓名']?.toString() ?? item.title;
      }
      if (!reload &&
          widget.id != null &&
          widget.kind != 'note' &&
          item.version != widget.version) {
        conflict = true;
        loadFailed = true;
        setState(() => error = '版本已更新，请明确重新读取后再编辑；本机草稿不会自动覆盖新版本');
        return;
      }
      if (document) {
        businessDate =
            DateTime.tryParse('${item.fields['businessDate']}') ?? businessDate;
      }
      for (final entry in controllers.entries) {
        if (widget.kind != 'profile-edit' || entry.key != '姓名') {
          entry.value.text = entry.key == '关联任务'
              ? DiaryTaskLinks.encode(
                  item.fields['taskIds'] ?? item.fields[entry.key],
                )
              : '${item.fields[entry.key] ?? ''}';
        }
      }
      for (final title in ['标题', '任务名称']) {
        if (controllers.containsKey(title)) {
          controllers[title]!.text = item.title;
        }
      }
      if (controllers.containsKey('任务内容')) {
        controllers['任务内容']!.text =
            '${item.fields['任务内容'] ?? item.fields['body'] ?? ''}';
      }
      if (controllers.containsKey('内容')) {
        controllers['内容']!.text =
            '${item.fields['内容'] ?? item.fields['body'] ?? ''}';
      }
      if (controllers.containsKey('个人介绍')) {
        controllers['个人介绍']!.text =
            '${item.fields['个人介绍'] ?? item.fields['body'] ?? ''}';
      }
      selectedOwner = item.ownerId;
      final participantValues =
          item.fields['participantIds'] ?? item.fields['participant_ids'];
      final participantNames = taskParticipantNames(item.fields);
      if (participantValues is List) {
        for (final (index, value) in participantValues.indexed) {
          final id = '$value'.trim();
          if (id.isNotEmpty) {
            final name = index < participantNames.length
                ? participantNames[index]
                : '成员姓名未提供';
            participants[id] = Record(id: id, title: name);
          }
        }
      }
      if (controllers.containsKey('标签')) {
        final rawLabels = item.fields['labelIds'] ?? item.fields['label_ids'];
        if (rawLabels is List) {
          controllers['标签']!.text = rawLabels.map((id) => '$id').join(',');
        } else {
          controllers['标签']!.text =
              '${item.fields['tagId'] ?? item.fields['tag_id'] ?? item.fields['标签'] ?? ''}';
        }
      }
      startAt = DateTime.tryParse(
        '${item.fields['startAt'] ?? item.fields['start_at']}',
      );
      deadline = DateTime.tryParse('${item.fields['deadline']}');
      if (controllers.containsKey('开始时间') && startAt != null) {
        controllers['开始时间']!.text = startAt!.toLocal().toString().substring(
          0,
          16,
        );
      }
      if (controllers.containsKey('截止时间') && deadline != null) {
        controllers['截止时间']!.text = deadline!.toLocal().toString().substring(
          0,
          16,
        );
      }
      if (document && !reload) await restore();
      if (reload) {
        saved = false;
        savedAt = null;
        conflict = false;
        error = null;
      }
      setState(() {});
    } catch (e) {
      // An absent own note is an empty editor, not a failed record load.
      loadFailed =
          !(widget.kind == 'note' &&
              e is ApiFailure &&
              e.kind == FailureKind.notFound);
      if (mounted && loadFailed) setState(() => error = '$e');
    } finally {
      if (mounted) setState(() => loadingExisting = false);
    }
  }

  Future<void> restore() async {
    draftRestoring = true;
    final generation = editGeneration;
    try {
      var draft = await draftStore.read(draftLocation);
      if (draft == null &&
          widget.kind == 'log-revise' &&
          widget.restoreDiaryDraft &&
          original?.ownerId == accountId) {
        final diary = await draftStore.read(
          DraftLocation.diary(accountId, businessDate),
        );
        if (diary?.serverId == widget.id &&
            diary?.serverVersion == widget.version) {
          draft = diary;
        }
      }
      if (!mounted ||
          ref.read(sessionProvider).id != accountId ||
          generation != editGeneration ||
          draft == null) {
        return;
      }
      for (final entry in controllers.entries) {
        if (draft.fields.containsKey(entry.key)) {
          entry.value.text = draft.fields[entry.key]!;
        }
      }
      if (log && draft.serverId != null) {
        if (original != null &&
            (original!.id != draft.serverId ||
                original!.version != draft.serverVersion)) {
          conflict = true;
          error = '服务器草稿版本已变化，本机输入已保留，请明确重新读取';
        } else {
          serverDraftId = draft.serverId;
          loadedVersion = draft.serverVersion;
        }
      }
      savedAt = draft.savedAt;
      setState(() => saved = true);
    } catch (e) {
      if (mounted) setState(() => error = '草稿读取失败：$e');
    } finally {
      if (mounted) setState(() => draftRestoring = false);
    }
  }

  Future<void> persist(
    LocalDraft draft,
    DraftLocation location,
    int generation,
  ) async {
    await draftStore.write(location, draft);
    if (mounted &&
        ref.read(sessionProvider).id == accountId &&
        generation == editGeneration) {
      setState(() {
        saved = true;
        savedAt = draft.savedAt;
        if (error?.startsWith('草稿保存失败') == true ||
            error?.startsWith('草稿读取失败') == true) {
          error = null;
        }
      });
    }
  }

  Future<void> saveDraft({bool notify = false}) async {
    if (loadingExisting || draftRestoring || submitted) return;
    timer?.cancel();
    if (notify && AppConfig.mock && log && windowOpen) {
      try {
        final record = await ref
            .read(repositoryProvider)
            .execute(
              'logs',
              Command('save-draft', {
                for (final e in controllers.entries) e.key: e.value.text,
                'title': controllers['今日工作']!.text.trim().isEmpty
                    ? '未命名日志草稿'
                    : controllers['今日工作']!.text.trim().split('\n').first,
                'businessDate': businessDate.toIso8601String().split('T').first,
                if (serverDraftId != null || widget.id != null)
                  'id': serverDraftId ?? widget.id,
              }, version: loadedVersion),
            );
        serverDraftId = record.id;
        loadedVersion = record.version;
        refreshBusiness(ref);
      } catch (e) {
        if (mounted) setState(() => error = '$e');
        return;
      }
    }
    final snapshot = {for (final e in controllers.entries) e.key: e.value.text};
    final location = draftLocation, generation = editGeneration;
    final draft = LocalDraft(
      fields: snapshot,
      savedAt: DateTime.now(),
      serverId: log ? serverDraftId : null,
      serverVersion: log ? loadedVersion : null,
    );
    saveQueue = saveQueue
        .catchError((Object _) {})
        .then((_) => persist(draft, location, generation));
    try {
      await saveQueue;
      if (mounted && ref.read(sessionProvider).id == accountId) {
        ref.invalidate(todayDraftProvider(accountId));
        if (notify) notice(context, '草稿已加密保存到此设备', success: true);
      }
    } catch (e) {
      if (mounted) setState(() => error = '草稿保存失败，内容仍在编辑器中：$e');
    }
  }

  void autoSave() {
    if (!document) return;
    editGeneration++;
    timer?.cancel();
    setState(() => saved = false);
    timer = Timer(const Duration(milliseconds: 600), saveDraft);
  }

  @override
  void dispose() {
    timer?.cancel();
    windowTimer?.cancel();
    if (document &&
        !submitted &&
        !saved &&
        controllers.values.any((c) => c.text.isNotEmpty)) {
      final snapshot = {
            for (final e in controllers.entries) e.key: e.value.text,
          },
          location = draftLocation,
          generation = editGeneration;
      final draft = LocalDraft(
        fields: snapshot,
        savedAt: DateTime.now(),
        serverId: log ? serverDraftId : null,
        serverVersion: log ? loadedVersion : null,
      );
      unawaited(
        saveQueue
            .catchError((Object _) {})
            .then((_) => persist(draft, location, generation))
            .catchError((Object _) {}),
      );
    }
    for (final c in controllers.values) {
      c.dispose();
    }
    for (final focus in passwordFocus.values) {
      focus.dispose();
    }
    super.dispose();
  }

  bool requiredField(String field) =>
      !(widget.kind == 'dispatch' && field == '开始时间') &&
      [
        '任务名称',
        '标题',
        '账号',
        '密码',
        '手机号',
        '部门',
        '参与人',
        '开始时间',
        '截止时间',
        '今日工作',
        '成果说明',
        '问题描述',
        '验收意见',
        '驳回原因',
        '变更理由',
        '修改理由',
        '撤回原因',
        '原密码',
        '新密码',
        '确认密码',
        '名称',
        '员工',
        '停用理由',
      ].contains(field);
  String? validate(String field, String? value) {
    if (requiredField(field) && (value ?? '').trim().isEmpty) {
      return '请填写$field';
    }
    if (field == '手机号' && !RegExp(r'^1\d{10}$').hasMatch(value ?? '')) {
      return '请输入11位手机号';
    }
    if (field.contains('密码') &&
        (value ?? '').length <
            (!AppConfig.mock && widget.kind != 'login' && field != '原密码'
                ? 12
                : 8)) {
      return !AppConfig.mock && widget.kind != 'login' && field != '原密码'
          ? '密码至少12个字符'
          : '密码至少8位';
    }
    if (field == '截止时间' &&
        deadline != null &&
        !deadline!.isAfter(DateTime.now())) {
      return '截止时间必须晚于当前时间';
    }
    if (field == '截止时间' &&
        startAt != null &&
        deadline != null &&
        !deadline!.isAfter(startAt!)) {
      return '截止时间必须晚于开始时间';
    }
    if (field == '确认密码' && value != controllers['新密码']?.text) return '两次密码不一致';
    if (field == '工时' &&
        (value ?? '').isNotEmpty &&
        (double.tryParse(value!) == null ||
            !double.parse(value).isFinite ||
            double.parse(value) < 0 ||
            double.parse(value) > 24)) {
      return '工时应在0到24之间';
    }
    return null;
  }

  Future<void> selectPerson(String field) async {
    final session = ref.read(sessionProvider);
    final epoch = ref.read(sessionEpochProvider);
    final multiple = field == '参与人';
    final result = await showTuantuanBottomSheet<Object>(
      context: context,
      isScrollControlled: true,
      builder: (_) => PersonPicker(
        dispatch: ['dispatch', 'transfer', 'ai-draft'].contains(widget.kind),
        proposal:
            taskProposalsEnabled &&
            widget.kind == 'dispatch' &&
            widget.id == null,
        multiSelect: multiple,
        initialSelected: multiple ? participants.values.toList() : const [],
      ),
    );
    if (result != null &&
        mounted &&
        ref.read(sessionProvider).id == accountId &&
        ref.read(sessionProvider).token == session.token &&
        ref.read(sessionEpochProvider) == epoch) {
      setState(() {
        if (multiple && result is List<Record>) {
          participants
            ..clear()
            ..addEntries(result.map((person) => MapEntry(person.id, person)));
          controllers[field]!.text = participants.values
              .map((p) => p.title)
              .join('、');
        } else if (result is Record && field == '协作人') {
          if (result.id != selectedOwner) collaborators[result.id] = result;
          controllers[field]!.text = collaborators.values
              .map((p) => p.title)
              .join('、');
        } else if (result is Record) {
          controllers[field]!.text = result.title;
          if (field == '主负责人') {
            selectedOwner = result.id;
            collaborators.remove(result.id);
            controllers['协作人']?.text = collaborators.values
                .map((p) => p.title)
                .join('、');
          }
        }
      });
    }
  }

  IconData _taskFieldIcon(String label) => switch (label) {
    '任务名称' => Icons.title_rounded,
    '任务内容' => Icons.notes_rounded,
    '标签' => Icons.sell_outlined,
    '开始时间' => Icons.play_circle_outline_rounded,
    '截止时间' => Icons.event_outlined,
    '参与人' => Icons.group_outlined,
    '附件' => Icons.attach_file_rounded,
    _ => Icons.tune_rounded,
  };

  Future<void> pickTaskDate(String label) async {
    final current = label == '开始时间' ? startAt : deadline;
    final calendar = widget.initialBusinessDate != null;
    if (calendarSeedError != null) {
      setState(() => error = calendarSeedError);
      return;
    }
    final seed = calendar
        ? (current == null ? calendarSeed! : shanghaiWallTime(current))
        : current ?? DateTime.now().add(const Duration(days: 1));
    if (calendar && !calendarConstraints!.contains(seed)) {
      setState(() => error = '所选日期已超出范围，请返回月历刷新');
      return;
    }
    final picked = await showPremiumDateTimePicker(
      context,
      initial: seed,
      firstDate: calendar
          ? calendarConstraints!.min
          : DateTime.now().subtract(const Duration(days: 1)),
      lastDate: calendar ? calendarConstraints!.max : null,
      title: label,
    );
    if (picked == null ||
        !mounted ||
        calendar && ref.read(sessionEpochProvider) != calendarEpoch) {
      return;
    }
    final value = calendar
        ? DateTime.utc(
            picked.year,
            picked.month,
            picked.day,
            picked.hour,
            picked.minute,
          ).subtract(const Duration(hours: 8))
        : picked;
    setState(() {
      if (label == '开始时间') {
        startAt = value;
      } else {
        deadline = value;
      }
      controllers[label]!.text =
          '${businessDateText(picked)} ${TimeOfDay.fromDateTime(picked).format(context)}';
    });
  }

  /// 市面通用写法：必填字段在名称前加红色星号，未标注即为选填。
  Widget _taskLabel(String label) {
    final required = requiredField(label);
    return Text.rich(
      TextSpan(
        children: [
          if (required)
            TextSpan(
              text: '* ',
              style: TextStyle(
                color: Theme.of(context).colorScheme.error,
                fontWeight: FontWeight.w700,
              ),
            ),
          TextSpan(text: label),
        ],
      ),
      style: const TextStyle(
        fontSize: 14,
        fontWeight: FontWeight.w700,
        color: SunnyPalette.ink,
      ),
    );
  }

  Widget _taskRow(String label, Widget value, {bool topAligned = false}) =>
      Padding(
        key: ValueKey('dispatch-field:$label'),
        padding: const EdgeInsets.symmetric(vertical: 8),
        child: Row(
          crossAxisAlignment: topAligned
              ? CrossAxisAlignment.start
              : CrossAxisAlignment.center,
          children: [
            TuantuanIconTile(
              icon: label == '任务内容'
                  ? 'log'
                  : label == '参与人'
                  ? 'members'
                  : 'task',
              color: SunnyPalette.orange,
              size: 38,
            ),
            const SizedBox(width: 12),
            SizedBox(
              width: 72,
              child: ConstrainedBox(
                constraints: const BoxConstraints(minHeight: 38),
                child: Align(
                  alignment: Alignment.centerLeft,
                  child: _taskLabel(label),
                ),
              ),
            ),
            const SizedBox(width: 8),
            Expanded(child: value),
          ],
        ),
      );

  Widget _taskField(String label) {
    final controller = controllers[label]!;
    final icon = _taskFieldIcon(label);
    final textStyle = const TextStyle(fontSize: 15, height: 1.45);
    if (label == '参与人') {
      return FormField<void>(
        validator: (_) => participants.isEmpty ? '至少选择一名参与人' : null,
        builder: (state) => _taskRow(
          label,
          Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Wrap(
                spacing: 6,
                runSpacing: 6,
                children: [
                  for (final person in participants.values)
                    InputChip(
                      avatar: CircleAvatar(
                        radius: 11,
                        backgroundColor: SunnyPalette.primaryContainer,
                        child: Text(
                          person.title.isEmpty
                              ? '人'
                              : person.title.substring(0, 1),
                          style: const TextStyle(fontSize: 11),
                        ),
                      ),
                      label: Text(person.title),
                      onDeleted: busy
                          ? null
                          : () => setState(() {
                              participants.remove(person.id);
                              controller.text = participants.values
                                  .map((p) => p.title)
                                  .join('、');
                              state.didChange(null);
                            }),
                    ),
                  ActionChip(
                    avatar: const Icon(Icons.add, size: 18),
                    label: const Text('添加'),
                    onPressed: busy
                        ? null
                        : () async {
                            await selectPerson(label);
                            state.didChange(null);
                          },
                  ),
                ],
              ),
              if (state.hasError)
                Padding(
                  padding: const EdgeInsets.only(top: 4),
                  child: Text(
                    state.errorText!,
                    style: TextStyle(
                      color: Theme.of(context).colorScheme.error,
                      fontSize: 12,
                    ),
                  ),
                ),
            ],
          ),
          topAligned: true,
        ),
      );
    }
    if (label == '附件') {
      return _taskRow(
        label,
        Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            AttachmentEditor(
              key: ValueKey('$accountId:$label'),
              enabled: !busy && !loadingExisting && !loadFailed,
              onChanged: (selection) {
                if (!mounted || ref.read(sessionProvider).id != accountId) {
                  return;
                }
                setState(() {
                  uploadedAttachments = selection.files;
                  attachmentsReady = selection.ready;
                  controller.text = selection.files
                      .map((f) => f.name)
                      .join('、');
                });
              },
            ),
            if (controller.text.isNotEmpty)
              Text(controller.text, style: const TextStyle(fontSize: 12)),
          ],
        ),
        topAligned: true,
      );
    }
    if (label == '开始时间' || label == '截止时间') {
      return FormField<String>(
        initialValue: controller.text,
        validator: (_) => validate(label, controller.text),
        builder: (state) => Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            _taskRow(
              label,
              InkWell(
                borderRadius: BorderRadius.circular(8),
                onTap: busy ? null : () => pickTaskDate(label),
                child: Padding(
                  padding: const EdgeInsets.symmetric(vertical: 10),
                  child: Row(
                    children: [
                      Expanded(
                        child: Text(
                          controller.text.isEmpty ? '选择日期和时间' : controller.text,
                          style: controller.text.isEmpty
                              ? const TextStyle(
                                  color: CuteTokens.muted,
                                  fontSize: 14,
                                )
                              : textStyle,
                        ),
                      ),
                      Icon(icon, size: 20, color: CuteTokens.muted),
                    ],
                  ),
                ),
              ),
            ),
            if (state.hasError) _taskError(state.errorText!),
          ],
        ),
      );
    }
    if (label == '标签') {
      return _taskRow(label, _taskLabelField(controller), topAligned: true);
    }
    return _taskRow(
      label,
      TextFormField(
        controller: controller,
        maxLines: label == '任务内容' ? 4 : 1,
        style: textStyle,
        decoration: InputDecoration(
          hintText: label == '任务名称' ? '输入任务名称' : '补充任务说明',
          border: InputBorder.none,
          enabledBorder: InputBorder.none,
          focusedBorder: InputBorder.none,
          contentPadding: const EdgeInsets.symmetric(vertical: 8),
        ),
        validator: (value) => validate(label, value),
        onChanged: (_) => setState(() {}),
      ),
      topAligned: label == '任务内容',
    );
  }

  Widget _taskError(String message) => Padding(
    padding: const EdgeInsets.only(left: 88, top: 2),
    child: Text(
      message,
      style: TextStyle(
        color: Theme.of(context).colorScheme.error,
        fontSize: 12,
      ),
    ),
  );

  Widget _taskLabelField(TextEditingController controller) => TaskLabelSelector(
    controller: controller,
    enabled: !busy && !loadingExisting,
    historicalName: original == null ? null : taskTagLabel(original!.fields),
    onChanged: () => setState(() {}),
  );

  Widget field(String label) {
    if (widget.kind == 'dispatch') return _taskField(label);
    final controller = controllers[label]!;
    if (label == '标签') return _taskLabelField(controller);
    if (widget.kind == 'register' && label == '部门' && !AppConfig.mock) {
      return ref
          .watch(registrationDepartmentsProvider)
          .when(
            loading: () => const SunnyLoadingIndicator(),
            error: (e, _) => ErrorPanel(
              '无法加载注册部门：$e',
              retry: () => ref.invalidate(registrationDepartmentsProvider),
            ),
            data: (page) => PremiumDropdownField<String>(
              initialValue: page.items.any((r) => r.id == selectedDepartment)
                  ? selectedDepartment
                  : null,
              decoration: const InputDecoration(hintText: '请选择申请部门'),
              items: page.items
                  .map(
                    (r) => DropdownMenuItem(value: r.id, child: Text(r.title)),
                  )
                  .toList(),
              onChanged: (id) {
                selectedDepartment = id;
                controller.text = id ?? '';
              },
              validator: (id) => id == null ? '请选择申请部门' : null,
            ),
          );
    }
    final options = switch (label) {
      '部门' || '上级部门' => ['产品部', '市场部', '技术部'],
      '角色' => UserRole.values.map((r) => r.label).toList(),
      '展示受众' => ['本团队', '本部门', '全公司'],
      _ => <String>[],
    };
    if (options.isNotEmpty) {
      return PremiumDropdownField<String>(
        key: ValueKey('$label:${controller.text}'),
        initialValue: options.contains(controller.text)
            ? controller.text
            : null,
        decoration: InputDecoration(
          labelText: ['login', 'register'].contains(widget.kind) ? null : label,
          hintText: ['login', 'register'].contains(widget.kind)
              ? '请选择$label'
              : null,
        ),
        items: options
            .map((v) => DropdownMenuItem(value: v, child: Text(v)))
            .toList(),
        onChanged: (v) {
          controller.text = v ?? '';
        },
        validator: (v) => validate(label, v),
      );
    }
    if (label.startsWith('允许') || label.endsWith('需复核')) {
      return SwitchListTile(
        title: Text(label),
        value: controller.text == 'true',
        onChanged: (v) => setState(() => controller.text = '$v'),
      );
    }
    if (['附件', '头像'].contains(label)) {
      if (label == '附件' && !['dispatch', 'feedback'].contains(widget.kind)) {
        return const ListTile(
          contentPadding: EdgeInsets.zero,
          leading: Icon(Icons.info_outline),
          title: Text('附件关联暂不可用'),
          subtitle: Text('当前操作不支持附件关联。'),
        );
      }
      return Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          if (label == '头像')
            Row(
              children: [
                ProtectedAvatar(
                  name: controllers['姓名']?.text ?? '',
                  attachmentId:
                      uploadedAttachments.firstOrNull?.id ??
                      original?.fields['avatarAttachmentId'] as String?,
                ),
                const SizedBox(width: 12),
                const Expanded(child: Text('当前/候选头像 · 保存资料后生效')),
              ],
            ),
          AttachmentEditor(
            key: ValueKey('$accountId:$label'),
            avatar: label == '头像',
            enabled: !busy && !loadingExisting && !loadFailed,
            onChanged: (selection) {
              if (mounted && ref.read(sessionProvider).id == accountId) {
                setState(() {
                  uploadedAttachments = selection.files;
                  attachmentsReady = selection.ready;
                  controller.text = selection.files
                      .map((f) => f.name)
                      .join('、');
                });
              }
            },
          ),
        ],
      );
    }
    if (label == '参与人') {
      return Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          const Text('参与人 *'),
          const SizedBox(height: 8),
          Wrap(
            spacing: 8,
            runSpacing: 8,
            children: [
              for (final p in participants.values)
                InputChip(
                  label: Text(p.title),
                  onDeleted: busy
                      ? null
                      : () => setState(() {
                          participants.remove(p.id);
                          controller.text = participants.values
                              .map((p) => p.title)
                              .join('、');
                        }),
                ),
              ActionChip(
                avatar: const Icon(Icons.person_add_alt, size: 18),
                label: const Text('添加参与人'),
                onPressed: busy ? null : () => selectPerson(label),
              ),
            ],
          ),
          if (participants.isEmpty)
            const Padding(
              padding: EdgeInsets.only(top: 6),
              child: Text(
                '至少选择一名参与人',
                style: TextStyle(color: CuteTokens.muted),
              ),
            ),
        ],
      );
    }
    if (label == '协作人') {
      return Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          const Text('协作人（可选）'),
          Wrap(
            spacing: 8,
            children: [
              for (final p in collaborators.values)
                InputChip(
                  label: Text(p.title),
                  onDeleted: busy
                      ? null
                      : () => setState(() {
                          collaborators.remove(p.id);
                          controller.text = collaborators.values
                              .map((p) => p.title)
                              .join('、');
                        }),
                ),
              TextButton.icon(
                onPressed: busy ? null : () => selectPerson(label),
                icon: const Icon(Icons.person_add_alt),
                label: const Text('添加协作人'),
              ),
            ],
          ),
        ],
      );
    }
    if (label == '关联任务') {
      return DiaryTaskLinksEditor(
        value: controller.text,
        enabled:
            !busy &&
            !loadFailed &&
            !loadingExisting &&
            ref.watch(sessionProvider).id == accountId,
        onChanged: (value) {
          if (!mounted || busy || ref.read(sessionProvider).id != accountId) {
            return;
          }
          setState(() => controller.text = value);
          autoSave();
        },
      );
    }
    final person = ['主负责人', '协作人', '参与人', '员工', '直属上级'].contains(label);
    return TextFormField(
      controller: controller,
      focusNode: passwordFocus[label],
      enabled: ['login', 'register'].contains(widget.kind) ? !busy : null,
      autocorrect: !['login', 'register'].contains(widget.kind),
      enableSuggestions: !label.contains('密码'),
      autofillHints: ['login', 'register'].contains(widget.kind)
          ? label == '账号'
                ? const [AutofillHints.username]
                : label == '密码'
                ? [
                    widget.kind == 'register'
                        ? AutofillHints.newPassword
                        : AutofillHints.password,
                  ]
                : label == '手机号'
                ? const [AutofillHints.telephoneNumber]
                : null
          : null,
      textInputAction: widget.kind == 'login' && label == '密码'
          ? TextInputAction.done
          : null,
      onFieldSubmitted: widget.kind == 'login' && label == '密码'
          ? (_) {
              if (!busy) submit();
            }
          : null,
      decoration: InputDecoration(
        labelText: ['login', 'register'].contains(widget.kind)
            ? null
            : document
            ? null
            : '$label${requiredField(label) ? ' *' : ''}',
        hintText: ['login', 'register'].contains(widget.kind)
            ? '请输入$label'
            : document
            ? '填写$label'
            : null,
        filled: document ? false : null,
        border: document ? InputBorder.none : null,
        enabledBorder: document ? InputBorder.none : null,
        focusedBorder: document ? InputBorder.none : null,
        contentPadding: document
            ? const EdgeInsets.symmetric(vertical: 8)
            : null,
        suffixIcon: label.contains('密码')
            ? ValueListenableBuilder<TextEditingValue>(
                valueListenable: controller,
                builder: (context, value, _) => Row(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    if (value.text.isNotEmpty)
                      IconButton(
                        tooltip: '清空$label',
                        onPressed: busy
                            ? null
                            : () {
                                controller.clear();
                                passwordFocus[label]!.requestFocus();
                              },
                        icon: const Icon(Icons.close),
                      ),
                    IconButton(
                      tooltip: visiblePasswords.contains(label)
                          ? '隐藏密码'
                          : '显示密码',
                      onPressed: busy
                          ? null
                          : () {
                              final selection = controller.selection;
                              setState(
                                () => visiblePasswords.contains(label)
                                    ? visiblePasswords.remove(label)
                                    : visiblePasswords.add(label),
                              );
                              WidgetsBinding.instance.addPostFrameCallback((_) {
                                if (!mounted) return;
                                passwordFocus[label]!.requestFocus();
                                if (selection.isValid &&
                                    selection.end <= controller.text.length) {
                                  controller.selection = selection;
                                }
                              });
                            },
                      icon: Icon(
                        visiblePasswords.contains(label)
                            ? Icons.visibility_off_outlined
                            : Icons.visibility_outlined,
                      ),
                    ),
                  ],
                ),
              )
            : person
            ? const Icon(Icons.person_search_outlined)
            : label == '开始时间' || label == '截止时间'
            ? const Icon(Icons.calendar_today)
            : null,
      ),
      obscureText: label.contains('密码') && !visiblePasswords.contains(label),
      readOnly:
          person ||
          label == '开始时间' ||
          label == '截止时间' ||
          (widget.kind == 'profile-edit' && label == '姓名'),
      minLines: document && label == '今日工作' ? 2 : null,
      maxLines:
          [
            '内容',
            '任务内容',
            '今日工作',
            '明日计划',
            '成果说明',
            '备注',
            '个人介绍',
            '评语',
            '问题描述',
            '遇到的阻碍',
            '验收意见',
          ].contains(label)
          ? (document ? null : 4)
          : 1,
      keyboardType: label.contains('密码')
          ? TextInputType.visiblePassword
          : ['手机号', '工时', '排序位置'].contains(label)
          ? TextInputType.number
          : TextInputType.text,
      onChanged: (_) => autoSave(),
      validator: (value) => validate(label, value),
      onTap: person
          ? () => selectPerson(label)
          : label == '开始时间' || label == '截止时间'
          ? () async {
              final picked = await showPremiumDateTimePicker(
                context,
                initial: label == '开始时间' ? startAt : deadline,
                firstDate: DateTime.now().subtract(const Duration(days: 1)),
                title: label,
              );
              if (picked != null && mounted) {
                setState(() {
                  if (label == '开始时间') {
                    startAt = picked;
                  } else {
                    deadline = picked;
                  }
                  controller.text =
                      '${picked.year}-${picked.month.toString().padLeft(2, '0')}-${picked.day.toString().padLeft(2, '0')} ${TimeOfDay.fromDateTime(picked).format(context)}';
                });
              }
            }
          : null,
    );
  }

  Future<void> submit() async {
    if (widget.kind == 'feedback' && uploadedAttachments.length > 5) {
      setState(() => error = '成果反馈最多添加5个附件');
      return;
    }
    if (loadingExisting ||
        loadFailed ||
        conflict ||
        busy ||
        !attachmentsReady) {
      return;
    }
    if (widget.initialBusinessDate != null &&
        (calendarSeedError != null ||
            ref.read(sessionEpochProvider) != calendarEpoch)) {
      setState(() => error = calendarSeedError ?? '会话已变化，请重新进入月历创建');
      return;
    }
    if (!windowOpen) {
      setState(() => error = '日志提交已满24小时，已锁定');
      return;
    }
    if (!['login', 'register', 'password'].contains(widget.kind) &&
        (ref.read(sessionProvider).id != accountId ||
            !ref.read(sessionProvider).canReadBusiness)) {
      return;
    }
    if (widget.kind == 'register' &&
        !AppConfig.mock &&
        selectedDepartment == null) {
      setState(() => error = '请先加载并选择申请部门');
      return;
    }
    if (!form.currentState!.validate()) return;
    if (document) await saveDraft();
    if (!mounted || ref.read(sessionProvider).id != accountId) return;
    if (!mounted) return;
    if (['withdraw', 'disable'].contains(widget.kind)) {
      final yes = await showDialog<bool>(
        context: context,
        builder: (c) => TuantuanDialog(
          title: Text(spec.title),
          content: const Text('确认执行此操作？'),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(c, false),
              child: const Text('取消'),
            ),
            SunnyPrimaryButton(
              onPressed: () => Navigator.pop(c, true),
              child: const Text('确认'),
            ),
          ],
        ),
      );
      if (yes != true || !mounted) return;
    }
    setState(() {
      busy = true;
      error = null;
    });
    final values = <String, dynamic>{
      for (final e in controllers.entries) e.key: e.value.text,
      if (widget.id != null || serverDraftId != null)
        'id': serverDraftId ?? widget.id,
      if (widget.kind == 'profile-edit') 'id': ref.read(sessionProvider).id,
      if (widget.kind == 'profile-edit')
        'avatarAttachmentId':
            uploadedAttachments.firstOrNull?.id ??
            original?.fields['avatarAttachmentId'] ??
            '',
      if (['dispatch', 'feedback'].contains(widget.kind))
        'attachments': uploadedAttachments.map((f) => f.id).toList(),
      if (widget.kind == 'dispatch')
        'participantIds': participants.keys.toList(),
      if (widget.kind == 'dispatch')
        'labelIds': controllers['标签']!.text
            .split(',')
            .map((id) => id.trim())
            .where((id) => id.isNotEmpty)
            .toSet()
            .toList(),
      if (widget.id == null ||
          controllers.containsKey('任务名称') ||
          controllers.containsKey('标题'))
        'title':
            controllers['任务名称']?.text ??
            controllers['标题']?.text ??
            (log
                ? '${businessDate.toIso8601String().split('T').first} 工作日报'
                : spec.title),
      if (selectedOwner != null) 'ownerId': selectedOwner,
      if (selectedDepartment != null) 'departmentId': selectedDepartment,
      if (startAt != null) 'startAt': startAt!.toUtc().toIso8601String(),
      if (deadline != null) 'deadline': deadline!.toUtc().toIso8601String(),
      if (log) 'businessDate': businessDate.toIso8601String().split('T').first,
      if (controllers.containsKey('驳回原因')) 'reason': controllers['驳回原因']!.text,
    };
    try {
      final result = await ref
          .read(repositoryProvider)
          .execute(
            spec.resource,
            Command(
              spec.action,
              values,
              version:
                  log || widget.kind == 'note' || widget.kind == 'profile-edit'
                  ? loadedVersion
                  : widget.id == null
                  ? null
                  : (loadedVersion ?? widget.version),
              idempotencyKey: idem,
              scheduleRevision: calendarConstraints?.revision,
            ),
          );
      if (!mounted ||
          ref.read(sessionProvider).id != accountId ||
          widget.initialBusinessDate != null &&
              ref.read(sessionEpochProvider) != calendarEpoch) {
        return;
      }
      refreshBusiness(ref);
      ref.invalidate(todayDraftProvider(accountId));
      ref.invalidate(recordsProvider(spec.resource));
      ref.invalidate(datedRecordsProvider(spec.resource));
      if (widget.id != null) {
        ref.invalidate(itemProvider((spec.resource, widget.id!)));
      }
      if (!mounted) return;
      if (document) {
        submitted = true;
        timer?.cancel();
        await saveQueue.catchError((Object _) {});
        try {
          await draftStore.remove(draftLocation);
        } catch (cleanup) {
          if (mounted) notice(context, '$cleanup', tone: NoticeTone.error);
        }
        ref.invalidate(todayDraftProvider(accountId));
      }
      if (!mounted) return;
      if (widget.kind == 'login') {
        if (AppConfig.mock && result.fields['accessToken'] == null) {
          ref.read(sessionProvider.notifier).state = const Session();
          context.go('/dashboard');
        } else {
          final token = result.fields['accessToken'] as String?;
          if (token == null || token.isEmpty) throw StateError('登录响应缺少访问令牌');
          final session = Session.fromRecord(result);
          try {
            await ref.read(sessionStoreProvider).save(session);
            ref.read(sessionStorageErrorProvider.notifier).state = null;
          } catch (storage) {
            if (!mounted) return;
            ref.read(sessionStorageErrorProvider.notifier).state = '$storage';
            notice(context, '$storage', tone: NoticeTone.error);
          }
          if (!mounted || ref.read(sessionProvider).id != accountId) return;
          ref.read(sessionCheckProvider.notifier).state = null;
          ref.read(sessionProvider.notifier).state = session;
          context.go(
            session.mustChangePassword
                ? '/auth/password'
                : session.canReadBusiness
                ? '/dashboard'
                : '/auth/pending',
          );
        }
      } else if (widget.kind == 'register') {
        ref.read(sessionProvider.notifier).state = Session(
          id: result.id,
          name: controllers['账号']!.text,
          active: false,
          role: UserRole.employee,
          dispatch: false,
          status: 'PENDING',
          departmentId: selectedDepartment,
        );
        context.go('/auth/pending');
      } else if (widget.kind == 'password') {
        if (!AppConfig.mock && result.fields['reloginRequired'] != true) {
          throw const ApiFailure(FailureKind.server, '改密响应未确认，请重新登录确认账号状态');
        }
        try {
          await ref.read(sessionStoreProvider).clear();
        } catch (storage) {
          if (mounted) {
            ref.read(sessionStorageErrorProvider.notifier).state = '$storage';
          }
        }
        if (!mounted) return;
        ref.read(sessionCheckProvider.notifier).state = null;
        ref.read(sessionProvider.notifier).state = const Session(
          id: '',
          name: '',
          active: false,
          dispatch: false,
          role: UserRole.employee,
        );
        context.go('/auth/login');
        notice(context, '密码已修改，请使用新密码重新登录', success: true);
      } else {
        notice(
          context,
          widget.kind == 'dispatch' &&
                  (result.fields['status'] == 'PENDING' ||
                      result.fields['reviewState'] == '待审')
              ? '创建申请待审，审核通过后任务进入月历'
              : widget.kind == 'log-revise'
              ? '修订申请已提交，审核通过后生效'
              : AppConfig.mock
              ? '已保存'
              : '已提交',
          success: true,
        );
        if (context.canPop()) context.pop();
      }
    } catch (e) {
      if (log && e is DiarySubmitFailure) {
        serverDraftId = e.draftId;
        loadedVersion = e.draftVersion;
        await saveDraft();
      }
      conflict = e is ApiFailure && e.kind == FailureKind.conflict;
      if (mounted) setState(() => error = e.toString());
    }
    if (mounted) setState(() => busy = false);
  }

  Widget submitButton() => SunnyPrimaryButton(
    loading: busy,
    onPressed:
        busy ||
            submitted ||
            draftRestoring ||
            !attachmentsReady ||
            loadingExisting ||
            loadFailed ||
            conflict ||
            !windowOpen ||
            widget.kind == 'policy'
        ? null
        : submit,
    child: Text(
      loadingExisting
          ? '正在读取…'
          : widget.kind == 'policy'
          ? '当前规则'
          : widget.kind == 'login'
          ? '登录'
          : widget.kind == 'register'
          ? '申请加入团队'
          : error != null
          ? '重试提交'
          : document
          ? (!windowOpen
                ? '已满24小时 · 日志已锁定'
                : log
                ? '提交'
                : '提交修订申请')
          : spec.title,
    ),
  );
  Widget failure() => PaperSurface(
    color: Theme.of(context).colorScheme.errorContainer,
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(
          document ? '提交失败，内容已保留' : '操作未完成',
          style: TextStyle(
            fontWeight: FontWeight.w700,
            color: Theme.of(context).colorScheme.error,
          ),
        ),
        const SizedBox(height: 6),
        Text(
          error!,
          style: TextStyle(color: Theme.of(context).colorScheme.error),
        ),
        if ((conflict || loadFailed) &&
            (widget.id != null ||
                serverDraftId != null ||
                widget.kind == 'profile-edit'))
          TextButton(
            onPressed: loadingExisting
                ? null
                : () async {
                    final yes = await showDialog<bool>(
                      context: context,
                      builder: (c) => TuantuanDialog(
                        title: const Text('重新读取最新内容？'),
                        content: const Text(
                          '编辑区将替换为最新内容。本机已保存的草稿保留，不会自动提交或覆盖服务器。',
                        ),
                        actions: [
                          TextButton(
                            onPressed: () => Navigator.pop(c, false),
                            child: const Text('保留当前编辑'),
                          ),
                          SunnyPrimaryButton(
                            onPressed: () => Navigator.pop(c, true),
                            child: const Text('重新读取'),
                          ),
                        ],
                      ),
                    );
                    if (yes == true && mounted) {
                      if (document &&
                          controllers.values.any((c) => c.text.isNotEmpty)) {
                        await saveDraft();
                      }
                      if (mounted) {
                        setState(() => loadingExisting = true);
                        await loadExisting(reload: true);
                      }
                    }
                  },
            child: const Text('重新读取最新内容'),
          ),
      ],
    ),
  );
  Widget recordContext() {
    final item = original!;
    final f = item.fields;
    final task = spec.resource == 'tasks';
    final fields = widget.kind == 'acceptance' || widget.kind == 'return'
        ? ['成果说明', '遇到的阻碍', '附件']
        : task
        ? ['参与人', '开始时间', '截止时间']
        : widget.kind == 'log-revise' || widget.kind == 'comment'
        ? ['业务日期', '今日工作']
        : ['内容'];
    String value(String label) => switch (label) {
      '参与人' =>
        taskParticipantNames(f).isEmpty
            ? '未设置'
            : taskParticipantNames(f).join('、'),
      '截止时间' => f['deadline'] == null ? '未设置' : '${f['deadline']}',
      '业务日期' => '${f['businessDate'] ?? '未标记'}',
      '内容' => '${f['内容'] ?? f['body'] ?? '暂无内容'}',
      _ => '${f[label] ?? '暂无内容'}',
    };
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        SectionHeader(
          widget.kind == 'acceptance' || widget.kind == 'return'
              ? '本次成果 · 只读'
              : widget.kind == 'log-revise' || widget.kind == 'comment'
              ? '当前日志'
              : '当前记录',
        ),
        PaperSurface(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(
                item.title,
                style: const TextStyle(
                  fontSize: 18,
                  fontWeight: FontWeight.w700,
                ),
              ),
              for (final label in fields) ...[
                const SizedBox(height: 12),
                Text(
                  label,
                  style: const TextStyle(fontSize: 12, color: CuteTokens.muted),
                ),
                const SizedBox(height: 4),
                Text(value(label)),
              ],
            ],
          ),
        ),
        const SizedBox(height: 12),
        if (widget.kind == 'withdraw')
          const Text('撤回影响当前负责人及协作人，确认后任务不再继续派发。原记录与流转历史保留。'),
      ],
    );
  }

  Widget _authPage() {
    final register = widget.kind == 'register';
    return Scaffold(
      body: SafeArea(
        child: Align(
          alignment: Alignment.topCenter,
          child: ConstrainedBox(
            constraints: const BoxConstraints(maxWidth: 488),
            child: AutofillGroup(
              child: ListView(
                keyboardDismissBehavior:
                    ScrollViewKeyboardDismissBehavior.onDrag,
                padding: const EdgeInsets.fromLTRB(28, 30, 28, 32),
                children: [
                  Row(
                    children: [
                      ClipRRect(
                        borderRadius: BorderRadius.circular(14),
                        child: OssAssetImage(
                          'assets/icon_desktop.png',
                          width: 46,
                          height: 46,
                          fallback: Container(
                            width: 46,
                            height: 46,
                            color: SunnyPalette.primary,
                            alignment: Alignment.center,
                            child: const Icon(
                              Icons.wb_sunny_rounded,
                              color: SunnyPalette.ink,
                            ),
                          ),
                        ),
                      ),
                      const SizedBox(width: 12),
                      const Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Text(
                            '潘多拉',
                            style: TextStyle(
                              fontSize: 19,
                              fontWeight: FontWeight.w700,
                            ),
                          ),
                          SizedBox(height: 4),
                          Text(
                            '工作协作空间',
                            style: TextStyle(
                              fontSize: 11,
                              color: SunnyPalette.muted,
                            ),
                          ),
                        ],
                      ),
                    ],
                  ),
                  const SizedBox(height: 36),
                  Row(
                    children: [
                      Expanded(
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            Text(
                              register ? '加入你的团队' : '欢迎回来',
                              style: const TextStyle(
                                fontSize: 30,
                                fontWeight: FontWeight.w700,
                                height: 1.3,
                              ),
                            ),
                            const SizedBox(height: 10),
                            Text(
                              register ? '创建账号，让协作从这里开始' : '把工作理清，把每一天安排好。',
                              style: const TextStyle(
                                fontSize: 13,
                                height: 1.7,
                                color: SunnyPalette.muted,
                              ),
                            ),
                          ],
                        ),
                      ),
                      const SizedBox(width: 8),
                      const SunshineMascot(size: 80),
                    ],
                  ),
                  const SizedBox(height: 26),
                  Form(
                    key: form,
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.stretch,
                      children: [
                        for (final label in spec.fields) ...[
                          Text(
                            label == '部门' ? '申请部门' : label,
                            style: const TextStyle(
                              fontSize: 13,
                              fontWeight: FontWeight.w700,
                            ),
                          ),
                          const SizedBox(height: 9),
                          field(label),
                          const SizedBox(height: 22),
                        ],
                      ],
                    ),
                  ),
                  if (register) ...[
                    const PaperSurface(
                      color: Color(0xFFFFF6D5),
                      padding: EdgeInsets.all(12),
                      child: Text(
                        '注册后需等待管理员确认部门，确认前无法查看公司内容。',
                        style: TextStyle(
                          fontSize: 12,
                          height: 1.6,
                          color: SunnyPalette.primaryStrong,
                        ),
                      ),
                    ),
                    const SizedBox(height: 16),
                  ],
                  if (error != null) ...[failure(), const SizedBox(height: 12)],
                  submitButton(),
                  const SizedBox(height: 14),
                  Wrap(
                    alignment: WrapAlignment.center,
                    crossAxisAlignment: WrapCrossAlignment.center,
                    children: [
                      Text(
                        register ? '已有账号？' : '还没有账号？',
                        style: const TextStyle(fontSize: 13),
                      ),
                      TextButton(
                        onPressed: busy
                            ? null
                            : () => context.go(
                                register ? '/auth/login' : '/auth/register',
                              ),
                        child: Text(register ? '立即登录' : '申请加入'),
                      ),
                    ],
                  ),
                  if (register) const SizedBox(height: 26),
                  if (register)
                    Text(
                      '账号归属由管理员确认',
                      textAlign: TextAlign.center,
                      style: const TextStyle(
                        fontSize: 11,
                        height: 1.8,
                        color: SunnyPalette.muted,
                      ),
                    ),
                  const DemoLabel(),
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    if (!AppConfig.mock && widget.kind == 'ai-draft') {
      return PageFrame(
        title: '确认AI建议',
        child: PageBody(
          children: [
            const Text('请从已完成的AI作业打开建议，核对来源后进入人工确认页面。'),
            SunnyPrimaryButton(
              onPressed: () => context.go('/ai'),
              child: const Text('打开AI地图'),
            ),
          ],
        ),
      );
    }
    final user = ref.watch(sessionProvider);
    if (!['login', 'register', 'password'].contains(widget.kind) &&
        (user.id != accountId || !user.canReadBusiness)) {
      return const PageFrame(
        title: '编辑已停止',
        child: EmptyIllustration(
          showCharacter: false,
          title: '账号状态已变化',
          subtitle: '请返回后重新进入编辑',
        ),
      );
    }
    final proposal =
        taskProposalsEnabled &&
        user.canReadBusiness &&
        widget.kind == 'dispatch' &&
        widget.id == null;
    final denied =
        !proposal &&
        ((spec.manager && !user.manager) ||
            (spec.admin && !user.administrator) ||
            (['dispatch', 'ai-draft'].contains(widget.kind) && !user.dispatch));
    final auth = ['login', 'register'].contains(widget.kind);
    if (auth) return _authPage();
    if (denied) {
      return PageFrame(
        title: spec.title,
        child: const EmptyIllustration(
          showCharacter: false,
          title: '无权操作',
          subtitle: '请确认账号权限',
        ),
      );
    }
    final groups = widget.kind == 'dispatch'
        ? [
            ('任务内容', ['任务名称', '任务内容']),
            ('字段属性', ['标签', '开始时间', '截止时间']),
            ('参与人与附件', ['参与人', '附件']),
          ]
        : widget.kind == 'feedback'
        ? [
            ('成果与交付', ['成果说明']),
            ('阻碍与材料', ['遇到的阻碍', '附件']),
          ]
        : [(auth ? '账号信息' : '填写内容', spec.fields)];
    return PageFrame(
      title: document ? (log ? '写日志' : '修改日志') : spec.title,
      showTitle: !auth,
      feedback: error == null
          ? null
          : KeyedSubtree(key: ValueKey(error), child: failure()),
      bottom: widget.kind == 'policy'
          ? null
          : Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                BottomActions(
                  primary: submitButton(),
                  secondary: document && !log
                      ? OutlinedButton(
                          onPressed:
                              busy ||
                                  loadingExisting ||
                                  draftRestoring ||
                                  submitted ||
                                  !windowOpen
                              ? null
                              : () => saveDraft(notify: true),
                          child: const Text('保存草稿'),
                        )
                      : null,
                  note: widget.kind == 'reject' ? '驳回必须填写原因；冲突后请重新读取' : null,
                ),
              ],
            ),
      child: PageBody(
        children: [
          if (widget.initialBusinessDate != null)
            Text(
              calendarSeedError ??
                  '月历所选日期：${businessDateText(calendarSeed!)}。请选择具体截止时间。',
              key: const ValueKey('calendar-create-date'),
            ),
          if (widget.kind == 'password') ...[
            PaperSurface(
              child: Text(
                user.mustChangePassword
                    ? '首次登录需要设置新密码，完成后请重新登录。'
                    : '修改密码会撤销所有旧会话，完成后请重新登录。',
              ),
            ),
            const SizedBox(height: 20),
            if (user.mustChangePassword)
              TextButton(
                onPressed: busy
                    ? null
                    : () async {
                        setState(() => busy = true);
                        try {
                          await logoutCurrentSession(ref);
                          if (!context.mounted) return;
                          context.go('/auth/login');
                        } catch (failure) {
                          if (mounted) setState(() => error = '$failure');
                        } finally {
                          if (mounted) setState(() => busy = false);
                        }
                      },
                child: const Text('退出登录'),
              ),
          ],
          if (document) ...[
            Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        '${businessDate.year}年${businessDate.month}月${businessDate.day}日 · 周${['一', '二', '三', '四', '五', '六', '日'][businessDate.weekday - 1]}',
                        style: const TextStyle(
                          fontSize: 18,
                          fontWeight: FontWeight.w700,
                        ),
                      ),
                      const SizedBox(height: 8),
                      Text.rich(
                        TextSpan(
                          children: [
                            TextSpan(
                              text: log
                                  ? '草稿 · '
                                  : windowOpen
                                  ? '24小时内可修改 · '
                                  : '已锁定 · ',
                            ),
                            TextSpan(
                              text: savedAt == null
                                  ? '尚未保存'
                                  : saved
                                  ? '上次本机保存 ${savedAt!.hour.toString().padLeft(2, '0')}:${savedAt!.minute.toString().padLeft(2, '0')}'
                                  : '保存中…',
                            ),
                          ],
                        ),
                        textAlign: TextAlign.start,
                        style: const TextStyle(
                          fontSize: 12,
                          color: CuteTokens.muted,
                        ),
                      ),
                    ],
                  ),
                ),
                const SizedBox(width: 8),
                const SunshineMascot(pose: 'empty', size: 52),
              ],
            ),
            const SizedBox(height: 16),
          ],
          if (widget.kind == 'profile-edit')
            const Padding(
              padding: EdgeInsets.only(bottom: 16),
              child: Text('姓名、部门与角色为身份信息；在这里编辑个人介绍。'),
            ),
          if ([
            'publish',
            'transfer',
            'reschedule',
            'role',
            'membership',
            'reporting',
          ].contains(widget.kind))
            const Padding(
              padding: EdgeInsets.only(bottom: 16),
              child: Text(
                '提交候选修改后由配置的直属上级单级审核，原版本继续生效。',
                style: TextStyle(color: CuteTokens.muted),
              ),
            ),
          if (loadingExisting) const LoadingSkeleton(),
          if (original != null &&
              [
                'acceptance',
                'return',
                'transfer',
                'reschedule',
                'withdraw',
                'publish',
                'log-revise',
                'comment',
              ].contains(widget.kind))
            recordContext(),
          if (widget.kind == 'policy') ...[
            const SectionHeader('策略范围'),
            const PaperSurface(
              child: Text(
                '普通成员的关键修改由配置的直属上级单级审核；未配置直属上级时保持待审。创始人的修改由其他在职创始人审核，仅一位创始人时自动批准。',
              ),
            ),
            const SizedBox(height: 16),
          ],
          IgnorePointer(
            ignoring: loadingExisting || !windowOpen,
            child: Form(
              key: form,
              child: document
                  ? PaperSurface(
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          for (final (index, label) in spec.fields.indexed) ...[
                            if (label != '关联任务')
                              Text(
                                '$label${label == '工时'
                                    ? '（选填）'
                                    : requiredField(label)
                                    ? ' *'
                                    : ''}',
                                style: const TextStyle(
                                  fontSize: 16,
                                  fontWeight: FontWeight.w700,
                                ),
                              ),
                            field(label),
                            if (index < spec.fields.length - 1)
                              const Divider(height: 28),
                          ],
                        ],
                      ),
                    )
                  : Column(
                      crossAxisAlignment: CrossAxisAlignment.stretch,
                      children: [
                        for (final group in groups) ...[
                          if (groups.length > 1)
                            Padding(
                              padding: const EdgeInsets.only(
                                top: 12,
                                bottom: 16,
                              ),
                              child: Text(
                                group.$1,
                                style: const TextStyle(
                                  fontSize: 16,
                                  fontWeight: FontWeight.w700,
                                ),
                              ),
                            ),
                          for (final label in group.$2)
                            Padding(
                              padding: const EdgeInsets.only(bottom: 22),
                              child: field(label),
                            ),
                        ],
                      ],
                    ),
            ),
          ),
          if (widget.kind == 'dispatch')
            const Padding(
              padding: EdgeInsets.only(top: 12),
              child: Text(
                '附件需上传完成后随任务提交；上传失败可重试或移除。',
                style: TextStyle(fontSize: 12, color: CuteTokens.muted),
              ),
            ),
          if (widget.kind == 'policy') ...[
            const SectionHeader('审核方式'),
            const PaperSurface(
              child: Text(
                '普通成员的关键修改由配置的直属上级单级审核；未配置直属上级时保持待审。创始人的修改由其他在职创始人审核，仅一位创始人时自动批准。',
              ),
            ),
          ],
          const DemoLabel(),
        ],
      ),
    );
  }
}

class PersonPicker extends ConsumerStatefulWidget {
  const PersonPicker({
    super.key,
    this.dispatch = false,
    this.proposal = false,
    this.multiSelect = false,
    this.initialSelected = const [],
  });
  final bool dispatch;
  final bool proposal;
  final bool multiSelect;
  final List<Record> initialSelected;
  @override
  ConsumerState<PersonPicker> createState() => _PersonPickerState();
}

class _PersonPickerState extends ConsumerState<PersonPicker> {
  final items = <Record>[];
  final scroll = ScrollController();
  final searchController = TextEditingController();
  Timer? debounce;
  String search = '';
  String? cursor;
  bool loading = true, more = false, exhausted = false;
  Object? error;
  int generation = 0;
  final expandedDepartments = <String>{};
  final expandedTeams = <String>{};
  final selected = <String, Record>{};
  late final String account;
  late final String? token;
  late final int sessionEpoch;
  bool get _sameSession =>
      account == ref.read(sessionProvider).id &&
      token == ref.read(sessionProvider).token &&
      sessionEpoch == ref.read(sessionEpochProvider);
  @override
  void initState() {
    super.initState();
    final session = ref.read(sessionProvider);
    account = session.id;
    token = session.token;
    sessionEpoch = ref.read(sessionEpochProvider);
    selected.addEntries(
      widget.initialSelected.map((person) => MapEntry(person.id, person)),
    );
    load(reset: true);
  }

  Future<void> load({bool reset = false}) async {
    final ticket = reset ? ++generation : generation;
    if (more && !reset) return;
    final repository = ref.read(repositoryProvider);
    final querySearch = search;
    setState(() {
      error = null;
      if (reset) {
        items.clear();
        cursor = null;
        loading = true;
        exhausted = false;
      } else {
        more = true;
      }
    });
    try {
      final page = await repository.list(
        widget.proposal
            ? 'organization/task-proposal-people'
            : widget.dispatch
            ? 'organization/dispatch-people'
            : 'organization',
        Query(search: querySearch, cursor: reset ? null : cursor),
      );
      if (!mounted || ticket != generation || !_sameSession) {
        return;
      }
      setState(() {
        final seen = items.map((p) => p.id).toSet();
        final rawLength = items.length + page.items.length;
        for (final p in page.items) {
          if (seen.add(p.id) &&
              (!widget.dispatch ||
                  (p.fields['status'] == 'ACTIVE' &&
                      p.fields['taskSelectable'] != false))) {
            items.add(p);
            if (_searching) {
              expandedDepartments.add(_departmentKey(p));
              expandedTeams.add(_branchKey(p));
            }
          }
        }
        exhausted =
            page.items.isEmpty ||
            rawLength >= page.total ||
            page.nextCursor == null ||
            page.nextCursor == cursor;
        cursor = page.nextCursor;
        loading = false;
        more = false;
      });
    } catch (e) {
      if (mounted && ticket == generation && _sameSession) {
        setState(() {
          error = e;
          loading = false;
          more = false;
          if (e is ApiFailure &&
              [
                FailureKind.forbidden,
                FailureKind.unauthorized,
              ].contains(e.kind)) {
            items.clear();
            exhausted = true;
          }
        });
      }
    }
  }

  @override
  void dispose() {
    generation++;
    debounce?.cancel();
    scroll.dispose();
    searchController.dispose();
    super.dispose();
  }

  String _departmentOf(Record person) => PersonOrganization(person).department;
  String _teamOf(Record person) => PersonOrganization(person).team;
  String _departmentKey(Record person) =>
      PersonOrganization(person).departmentKey;
  String _branchKey(Record person) => PersonOrganization(person).branchKey;
  bool get _searching => search.trim().isNotEmpty;

  void _clearSearch() {
    searchController.clear();
    search = '';
    debounce?.cancel();
    generation++;
    setState(() {
      items.clear();
      loading = true;
      error = null;
    });
    load(reset: true);
  }

  void _toggleNode(Set<String> expanded, String id) {
    setState(() {
      if (!expanded.remove(id)) expanded.add(id);
    });
  }

  Widget _personTile(Record person) {
    final role = '${person.fields['role'] ?? ''}'.trim();
    final path = '${_departmentOf(person)} / ${_teamOf(person)}';
    final subtitle = [
      role,
      path,
    ].where((value) => value.isNotEmpty).join(' · ');
    final checked = selected.containsKey(person.id);
    void choose() {
      if (!_sameSession) return;
      if (!widget.multiSelect) {
        Navigator.pop(context, person);
        return;
      }
      setState(() {
        if (checked) {
          selected.remove(person.id);
        } else {
          selected[person.id] = person;
        }
      });
    }

    final paper = HomePaperTokens.of(context);
    return ListTile(
      key: ValueKey('picker-person-${person.id}'),
      minTileHeight: 72,
      minLeadingWidth: 40,
      horizontalTitleGap: 10,
      minVerticalPadding: 10,
      contentPadding: const EdgeInsets.only(left: 6, right: 4),
      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(12)),
      selectedTileColor: const Color(0xFFFFF2DF),
      leading: ProtectedAvatar(
        name: person.title,
        attachmentId: person.fields['avatarAttachmentId'] as String?,
        radius: 20,
      ),
      title: Text(person.title, style: paper.body(15)),
      subtitle: subtitle.isEmpty
          ? null
          : Text(
              subtitle,
              style: paper.body(11, color: paper.muted, height: 1.6),
            ),
      trailing: widget.multiSelect
          ? Checkbox(
              value: checked,
              visualDensity: VisualDensity.compact,
              shape: RoundedRectangleBorder(
                borderRadius: BorderRadius.circular(6),
              ),
              activeColor: paper.accent,
              checkColor: HomePaperTokens.accentInk,
              onChanged: (_) => choose(),
            )
          : Icon(Icons.chevron_right_rounded, color: paper.muted, size: 20),
      selected: widget.multiSelect && checked,
      onTap: choose,
    );
  }

  Widget _selectionFooter(BuildContext context, {required bool compact}) {
    final paper = HomePaperTokens.of(context);
    final forbidden =
        error is ApiFailure &&
        [
          FailureKind.forbidden,
          FailureKind.unauthorized,
        ].contains((error as ApiFailure).kind);
    return Container(
      decoration: BoxDecoration(
        color: paper.surface,
        border: Border(top: BorderSide(color: paper.line)),
      ),
      padding: const EdgeInsets.fromLTRB(12, 0, 12, 12),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          Row(
            children: [
              Expanded(
                child: Semantics(
                  liveRegion: true,
                  child: Text('已选 ${selected.length} 人', style: paper.body(12)),
                ),
              ),
              TextButton(
                onPressed: selected.isEmpty
                    ? null
                    : () => setState(selected.clear),
                child: const Text('清空'),
              ),
            ],
          ),
          if (!compact && selected.isNotEmpty)
            Padding(
              padding: const EdgeInsets.only(bottom: 8),
              child: SingleChildScrollView(
                scrollDirection: Axis.horizontal,
                child: Row(
                  children: [
                    for (final person in selected.values)
                      Padding(
                        padding: const EdgeInsets.only(right: 6),
                        child: Tooltip(
                          message: PersonOrganization(person).path,
                          child: InputChip(
                            key: ValueKey('picker-selected-${person.id}'),
                            avatar: ProtectedAvatar(
                              name: person.title,
                              attachmentId:
                                  person.fields['avatarAttachmentId']
                                      as String?,
                              radius: 12,
                            ),
                            label: Text(person.title, style: paper.body(12)),
                            backgroundColor: paper.note,
                            side: BorderSide(color: paper.line),
                            onDeleted: () =>
                                setState(() => selected.remove(person.id)),
                            deleteButtonTooltipMessage:
                                '移除${person.title}，${PersonOrganization(person).path}',
                          ),
                        ),
                      ),
                  ],
                ),
              ),
            ),
          Row(
            children: [
              Expanded(
                child: OutlinedButton(
                  onPressed: () => Navigator.pop(context),
                  style: OutlinedButton.styleFrom(alignment: Alignment.center),
                  child: const Text('取消'),
                ),
              ),
              const SizedBox(width: 10),
              Expanded(
                flex: 2,
                child: FilledButton(
                  key: const ValueKey('person-picker-confirm'),
                  onPressed: forbidden
                      ? null
                      : () {
                          if (_sameSession) {
                            Navigator.pop(context, selected.values.toList());
                          }
                        },
                  child: Text('确定（${selected.length}人）'),
                ),
              ),
            ],
          ),
        ],
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final session = ref.watch(sessionProvider);
    final epoch = ref.watch(sessionEpochProvider);
    if (epoch != sessionEpoch || !_sameSession || !session.canReadBusiness) {
      return const SafeArea(
        child: EmptyIllustration(showCharacter: false, title: '账号状态已变化，请重新选择'),
      );
    }
    final media = MediaQuery.of(context);
    final compact =
        media.viewInsets.bottom > 0 ||
        media.size.height - media.viewInsets.bottom < 500;
    final paper = HomePaperTokens.of(context);
    return Theme(
      data: homePaperTheme(context),
      child: Builder(
        builder: (context) => SafeArea(
          top: false,
          child: SizedBox(
            height: media.size.height * .94,
            child: ColoredBox(
              color: paper.canvas,
              child: Padding(
                padding: EdgeInsets.only(bottom: media.viewInsets.bottom),
                child: Column(
                  children: [
                    Padding(
                      padding: const EdgeInsets.fromLTRB(8, 8, 16, 8),
                      child: Row(
                        children: [
                          IconButton(
                            tooltip: '关闭人员选择',
                            onPressed: () => Navigator.pop(context),
                            icon: const Icon(Icons.chevron_left_rounded),
                          ),
                          Expanded(
                            child: Text(
                              widget.multiSelect ? '选择参与人' : '选择人员',
                              style: paper.heading(22),
                            ),
                          ),
                          const SunshineMascot(pose: 'welcome', size: 36),
                        ],
                      ),
                    ),
                    Padding(
                      padding: const EdgeInsets.symmetric(horizontal: 16),
                      child: TextField(
                        controller: searchController,
                        decoration: InputDecoration(
                          hintText: '搜索姓名、部门或团队',
                          prefixIcon: const Icon(Icons.search_rounded),
                          suffixIcon: _searching
                              ? IconButton(
                                  onPressed: _clearSearch,
                                  tooltip: '清空人员搜索',
                                  icon: const Icon(Icons.clear),
                                )
                              : null,
                        ),
                        onChanged: (value) {
                          search = value;
                          debounce?.cancel();
                          generation++;
                          setState(() {
                            items.clear();
                            loading = true;
                          });
                          debounce = Timer(
                            const Duration(milliseconds: 300),
                            () => load(reset: true),
                          );
                        },
                      ),
                    ),
                    if (!compact)
                      Padding(
                        padding: const EdgeInsets.fromLTRB(20, 12, 20, 8),
                        child: Align(
                          alignment: Alignment.centerLeft,
                          child: Text(
                            _searching ? '搜索结果 · 保留组织路径' : '按部门和团队展开选择',
                            style: paper.body(12, color: paper.muted),
                          ),
                        ),
                      ),
                    const SizedBox(height: 8),
                    Expanded(
                      child: ListView(
                        controller: scroll,
                        padding: const EdgeInsets.fromLTRB(14, 0, 14, 12),
                        children: [
                          if (loading) const LoadingSkeleton(),
                          if (error != null)
                            RecordFailure(
                              error!,
                              retry: () => load(reset: items.isEmpty),
                            ),
                          if (!loading && error == null && items.isEmpty)
                            const EmptyIllustration(
                              showCharacter: false,
                              title: '暂无匹配成员',
                              subtitle: '可以更换姓名、部门或团队',
                            ),
                          if (!loading && error == null && items.isNotEmpty)
                            Material(
                              color: paper.surface,
                              shape: RoundedRectangleBorder(
                                borderRadius: BorderRadius.circular(18),
                                side: BorderSide(color: paper.line),
                              ),
                              clipBehavior: Clip.antiAlias,
                              child: Padding(
                                padding: const EdgeInsets.all(8),
                                child: OrganizationDirectory(
                                  keyPrefix: 'picker',
                                  people: items,
                                  expandedDepartments: expandedDepartments,
                                  expandedTeams: expandedTeams,
                                  onDepartmentToggle: (id) =>
                                      _toggleNode(expandedDepartments, id),
                                  onTeamToggle: (id) =>
                                      _toggleNode(expandedTeams, id),
                                  personBuilder: _personTile,
                                  showCounts: exhausted,
                                ),
                              ),
                            ),
                          if (!loading && !exhausted)
                            TextButton(
                              onPressed: more ? null : () => load(),
                              child: Text(more ? '正在读取…' : '加载更多成员'),
                            ),
                        ],
                      ),
                    ),
                    if (widget.multiSelect)
                      _selectionFooter(context, compact: compact),
                  ],
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }
}
