import 'package:pandora_mobile/shared/paper/paper.dart';
import 'package:pandora_mobile/shared/pickers/premium_pickers.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import '../../core/push/push_controller.dart';
import '../../core/state/providers.dart';
import '../../shared/widgets.dart';

class PushSettingsPage extends ConsumerWidget {
  const PushSettingsPage({super.key});
  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final state = ref.watch(pushControllerProvider),
        controller = ref.read(pushControllerProvider.notifier);
    final p = state.preferences;
    final ready = p.configured && state.clientConfigured;
    return PageFrame(
      title: '通知设置',
      child: PageBody(
        children: [
          if (state.loading) const LinearProgressIndicator(),
          if (!ready)
            const Padding(
              padding: EdgeInsets.symmetric(vertical: 12),
              child: Text('移动推送尚未配置，站内消息仍可正常使用。'),
            ),
          SwitchListTile(
            title: const Text('手机通知'),
            subtitle: const Text('任务动态、截止提醒、审批与通知结果'),
            value: p.enabled,
            onChanged: state.loading || (!ready && !p.enabled)
                ? null
                : (v) => controller.update({'enabled': v}),
          ),
          ListTile(
            title: const Text('系统通知权限'),
            subtitle: Text(state.permitted ? '已允许' : '未允许'),
            trailing: TextButton(
              onPressed: () => controller.platform.settings(),
              child: const Text('系统设置'),
            ),
          ),
          for (final row in [
            ('tasks', '任务动态', p.tasks),
            ('deadlines', '截止提醒', p.deadlines),
            ('reviews', '审批与通知结果', p.reviews),
          ])
            SwitchListTile(
              title: Text(row.$2),
              value: row.$3,
              onChanged: state.loading || !p.enabled
                  ? null
                  : (v) => controller.update({row.$1: v}),
            ),
          const Divider(),
          SwitchListTile(
            title: const Text('免打扰'),
            subtitle: const Text('按北京时间，时段内的有效提醒延后发送'),
            value: p.quietEnabled,
            onChanged: state.loading || !p.enabled
                ? null
                : (v) => controller.update({'quietEnabled': v}),
          ),
          if (p.quietEnabled)
            Wrap(
              spacing: 20,
              children: [
                for (final row in [
                  ('quietStart', '开始', p.quietStart),
                  ('quietEnd', '结束', p.quietEnd),
                ])
                  SizedBox(
                    width: 130,
                    child: PremiumDropdownField<int>(
                      isExpanded: true,
                      key: ValueKey('${row.$1}:${row.$3}'),
                      initialValue: row.$3,
                      decoration: PaperInput(labelText: row.$2),
                      items: List.generate(
                        24,
                        (i) => DropdownMenuItem(
                          value: i,
                          child: Text('${i.toString().padLeft(2, '0')}:00'),
                        ),
                      ),
                      onChanged: state.loading || !p.enabled
                          ? null
                          : (v) {
                              if (v != null) controller.update({row.$1: v});
                            },
                    ),
                  ),
              ],
            ),
          const SizedBox(height: 20),
          const Text('锁屏仅显示提醒摘要。系统通知关闭、厂商后台限制或网络异常可能影响送达；完整消息可在 App 内查看。'),
          if (state.error != null)
            Padding(
              padding: const EdgeInsets.only(top: 16),
              child: Text(
                state.error!,
                style: TextStyle(color: Theme.of(context).colorScheme.error),
              ),
            ),
          TextButton(
            onPressed: state.loading
                ? null
                : () => controller.sync(ref.read(sessionProvider)),
            child: const Text('刷新通知状态'),
          ),
        ],
      ),
    );
  }
}
