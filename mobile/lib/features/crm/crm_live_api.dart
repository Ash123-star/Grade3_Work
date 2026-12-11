import 'package:dio/dio.dart';
import 'dart:convert';
import 'package:file_picker/file_picker.dart';
import 'package:pandora_mobile/data/models/attachments.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:pandora_mobile/core/errors/api_failure.dart';
import 'package:pandora_mobile/core/state/providers.dart';

typedef CrmRow = Map<String, dynamic>;
typedef CrmPage = ({List<CrmRow> rows, int? next});

final crmImportPickerProvider =
    Provider<Future<SelectedAttachment?> Function()>(
      (ref) => () async {
        final result = await FilePicker.platform.pickFiles(
          type: FileType.custom,
          allowedExtensions: ['xlsx', 'csv'],
          allowMultiple: false,
          withData: true,
        );
        if (result == null) return null;
        final file = result.files.single;
        if (file.bytes == null || file.size == 0 || file.size > 1048576) {
          throw const ApiFailure(
            FailureKind.validation,
            '请选择1MB以内的Excel或CSV文件',
          );
        }
        return SelectedAttachment(file.name, file.bytes!);
      },
    );

final liveCrmDeniedProvider = StateProvider.autoDispose.family<bool, int>(
  (ref, epoch) => false,
);

final liveCrmApiProvider = Provider.autoDispose((ref) {
  final denied = ref.watch(
    liveCrmDeniedProvider(ref.watch(sessionEpochProvider)).notifier,
  );
  var disposed = false;
  ref.onDispose(() => disposed = true);
  return LiveCrmApi(ref.watch(httpRepositoryProvider).dio, () {
    if (!disposed) denied.state = true;
  });
});

class LiveCrmApi {
  LiveCrmApi(this._dio, [this._onDenied]);
  final Dio _dio;
  final VoidCallback? _onDenied;
  static const _base = '/offline-deliveries';

  ApiFailure _fileFailure(DioException error) {
    final data = error.response?.data;
    if (data is List<int>) {
      try {
        error.response?.data = jsonDecode(utf8.decode(data));
      } catch (_) {
        /* Non-JSON error uses the normal fallback. */
      }
    }
    final failure = ApiFailure.fromDio(error);
    const fileCodes = {
      'INVALID_IMPORT_FILE',
      'INVALID_IMPORT_COLUMNS',
      'IMPORT_FORMULA',
      'IMPORT_LIMIT',
      'EMPTY_IMPORT',
      'IMPORT_TOO_LARGE',
      'IMPORT_HAS_ERRORS',
      'IMPORT_EXPIRED',
    };
    final payload = error.response?.data;
    final explanation = failure.code == 'EXPORT_TOO_LARGE'
        ? '超过2000条，请缩小筛选范围'
        : fileCodes.contains(failure.code) &&
              payload is Map &&
              payload['message'] is String
        ? payload['message'] as String
        : null;
    if (explanation != null) {
      return ApiFailure(
        failure.kind,
        explanation,
        code: failure.code,
        statusCode: failure.statusCode,
        traceId: failure.traceId,
        retryAfter: failure.retryAfter,
      );
    }
    return failure;
  }

  Future<CrmRow> _request(
    String path, {
    Map<String, Object>? query,
    CrmRow? body,
    String? key,
    String? method,
  }) => _read<CrmRow>(path, query: query, body: body, key: key, method: method);

  Future<T> _read<T>(
    String path, {
    Map<String, Object>? query,
    CrmRow? body,
    String? key,
    String? method,
  }) async {
    try {
      final response = await _dio.request<T>(
        path,
        queryParameters: query,
        data: body,
        options: Options(
          method: method ?? (body == null ? 'GET' : 'POST'),
          headers: {'Idempotency-Key': ?key},
        ),
      );
      return response.data ??
          (throw const ApiFailure(FailureKind.server, '服务响应不完整'));
    } on DioException catch (error) {
      if (path.startsWith('/customers/imports/')) throw _fileFailure(error);
      final failure = ApiFailure.fromDio(error);
      if (failure.kind == FailureKind.unauthorized ||
          (path == '/customers' &&
              error.requestOptions.method == 'GET' &&
              failure.kind == FailureKind.forbidden)) {
        _onDenied?.call();
      }
      throw failure;
    }
  }

