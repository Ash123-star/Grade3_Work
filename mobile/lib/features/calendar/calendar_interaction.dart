import 'calendar_data_source.dart';
import '../../core/state/live_notifications.dart';
import '../../core/errors/api_failure.dart';
import 'dart:async';
import 'package:flutter/material.dart';
import 'package:flutter/semantics.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import '../../core/state/providers.dart';
import '../../core/state/local_state.dart';
import '../../data/local/calendar_command_store.dart';
import '../../data/models/models.dart';
import 'package:pandora_mobile/shared/pickers/premium_pickers.dart';
import '../../shared/widgets.dart';
import 'calendar_drag_controller.dart';
import 'calendar_drag_preview.dart';
import 'calendar_schedule.dart';
import 'calendar_submission.dart';
import 'calendar_move_confirmation.dart';

class CalendarInteraction extends InheritedWidget {
  const CalendarInteraction({
    super.key,
    required this.state,
    required super.child,
  });
  final CalendarInteractionSurfaceState state;
  static CalendarInteractionSurfaceState? of(BuildContext context) =>
      context.dependOnInheritedWidgetOfExactType<CalendarInteraction>()?.state;
  @override
  bool updateShouldNotify(CalendarInteraction oldWidget) => true;
}

class CalendarInteractionSurface extends ConsumerStatefulWidget {
  const CalendarInteractionSurface({
    super.key,
    required this.scroll,
    required this.readOnly,
    required this.builder,
    this.source,
  });
  final CalendarDataSource? source;
  final ScrollController scroll;
  final bool readOnly;
  final Widget Function(BuildContext, bool) builder;
  @override
  ConsumerState<CalendarInteractionSurface> createState() =>
      CalendarInteractionSurfaceState();
}

