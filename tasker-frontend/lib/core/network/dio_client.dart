import 'package:dio/dio.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import '../config/demo.dart';
import '../constants/api_endpoints.dart';
import '../session/session.dart';
import '../storage/secure_storage_service.dart';
import 'auth_interceptor.dart';

/// Only tests replace this.
final httpAdapterProvider = Provider<HttpClientAdapter?>((ref) => null);

Dio _newDio(HttpClientAdapter? adapter) {
  final dio = Dio(BaseOptions(
    baseUrl: ApiEndpoints.baseUrl,
    connectTimeout: const Duration(seconds: Demo.on ? 480 : 15), // the demo may be asleep
    receiveTimeout: const Duration(seconds: Demo.on ? 480 : 15),
    // The website's login cookie only counts together with this header.
    headers: kIsWeb ? {'X-Client': 'web'} : null,
    extra: kIsWeb ? {'withCredentials': true} : null,
  ));
  if (adapter != null) dio.httpClientAdapter = adapter;
  if (kDebugMode) {
    // Addresses only. Passwords, codes and tokens never go into the log.
    dio.interceptors.add(InterceptorsWrapper(onRequest: (options, handler) {
      debugPrint('${options.method} ${options.path}');
      handler.next(options);
    }));
  }
  return dio;
}

final sessionProvider = Provider<Session>((ref) {
  return Session(_newDio(ref.watch(httpAdapterProvider)), ref.watch(secureStorageProvider));
});

final dioClientProvider = Provider<Dio>((ref) {
  final dio = _newDio(ref.watch(httpAdapterProvider));
  dio.interceptors.add(AuthInterceptor(ref.watch(sessionProvider), dio));
  return dio;
});