  Future<CrmPage> _page(
    String path,
    int cursor,
    Map<String, Object> query,
  ) async {
    final value = await _request(
      path,
      query: {...query, 'cursor': cursor, 'limit': 10},
    );
    final rows = crmRows(value['items']);
    final next = int.tryParse('${value['nextCursor']}');
    final total = value['total'];
    return (
      rows: rows,
      next:
          rows.isNotEmpty &&
              next != null &&
              next > cursor &&
              (total is! int || next < total)
          ? next
          : null,
    );
  }

  Future<CrmPage> customers(int cursor, String search, String kind) =>
      _page('/customers', cursor, {'search': search, 'kind': kind});

  Future<CrmPage> discover(int cursor, String search) =>
      _page('/customers/discovery', cursor, {'search': search});

  Future<CrmRow> requestAccess(String id, CrmRow body, String key) =>
      _request('${_customer(id)}/access-requests', body: body, key: key);

  Future<CrmPage> activities(int cursor, String search, String kind) => _page(
    '/offline-activities',
    cursor,
    {'status': 'ACTIVE', 'search': search, 'kind': kind},
  );

  Future<CrmPage> customersFiltered(
    int cursor,
    String search,
    String kind,
    Map<String, String> filters,
  ) => filters.isEmpty
      ? customers(cursor, search, kind)
      : _page('/customers', cursor, {
          'search': search,
          'kind': kind,
          ...filters,
        });

  Future<CrmRow> submitCustomerChangeRequest(
    String id,
    CrmRow body,
    String key,
  ) => _request('${_customer(id)}/change-requests', body: body, key: key);

  Future<List<CrmRow>> listCustomerChangeRequests(String id) async =>
      crmRows(await _read<List<dynamic>>('${_customer(id)}/change-requests'));

  Future<CrmRow> withdrawCustomerChangeRequest(String reviewId) => _request(
    '/reviews/${Uri.encodeComponent(reviewId)}/withdraw-customer',
    body: {},
  );

  Future<CrmRow> previewCustomers(
    SelectedAttachment file,
    CancelToken cancel,
  ) async {
    try {
      final response = await _dio.post<CrmRow>(
        '/customers/imports/preview',
        data: FormData.fromMap({
          'file': MultipartFile.fromBytes(file.bytes, filename: file.name),
        }),
        cancelToken: cancel,
      );
      return response.data ??
          (throw const ApiFailure(FailureKind.server, '服务响应不完整'));
    } on DioException catch (error) {
      throw _fileFailure(error);
    }
  }

  Future<CrmRow> confirmCustomers(String id, bool skipInvalid, String key) =>
      _request(
        '/customers/imports/${Uri.encodeComponent(id)}/confirm',
        body: {'skipInvalid': skipInvalid},
        key: key,
      );
  Future<Uint8List> customerFile({
    bool template = false,
    Map<String, String> filters = const {},
    String search = '',
    String kind = '',
    String format = 'xlsx',
    required CancelToken cancel,
  }) async {
    try {
      final response = await _dio.get<List<int>>(
        template ? '/customers/imports/template' : '/customers/export',
        queryParameters: template
            ? null
            : {'search': search, 'kind': kind, 'format': format, ...filters},
        options: Options(responseType: ResponseType.bytes),
        cancelToken: cancel,
      );
      return Uint8List.fromList(response.data ?? []);
    } on DioException catch (error) {
      throw _fileFailure(error);
    }
  }

  String _customer(String id) => '/customers/${Uri.encodeComponent(id)}';

  Future<CrmRow> customer(String id) async {
    final detail = await _request(_customer(id));
    final profile = detail['customer'];
    if (profile is! CrmRow || profile['id'] != id) {
      throw const ApiFailure(FailureKind.server, '客户资料响应不完整');
    }
    return detail;
  }

  Future<CrmRow> createCustomer(CrmRow body, String key) =>
      _request('/customers', body: body, key: key);

  Future<CrmRow> updateCustomer(String id, CrmRow body) =>
      _request(_customer(id), body: body, method: 'PUT');

  Future<CrmRow> saveMembership(String id, CrmRow body) =>
      _request('${_customer(id)}/membership', body: body, method: 'PUT');

  Future<CrmRow> createBenefit(String id, CrmRow body, String key) =>
      _request('${_customer(id)}/benefits', body: body, key: key);