class CalendarInteractionSurfaceState
    extends ConsumerState<CalendarInteractionSurface>
    with SingleTickerProviderStateMixin, WidgetsBindingObserver {
  final viewport = GlobalKey();
  late final CalendarDragController drag;
  late int epoch;
  OverlayEntry? overlay;
  int? _primaryPointer;
  CalendarMoveCommand? pending;
  bool foreground = true,
      busy = false,
      restoring = true,
      confirming = false,
      multiTouch = false;
  // Kept for live-test diagnostics; status is never rendered above the grid.
  String? message;
  void feedback(String text, {bool success = false}) {
    if (!current) return;
    message = text;
    notice(context, text, success: success,
      actionLabel: pending == null ? null : '确认结果',
      onAction: pending == null ? null : () { unawaited(confirmPending()); });
  }
  Timer? _reviewRefresh;
  int operation = 0, pointers = 0;
  Size? _size;
  double? _scale;
  bool _renderedDragging = false;
  bool get current =>
      mounted &&
      ref.read(sessionProvider).canReadBusiness &&
      ref.read(sessionEpochProvider) == epoch;
  bool get writable =>
      current &&
      !widget.readOnly &&
      foreground &&
      ModalRoute.of(context)?.isCurrent != false;

  @override
  void initState() {
    super.initState();
    epoch = ref.read(sessionEpochProvider);
    drag = CalendarDragController(
      vsync: this,
      scroll: widget.scroll,
      viewport: viewport,
      allowed: () => writable && !busy && !confirming,
    )..addListener(_previewChanged);
    WidgetsBinding.instance.addObserver(this);
    // A stable subscription avoids disconnect/reconnect on every drag rebuild
    // when this surface is the last notification consumer.
    ref.listenManual(
      liveNotificationsProvider.select((state) => state.sequence),
      (previous, next) {
        if (previous != next && current) {
          drag.cancel();
          // The common notification controller owns business invalidation.
          _reviewRefresh?.cancel();
          if (pending?.reviewId != null) {
            _reviewRefresh = Timer(const Duration(milliseconds: 250), () {
              if (current && writable && pending?.reviewId != null) {
                unawaited(confirmPending());
              }
            });
          }
        }
      },
    );
    unawaited(_restore());
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    final size = MediaQuery.sizeOf(context),
        scale = MediaQuery.textScalerOf(context).scale(1);
    if (_size != null && (_size != size || _scale != scale)) drag.cancel();
    _size = size;
    _scale = scale;
  }

  @override
  void didChangeMetrics() {
    drag.cancel();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    foreground = state == AppLifecycleState.resumed;
    if (!foreground) {
      _reviewRefresh?.cancel();
      drag.cancel();
      return;
    }
    if (current) {
      _refresh();
      unawaited(_restore(queryKnown: true));
    }
  }

  Future<void> _restore({bool queryKnown = false}) async {
    if (widget.readOnly || widget.source != null) {
      if (mounted) setState(() => restoring = false);
      return;
    }
    final generation = operation, session = ref.read(sessionProvider);
    try {
      final command = await ref
          .read(calendarCommandStoreProvider)
          .read(session);
      if (!current || generation != operation) return;
      setState(() {
        pending = command;
        restoring = false;
      });
      if (command != null && !queryKnown) feedback('有未完成的改期申请，可确认结果');
      if (queryKnown && command?.reviewId != null && !busy) {
        await confirmPending();
      }
    } catch (e) {
      if (current && generation == operation) {
        setState(() {
          restoring = false;
        });
        feedback('$e');
      }
    }
  }

  void _previewChanged() {
    if (!mounted) return;
    if (drag.active) {
      if (overlay == null) {
        final entry = OverlayEntry(builder: _overlay);
        overlay = entry;
        Overlay.of(context).insert(entry);
      } else {
        // An inserted entry is not mounted until the next frame. Pointer bursts
        // before that frame must not insert the same entry a second time.
        overlay!.markNeedsBuild();
      }
    } else {
      overlay?.remove();
      overlay?.dispose();
      overlay = null;
    }
    // Only the start/end transition changes paging physics and back handling.
    // Pointer/target updates already notify the overlay and individual day cells;
    // rebuilding PageView and every month on each scroll frame adds avoidable work.
    if (_renderedDragging != drag.active) {
      setState(() => _renderedDragging = drag.active);
    }
  }

  Widget _overlay(BuildContext overlayContext) {
    final box = Overlay.of(overlayContext).context.findRenderObject();
    if (drag.bounds == null || drag.intent == null || box is! RenderBox) {
      return const SizedBox.shrink();
    }
    return CalendarDragPreview(
      drag: drag,
      overlayOrigin: box.localToGlobal(Offset.zero),
    );
  }

  void begin(Record record, Offset point, CalendarConstraints constraints) {
    if (!writable) return;
    if (_readingPaused()) return;
    if (restoring ||
        busy ||
        pending != null ||
        confirming ||
        multiTouch ||
        !writable) {
      if (pending != null) feedback('请先确认上一条改期申请的结果');
      return;
    }
    if (drag.begin(record, point, constraints)) {
      unawaited(HapticFeedback.selectionClick());
    } else {
      feedback('当前任务排期无效或日期尚未加载，请刷新后重试');
    }
  }

  void drop(Offset point) {
    final placement = drag.release(point);
    if (placement == null || !writable || placement.days == 0) return;
    unawaited(
      move(
        placement.intent.record,
        placement.days,
        placement.intent.constraints,
        placement: placement,
      ),
    );
  }

  Future<void> accessible(
    Record record,
    CalendarConstraints constraints,
  ) async {
    if (!writable) return;
    if (_readingPaused()) return;
    if (pending != null) { feedback('请先确认上一条改期申请的结果'); return; }
    if (!writable || busy || restoring || confirming) return;
    final generation = operation;
    try {
      final schedule = CalendarSchedule.fromRecord(record),
          seed = schedule.firstDay;
      if (!constraints.contains(seed)) {
        throw const FormatException('当前排期超出选择范围，请刷新后查看');
      }
      final target = await showPremiumDatePicker(
        context,
        initial: seed,
        firstDate: constraints.min,
        lastDate: constraints.max,
        title: '移动到日期',
      );
      if (!writable || generation != operation || target == null) return;
      final delta = businessDayDelta(seed, target);
      if (delta != 0) await move(record, delta, constraints);
    } catch (e) {
      if (current) feedback('$e');
    }
  }

  Future<void> move(
    Record record,
    int days,
    CalendarConstraints constraints, {
    CalendarDropPlacement? placement,
  }) async {
    if (!writable) return;
    if (_readingPaused()) return;
    if (!writable || busy || confirming || pending != null) return;
    final generation = ++operation;
    final repository = ref.read(repositoryProvider);
    bool valid() => writable && operation == generation;
    setState(() => confirming = true);
    try {
      final source = widget.source == null
          ? await repository.detail('tasks', record.id)
          : await widget.source!.detail(ref, record.id);
      if (!mounted || !valid()) return;
      if (source.version != record.version ||
          source.fields['capabilities'] is! Map ||
          source.fields['capabilities']['reschedule'] != true) {
        throw const FormatException('任务版本或权限已变化，请刷新后重新移动');
      }
      final before = CalendarSchedule.fromRecord(source);
      final after = before.move(days, constraints);
      if (placement != null &&
          (after.start != placement.schedule.start ||
              after.end != placement.schedule.end)) {
        throw const FormatException('任务排期已变化，原移动已取消，请刷新');
      }
      if (widget.source != null) {
        await widget.source!.saveMove(ref, source, after);
        if (valid()) {
          widget.source!.refresh(ref);
          feedback('事项日期已更新', success: true);
        }
        return;
      }
      final reason = await showDialog<String>(
        context: context,
        builder: (_) => CalendarMoveConfirmation(
          before: before,
          after: after,
          anchor: placement?.intent.anchor,
          target: placement?.targetDay,
        ),
      );
      if (reason == null || !valid()) return;
      // Confirm the authoritative source again after an arbitrarily long dialog.
      final latest = widget.source == null
          ? await repository.detail('tasks', record.id)
          : await widget.source!.detail(ref, record.id);
      if (!valid()) return;
      if (latest.version != source.version ||
          latest.fields['capabilities'] is! Map ||
          latest.fields['capabilities']['reschedule'] != true) {
        throw const FormatException('任务已更新，原移动已取消，请刷新');
      }
      final command = CalendarMoveCommand(
        taskId: record.id,
        version: source.version,
        days: days,
        reason: reason,
        key: newCalendarCommandKey(),
        revision: constraints.revision,
      );
      // The in-memory intent is retained if secure persistence fails; no request is sent.
      setState(() => pending = command);
      await confirmPending();
    } catch (e) {
      if (valid()) {
        _recordRateLimit(e);
        feedback('$e');
        if (!_rateLimited(e)) _refresh();
      }
    } finally {
      if (mounted && operation == generation) {
        setState(() => confirming = false);
      }
    }
  }

  Future<void> confirmPending() async {
    final command = pending;
    if (command == null || busy || !writable) return;
    if (_readingPaused()) return;
    final generation = operation, session = ref.read(sessionProvider);
    setState(() {
      busy = true;
    });
    try {
      final result =
          await CalendarSubmission(
            ref.read(repositoryProvider),
            ref.read(calendarCommandStoreProvider),
            session,
          ).confirm(
            command,
            sameSession: () => current && operation == generation,
            foreground: () =>
                foreground && ModalRoute.of(context)?.isCurrent != false,
          );
      if (!current || operation != generation) return;
      if (result == null) {
        feedback('提交结果待确认，请使用原命令继续确认');
        return;
      }
      final status = '${result.fields['status']}';
      pending = command.reviewed(result.id);
      if (status == 'APPROVED' || status == 'REJECTED') {
        await ref.read(calendarCommandStoreProvider).clear(session);
        if (!current || operation != generation) return;
        pending = null;
        refreshBusiness(ref);
      }
      setState(() {});
      final text = switch (status) {
        'APPROVED' => '移动已审核通过，排期已更新',
        'REJECTED' => '申请已驳回，原排期保留',
        _ => '排期移动申请已提交，审核后生效',
      };
      if (!mounted) return;
      message = text;
      notice(context, text, success: status != 'REJECTED',
        actionLabel: pending?.reviewId == null ? null : '查看申请',
        onAction: pending?.reviewId == null ? null : () {
          final id = pending?.reviewId;
          if (id != null && current) openItem(context, 'reviews', id);
        });
    } catch (e) {
      if (current && operation == generation) {
        _recordRateLimit(e);
        CalendarMoveCommand? restored;
        try {
          restored = await ref.read(calendarCommandStoreProvider).read(session);
        } catch (_) {
          // Retain the original key if secure storage itself is unavailable.
          restored = command;
        }
        if (!current || operation != generation) return;
        final rejected =
            e is ApiFailure &&
            e.statusCode != 429 &&
            const [
              FailureKind.validation,
              FailureKind.unauthorized,
              FailureKind.forbidden,
              FailureKind.notFound,
              FailureKind.conflict,
            ].contains(e.kind);
        setState(() {
          pending = rejected ? null : restored ?? command;
        });
        feedback('$e');
        if (!_rateLimited(e)) _refresh();
      }
    } finally {
      if (mounted && operation == generation) setState(() => busy = false);
    }
  }

  void create(DateTime day, CalendarConstraints constraints) {
    final session = ref.read(sessionProvider);
    if (!writable ||
        multiTouch ||
        drag.active ||
        busy ||
        confirming ||
        (widget.source == null && (!session.manager || !session.dispatch)) ||
        !constraints.contains(day)) {
      return;
    }
    if (widget.source != null) {
      unawaited(widget.source!.create(context, ref, day));
      return;
    }
    context.push(
      Uri(
        path: '/form/dispatch',
        queryParameters: {
          'initialBusinessDate': businessDateText(day),
          'calendarMinDate': businessDateText(constraints.min),
          'calendarMaxDate': businessDateText(constraints.max),
          'calendarRevision': constraints.revision,
        },
      ).toString(),
    );
  }

  void _refresh() {
    if (widget.source != null) {
      widget.source!.refresh(ref);
    } else {
      refreshBusiness(ref);
    }
  }

  bool _readingPaused() {
    if (widget.source != null) return false;
    final remaining = ref
        .read(calendarTaskReaderProvider)
        .cooldown(ref.read(repositoryProvider));
    if (remaining <= Duration.zero) return false;
    feedback('请求较多，请 ${(remaining.inMilliseconds / 1000).ceil()} 秒后再移动');
    return true;
  }

  void _recordRateLimit(Object error) {
    if (widget.source == null && _rateLimited(error)) {
      ref
          .read(calendarTaskReaderProvider)
          .recordRateLimit(ref.read(repositoryProvider), error as ApiFailure);
    }
  }

  @override
  Widget build(BuildContext context) {
    ref.listen<int>(sessionEpochProvider, (_, next) {
      _reviewRefresh?.cancel();
      epoch = next;
      operation++;
      drag.cancel();
      pending = null;
      busy = false;
      message = null;
      restoring = true;
      unawaited(_restore());
    });
    return CalendarInteraction(
      state: this,
      child: PopScope(
        canPop: !drag.active,
        onPopInvokedWithResult: (didPop, _) {
          if (!didPop) drag.cancel();
        },
        child: Listener(
          onPointerDown: (event) {
            if (pointers == 0) _primaryPointer = event.pointer;
            pointers++;
            if (pointers > 1) {
              multiTouch = true;
              drag.cancel();
            }
          },
          // The surface owns the pointer after pickup, so recycling the source
          // month during a multi-month drag cannot dispose its gesture stream.
          onPointerMove: (event) {
            if (event.pointer == _primaryPointer && drag.active) {
              drag.update(event.position);
            }
          },
          onPointerUp: (event) {
            if (event.pointer == _primaryPointer && drag.active) {
              drop(event.position);
            }
            pointers = (pointers - 1).clamp(0, 10);
            if (pointers == 0) {
              multiTouch = false;
              _primaryPointer = null;
            }
          },
          onPointerCancel: (_) {
            pointers = (pointers - 1).clamp(0, 10);
            if (pointers == 0) {
              multiTouch = false;
              _primaryPointer = null;
            }
            drag.cancel();
          },
          child: SizedBox(
            key: viewport,
            child: widget.builder(context, drag.active),
          ),
        ),
      ),
    );
  }

  @override
  void dispose() {
    operation++;
    _reviewRefresh?.cancel();
    WidgetsBinding.instance.removeObserver(this);
    drag.removeListener(_previewChanged);
    drag.dispose();
    overlay?.remove();
    overlay?.dispose();
    super.dispose();
  }
}

