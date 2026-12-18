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
    throw StateError('Unexpected HTTP request');
  }

  @override
  void close({bool force = false}) {}
}

void main() {
  test(
    'closed self-registration is rejected before any HTTP request',
    () async {
      final repository = HttpRepository('http://10.0.2.2:8080/api', null);
      final adapter = _Adapter();
      repository.dio.httpClientAdapter = adapter;
      await expectLater(
        repository.execute(
          'auth',
          const Command('register', {
            '账号': 'employee',
            'departmentId': 'dept-tech',
          }),
        ),
        throwsA(
          isA<ApiFailure>().having(
            (e) => e.kind,
            'kind',
            FailureKind.unavailable,
          ),
        ),
      );
      expect(adapter.requests, isEmpty);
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