  Future<CrmPage> memberHistory(String id, int cursor) async {
    const limit = 10;
    final rows = crmRows(
      await _read<List<dynamic>>(
        '/commerce/member-value/${Uri.encodeComponent(id)}/entries',
        query: {'cursor': cursor, 'limit': limit},
      ),
    );
    return (rows: rows, next: rows.length == limit ? cursor + limit : null);
  }

  Future<CrmRow> debitMemberValue(String id, CrmRow body, String key) =>
      _request(
        '/commerce/member-value/${Uri.encodeComponent(id)}/debits',
        body: body,
        key: key,
      );

  String _redemptions(String id, String benefitId) =>
      '${_customer(id)}/benefits/${Uri.encodeComponent(benefitId)}/redemptions';

  Future<List<CrmRow>> redemptions(String id, String benefitId) async =>
      crmRows(await _read<List<dynamic>>(_redemptions(id, benefitId)));

  Future<CrmRow> redeem(String id, String benefitId, CrmRow body, String key) =>
      _request(_redemptions(id, benefitId), body: body, key: key);

  Future<CrmRow> addProgress(String id, CrmRow body, String key) =>
      _request('${_customer(id)}/progress', body: body, key: key);

  Future<CrmRow> saveEntry(
    String id,
    CrmRow body, {
    String? entryId,
    String? key,
  }) => _request(
    '${_customer(id)}/entries${entryId == null ? '' : '/${Uri.encodeComponent(entryId)}'}',
    body: body,
    key: key,
    method: entryId == null ? 'POST' : 'PUT',
  );

  Future<List<CrmRow>> grants(String id) async =>
      crmRows(await _read<List<dynamic>>('${_customer(id)}/grants'));

  Future<List<CrmRow>> shareWindows(String id) async =>
      crmRows(await _read<List<dynamic>>('${_customer(id)}/sharing'));

  Future<CrmRow> share(String id, CrmRow body, String key) =>
      _request('${_customer(id)}/sharing', body: body, key: key);

  Future<CrmPage> people(int cursor, String search) =>
      _page('/organization/people', cursor, {'search': search});

  Future<CrmPage> orders(String customerId, int cursor) =>
      _page('/commerce/orders', cursor, {'customerId': customerId});

  Future<CrmPage> linkedTasks(String customerId, int cursor) =>
      _page('${_customer(customerId)}/tasks', cursor, {});

  Future<CrmRow> readTask(String id) =>
      _request('/tasks/${Uri.encodeComponent(id)}');

  Future<CrmRow> order(String customerId, String externalOrderId) async {
    final page = await _page('/commerce/orders', 0, {
      'customerId': customerId,
      'externalOrderId': externalOrderId,
    });
    return page.rows.firstWhere(
      (row) => row['externalOrderId'] == externalOrderId,
      orElse: () => throw const ApiFailure(FailureKind.notFound, '订单已不可见'),
    );
  }

  Future<CrmPage> employees(
    int cursor,
    String search, {
    required bool activeOnly,
  }) => _page('$_base/employees', cursor, {
    'search': search,
    'activeOnly': activeOnly,
  });

  Future<CrmPage> records(
    int cursor, {
    required String id,
    required bool byEmployee,
    required bool pendingOnly,
  }) => _page(_base, cursor, {
    (byEmployee ? 'employeeId' : 'customerId'): id,
    'pendingOnly': pendingOnly,
  });

  Future<CrmRow> detail(String id) =>
      _request('$_base/${Uri.encodeComponent(id)}');

  Future<CrmRow> create(CrmRow body, String key) =>
      _request(_base, body: body, key: key);

  Future<CrmRow> registerParticipation(
    String customerId,
    CrmRow participation,
    CrmRow? debit,
    String key,
  ) => _request(
    '${_customer(customerId)}/participations',
    body: {'participation': participation, 'debit': ?debit},
    key: key,
  );

  Future<CrmRow> submit(String id, CrmRow body, String key) => _request(
    '$_base/${Uri.encodeComponent(id)}/changes',
    body: body,
    key: key,
  );

  Future<CrmRow> withdraw(String id) => _request(
    '/reviews/${Uri.encodeComponent(id)}/withdraw-offline',
    body: {},
  );
}

List<CrmRow> crmRows(Object? value) =>
    value is List ? value.whereType<CrmRow>().toList() : const [];

String crmValue(CrmRow row, String field) => row[field]?.toString() ?? '';
