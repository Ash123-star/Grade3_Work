import 'models.dart';

const customerFieldLabels = {
  'name': '客户名称',
  'kind': '客户类型',
  'phone': '联系电话',
  'email': '联系邮箱',
  'externalId': '商城外部编号',
  'note': '备注',
  'status': '客户状态',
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

String? customerReviewTitle(Object? kind, {Object? changeType}) =>
    switch (kind) {
      'CUSTOMER_ACCESS' => '查看申请',
      'CUSTOMER_UPDATE' => '资料修改申请',
      'CUSTOMER_ENTRY_UPDATE' =>
        changeType == 'ENTRY_CREATE' ? '新增条目申请' : '条目修改申请',
      'CUSTOMER_FOLLOWUP' => '跟进申请',
      _ => null,
    };

String customerAccessRequestText(Object? candidate) {
  final fields = candidate is Map ? candidate : const {};
  final resources = fields['requestedResources'] ?? fields['reviewResources'];
  final names = <String>{
    if (resources is List)
      for (final code in resources.whereType<String>())
        if (code.startsWith('field:'))
          customerFieldLabels[code.substring('field:'.length)] ?? '未知字段',
  };
  final end = fields['endsAt'];
  final date = businessEventTime(end);
  final expiry = date != null
      ? '至 ${date.toIso8601String().substring(0, 16).replaceFirst('T', ' ')}（上海时间）'
      : fields.containsKey('endsAt') && end == null
      ? '长期'
      : '期限暂不可用';
  return [
    '申请查看：${names.isEmpty ? '范围暂不可用' : names.join('、')}',
    '申请期限：$expiry',
  ].join('\n');
}

const _labels = <String, String>{
  'title': '标题',
  'action': '申请操作',
  'customerName': '客户',
  'businessDate': '业务日期',
  'kind': '类型',
  'activityStatus': '活动状态',
  'deliveryStatus': '服务交付',
  'name': '名称',
  'content': '内容',
  'text': '说明',
  'work': '工作内容',
  'blockers': '遇到的阻碍',
  'tomorrow': '后续计划',
  'hours': '工时',
  'reason': '申请原因',
  'group': '分组',
  'startAt': '开始时间',
  'start_at': '开始时间',
  'deadline': '截止时间',
  'urgency': '紧急程度',
  'phase': '任务状态',
  'status': '状态',
  'role': '角色',
  'labelId': '任务标签',
  'label_id': '任务标签',
  'tagId': '任务标签',
  'tag_id': '任务标签',
  'participants': '参与人',
  'participantIds': '参与人',
  'participant_ids': '参与人',
  'ownerId': '负责人',
  'owner_id': '负责人',
  'collaborators': '协作人',
  'managerId': '直属上级',
  'manager_id': '直属上级',
  'departmentId': '部门',
  'department_id': '部门',
  'teamId': '团队',
  'team_id': '团队',
  'attachments': '附件',
  'acceptanceChecklist': '验收清单',
  'dispatchEnabled': '任务派发权限',
  'companyReviewer': '成员确认权限',
  'required': '是否必需',
  'description': '说明',
  'aiWorkCreateAuthorization': '允许授权创建任务',
  'aiWorkSubmitAuthorization': '允许授权提交成果',
  'aiWorkAuthorizationMaxDays': '授权最长天数',
  'aiWorkAuthorizationMaxObjects': '授权最多对象数',
  'aiWorkAuthorizationMaxActions': '每批最多动作数',
};

const _enums = <String, String>{
  'NORMAL': '普通',
  'URGENT': '紧急',
  'LOW': '不紧急',
  'ADMIN': '管理员',
  'FOUNDER': '创始人',
  'DIRECTOR': '部门老总',
  'LEADER': '团队长',
  'EMPLOYEE': '员工',
  'ACTIVE': '正常',
  'PENDING': '待确认',
  'DISABLED': '已停用',
  'APPROVED': '已通过',
  'REJECTED': '已驳回',
  'SUPERSEDED': '已失效',
  'DISPATCHED': '待接收',
  'RECEIVED': '进行中',
  'FEEDBACK': '待验收',
  'ACCEPTED': '已验收',
  'ARCHIVED': '已归档',
  'WITHDRAWN': '已撤回',
  'EDIT': '修改资料',
  'END_ACTIVITY': '结束活动',
  'CONFIRM_DELIVERY': '确认交付',
  'PERFORMANCE': '赛演',
  'PRIVATE_BANQUET': '私宴',
  'COMPANY_VISIT': '企业参访',
  'SALON': '沙龙',
  'SCHEDULED': '待结束',
  'ENDED': '已结束',
  'DELIVERED': '已交付',
};

String reviewSnapshotText(Object? snapshot, Object? references) {
  if (snapshot is Map &&
      snapshot.containsKey('stage') &&
      snapshot.containsKey('followUpType')) {
    const methods = {
      'PHONE': '电话',
      'WECHAT': '微信',
      'VISIT': '拜访',
      'BANQUET': '私宴',
      'EVENT': '活动',
      'CALLBACK': '回访',
      'OTHER': '其他',
    };
    final followUpDetails = snapshot['details'];
    final other = followUpDetails is Map
        ? followUpDetails['followUpOther']?.toString().trim() ?? ''
        : '';
    final method = methods[snapshot['followUpType']] ?? '其他';
    final next = DateTime.tryParse(
      '${snapshot['nextFollowUpAt']}',
    )?.toUtc().add(const Duration(hours: 8));
    return [
      '客户：${snapshot['customerName'] ?? '已授权客户'}',
      '跟进阶段：${snapshot['stage']}',
      '跟进方式：${method == '其他' && other.isNotEmpty ? '其他（$other）' : method}',
      '下次跟进（上海时间）：${next == null ? '未设置' : next.toIso8601String().substring(0, 16).replaceFirst('T', ' ')}',
      '跟进说明：${snapshot['note'] ?? ''}',
      '附件：${(snapshot['attachments'] as List?)?.length ?? 0} 份',
    ].join('\n');
  }
  if (snapshot is Map &&
      const {
        'PROFILE',
        'ENTRY_CREATE',
        'ENTRY_UPDATE',
      }.contains(snapshot['changeType']) &&
      snapshot['changes'] is Map) {
    const labels = {
      ...customerFieldLabels,
      'sourceOther': '其他来源说明',
      'tier': '客户等级',
      'title': '条目名称',
      'content': '条目内容',
    };
    final changes = (snapshot['changes'] as Map).entries
        .where((e) => labels.containsKey(e.key))
        .map((e) => '${labels[e.key]}：${_customerChangeValue(e.key, e.value)}')
        .join('\n');
    return changes.isEmpty ? '无内容' : changes;
  }
  if (snapshot == null) return '无内容';
  if (snapshot is! Map) return '$snapshot'.trim().isEmpty ? '无内容' : '$snapshot';
  if (snapshot.isEmpty) return '无内容';
  final refs = references is Map ? references : const {};
  final lines = <String>[];
  var other = false;
  for (final entry in snapshot.entries) {
    final key = '${entry.key}';
    if (['body', 'summary', 'fields'].contains(key) && entry.value is Map) {
      lines.add(reviewSnapshotText(entry.value, refs));
      continue;
    }
    // Internal metadata does not belong to the business comparison.
    if ([
      'id',
      'version',
      'created_at',
      'updated_at',
      'company_id',
      'issuer_id',
      'deleted',
      'deleted_at',
      'customerId',
      'customerStatus',
      'ownerName',
      'participantDetails',
      'endedAt',
      'deliveredAt',
    ].contains(key)) {
      continue;
    }
    final label = _labels[key];
    if (label == null) {
      other = true;
      continue;
    }
    final value = entry.value;
    String display;
    final category = switch (key) {
      'labelId' || 'label_id' || 'tagId' || 'tag_id' => 'labels',
      'participants' ||
      'participantIds' ||
      'participant_ids' ||
      'ownerId' ||
      'owner_id' ||
      'managerId' ||
      'manager_id' ||
      'collaborators' => 'people',
      'departmentId' || 'department_id' => 'departments',
      'teamId' || 'team_id' => 'teams',
      _ => null,
    };
    if (category != null) {
      final names = refs[category] is Map ? refs[category] as Map : const {};
      final ids = value is List ? value : [value];
      final resolved = [
        for (final id in ids)
          if (id != null && '$id'.trim().isNotEmpty)
            '${names['$id'] ?? '名称暂不可用'}',
      ];
      display = resolved.isEmpty ? '未设置' : resolved.join('、');
    } else if (key == 'attachments') {
      display = value is List && value.isNotEmpty
          ? '${value.length} 个附件'
          : '无附件';
    } else if (['startAt', 'start_at', 'deadline'].contains(key)) {
      final date = businessEventTime(value);
      display = date == null
          ? '未设置'
          : '${date.year}年${date.month}月${date.day}日 '
                '${date.hour.toString().padLeft(2, '0')}:${date.minute.toString().padLeft(2, '0')}';
    } else if (value is bool) {
      display = value ? '是' : '否';
    } else if (value is Map) {
      display = reviewSnapshotText(value, refs);
    } else if (value is List) {
      display = value.isEmpty
          ? '无'
          : value
                .map((v) => v is Map ? reviewSnapshotText(v, refs) : '$v')
                .join('\n');
    } else if (value == null || '$value'.trim().isEmpty) {
      display = '未设置';
    } else if (key == 'deliveryStatus' && value == 'PENDING') {
      display = '待交付';
    } else if ([
      'action',
      'kind',
      'activityStatus',
      'deliveryStatus',
    ].contains(key)) {
      display = _enums['$value'] ?? '$value';
    } else if (['urgency', 'phase', 'status', 'role'].contains(key)) {
      display = _enums['$value'] ?? '状态暂不可用';
    } else {
      display = '$value';
    }
    lines.add('$label：$display');
  }
  if (other) lines.add('其他设置：已记录变更');
  return lines.isEmpty ? '无内容' : lines.join('\n');
}

String _customerChangeValue(Object? key, Object? value) {
  if (key == 'status') {
    return switch (value) {
      'ACTIVE' => '正常',
      'ARCHIVED' => '已归档',
      null => '未填写',
      _ => '状态暂不可用',
    };
  }
  const values = {
    'MICRO': '微型',
    'SMALL': '小型',
    'MEDIUM': '中型',
    'LARGE': '大型',
    'MALL': '商城',
    'OUTREACH': '主动联系',
    'PARTNER_REFERRAL': '伙伴推荐',
    'OTHER': '其他',
    'NORMAL': '普通客户',
    'VIP': 'VIP客户',
    'STANDARD': '普通客户（历史：标准）',
    'SILVER': 'VIP客户（历史：银卡）',
    'GOLD': 'VIP客户（历史：金卡）',
    'BLACK_VIP': 'VIP客户（历史：黑卡）',
    'STRATEGIC': 'VIP客户（历史：战略）',
    'LEAD': '线索',
    'PROSPECT': '潜在客户',
    'ACTIVE_CUSTOMER': '活跃客户',
    'AT_RISK': '流失风险',
    'DECISION_MAKER': '决策人',
    'INFLUENCER': '影响人',
    'PROCUREMENT': '采购',
    'FINANCE': '财务',
  };
  if (key == 'contacts' && value is List) {
    const labels = {
      'name': '姓名',
      'role': '职务',
      'phone': '电话',
      'email': '邮箱',
      'wechat': '微信号',
      'decisionRole': '决策角色',
      'decisionRoleOther': '决策角色说明',
      'isPrimary': '主联系人',
      'note': '备注',
    };
    final contacts = value
        .whereType<Map>()
        .map(
          (contact) => [
            for (final f in labels.entries)
              if (contact.containsKey(f.key))
                '${f.value}：${_customerChangeValue(f.key, contact[f.key])}',
          ].join(' · '),
        )
        .where((text) => text.isNotEmpty)
        .join('\n');
    return contacts.isEmpty ? '无' : contacts;
  }
  if (value is List) {
    final labels = value.whereType<String>().join('、');
    return labels.isEmpty ? '无' : labels;
  }
  if (value is bool) return value ? '是' : '否';
  if (value is! String || value.isEmpty) return '未填写';
  return const {
        'companyScale',
        'source',
        'tier',
        'lifecycleStage',
        'decisionRole',
      }.contains(key)
      ? values[value] ?? _enums[value] ?? '未指定'
      : value;
}

/// 审核模式对应的区块标题。
String reviewModeTitle(Object? mode) => switch (mode) {
  'CUSTOMER_TEAM' => '审核人',
  'FOUNDER_PEER' => '历史创始人互审（已停用）',
  'ADMIN_MEMBERSHIP' => '管理员确认',
  _ => '直属上级审核',
};

String reviewUnassignedText(Object? mode) => switch (mode) {
  'CUSTOMER_TEAM' => '暂无可用创始人',
  'FOUNDER_PEER' => '旧待审申请已作废，请重新提交',
  'ADMIN_MEMBERSHIP' => '暂无可确认的管理员，申请保持待审',
  _ => '直属上级未配置，申请保持待审',
};