/// Loaded page bounds let edge scrolling cross weekday headers and blank cells.
/// They are never drop targets or quick-create surfaces.
class CalendarLoadedMonth extends StatefulWidget {
  const CalendarLoadedMonth({
    super.key,
    required this.month,
    required this.constraints,
    required this.child,
  });
  final DateTime month;
  final CalendarConstraints? constraints;
  final Widget child;
  @override
  State<CalendarLoadedMonth> createState() => _CalendarLoadedMonthState();
}

class _CalendarLoadedMonthState extends State<CalendarLoadedMonth> {
  final geometry = GlobalKey();
  CalendarInteractionSurfaceState? interaction;
  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    interaction = CalendarInteraction.of(context);
  }

  @override
  Widget build(BuildContext context) {
    final constraints = widget.constraints;
    if (constraints != null) {
      interaction?.drag.loadedMonths[this] = CalendarDayGeometry(
        geometry,
        widget.month,
        constraints,
      );
    } else {
      interaction?.drag.loadedMonths.remove(this);
    }
    return SizedBox(key: geometry, child: widget.child);
  }

  @override
  void dispose() {
    interaction?.drag.loadedMonths.remove(this);
    super.dispose();
  }
}

class CalendarDayTarget extends StatefulWidget {
  const CalendarDayTarget({
    super.key,
    required this.day,
    required this.constraints,
    required this.child,
  });
  final DateTime day;
  final CalendarConstraints? constraints;
  final Widget child;
  @override
  State<CalendarDayTarget> createState() => _CalendarDayTargetState();
}

