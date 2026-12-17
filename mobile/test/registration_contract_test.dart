import 'dart:convert';
import 'dart:typed_data';
import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:pandora_mobile/data/models/models.dart';
import 'package:pandora_mobile/data/repositories/repository.dart';
import 'package:pandora_mobile/core/errors/api_failure.dart';

class _Adapter implements HttpClientAdapter {
  final requests = <RequestOptions>[];
  @override
  Future<ResponseBody> fetch(
    RequestOptions options,
    Stream<Uint8List>? requestStream,
    Future<void>? cancelFuture,
  ) async {
    requests.add(options);
    return ResponseBody.fromString(
      jsonEncode(
        options.method == 'GET'
            ? [
                {'id': 'dept-tech', 'name': '技术部'},
              ]
            : {'id': 'pending-user', 'status': 'PENDING', 'role': 'EMPLOYEE'},
      ),
      200,
      headers: {
        Headers.contentTypeHeader: ['application/json'],
      },
    );
  }

  @override
  void close({bool force = false}) {}
}

void main() {
  test(
    'public departments expose IDs while self-registration stays disabled',
    () async {
      final repository = HttpRepository('http://10.0.2.2:8080/api', null);
      final adapter = _Adapter();
      repository.dio.httpClientAdapter = adapter;
      final departments = await repository.list(
        'auth/departments',
        const Query(),
      );
      expect(departments.items.single.id, 'dept-tech');
      expect(departments.items.single.title, '技术部');
      await expectLater(
        repository.execute('auth', const Command('register', {})),
        throwsA(
          isA<ApiFailure>().having(
            (failure) => failure.kind,
            'kind',
            FailureKind.unavailable,
          ),
        ),
      );
      expect(adapter.requests.first.path, '/auth/departments');
      expect(adapter.requests, hasLength(1));
      expect(adapter.requests.single.method, 'GET');
    },
  );
  test(
    'connection failures explain backend availability rather than credentials',
    () {
      final failure = ApiFailure.fromDio(
        DioException(
          requestOptions: RequestOptions(path: '/auth/login'),
          type: DioExceptionType.connectionError,
        ),
      );
      expect(failure.kind, FailureKind.unavailable);
      expect(failure.message, contains('后端已启动'));
    },
  );
}