class _CalendarDayTargetState extends State<CalendarDayTarget> {
  final geometry = GlobalKey();
  CalendarInteractionSurfaceState? interaction;
  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    interaction = CalendarInteraction.of(context);
  }

  @override
  Widget build(BuildContext context) {
    final state = interaction, constraints = widget.constraints;
    if (state != null && constraints != null) {
      state.drag.targets[this] = CalendarDayGeometry(
        geometry,
        widget.day,
        constraints,
      );
    } else {
      state?.drag.targets.remove(this);
    }
    return SizedBox(
      key: geometry,
      child: GestureDetector(
        behavior: HitTestBehavior.opaque,
        onLongPress: state == null || constraints == null
            ? null
            : () => state.create(widget.day, constraints),
        child: ValueListenableBuilder<CalendarDragFeedback>(
          valueListenable:
              state?.drag.targetFeedback ??
              const AlwaysStoppedAnimation((
                day: null,
                valid: false,
                firstDay: null,
                lastDay: null,
              )),
          builder: (context, feedback, child) {
            final inRange =
                constraints != null &&
                feedback.firstDay != null &&
                !widget.day.isBefore(feedback.firstDay!) &&
                !widget.day.isAfter(feedback.lastDay!);
            return DecoratedBox(
              key: inRange
                  ? ValueKey(
                      'calendar-candidate:${businessDateText(widget.day)}',
                    )
                  : null,
              decoration: BoxDecoration(
                color: inRange
                    ? Theme.of(
                        context,
                      ).colorScheme.primary.withValues(alpha: .13)
                    : null,
                border: constraints != null && feedback.day == widget.day
                    ? Border.all(
                        color: feedback.valid
                            ? Theme.of(context).colorScheme.primary
                            : Theme.of(context).colorScheme.error,
                        width: 2,
                      )
                    : null,
              ),
              child: child,
            );
          },
          child: widget.child,
        ),
      ),
    );
  }

  @override
  void dispose() {
    interaction?.drag.targets.remove(this);
    super.dispose();
  }
}

bool _rateLimited(Object error) =>
    error is ApiFailure &&
    (error.statusCode == 429 || error.code == 'RATE_LIMITED');

class CalendarTaskHandle extends StatelessWidget {
  const CalendarTaskHandle({
    super.key,
    required this.record,
    required this.constraints,
    required this.child,
    required this.onTap,
  });
  final Record record;
  final CalendarConstraints? constraints;
  final Widget child;
  final ValueChanged<Offset> onTap;
  @override
  Widget build(BuildContext context) {
    final state = CalendarInteraction.of(context), bounds = constraints;
    final enabled =
        state != null &&
        !state.widget.readOnly &&
        bounds != null &&
        record.fields['capabilities'] is Map &&
        record.fields['capabilities']['reschedule'] == true;
    return Semantics(
      label: record.title,
      button: true,
      customSemanticsActions: enabled
          ? {
              const CustomSemanticsAction(label: '移动到日期'): () =>
                  state.accessible(record, bounds),
            }
          : null,
      child: GestureDetector(
        behavior: HitTestBehavior.opaque,
        onTapUp: (details) => onTap(details.globalPosition),
        onLongPressStart: (details) {
          // A task bar is never blank space, even without move permission.
          // Consume its long press so the day cannot open quick-create.
          if (!enabled) return;
          state.begin(record, details.globalPosition, bounds);
        },
        child: ValueListenableBuilder<String?>(
          valueListenable:
              state?.drag.activeTask ?? const AlwaysStoppedAnimation(null),
          builder: (context, activeId, child) =>
              Opacity(opacity: activeId == record.id ? .35 : 1, child: child),
          child: RepaintBoundary(child: child),
        ),
      ),
    );
  }
}
