import 'package:dio/dio.dart';
import '../session/session.dart';

/// Adds the login to each request. When the server says it is too old, renews it and asks once more.
class AuthInterceptor extends Interceptor {
  AuthInterceptor(this._session, this._dio);

  final Session _session;
  final Dio _dio;

  static const _again = 'asked again';

  static bool _isLogin(RequestOptions options) => options.path.startsWith('auth/');

  @override
  void onRequest(RequestOptions options, RequestInterceptorHandler handler) async {
    if (_isLogin(options)) return handler.next(options);
    try {
      final token = await _session.token();
      if (token != null) options.headers['Authorization'] = 'Bearer $token';
      handler.next(options);
    } on SessionEnded catch (e) {
      handler.reject(_ended(options, e));
    } on DioException catch (e) {
      handler.reject(e.copyWith(requestOptions: options));
    }
  }

  @override
  void onError(DioException err, ErrorInterceptorHandler handler) async {
    final options = err.requestOptions;
    final sent = options.headers['Authorization'];
    if (err.response?.statusCode != 401 || _isLogin(options) || sent == null || options.extra[_again] == true) {
      return handler.next(err);
    }
    try {
      // Another request may have renewed it already.
      final current = _session.access;
      final token = current != null && sent != 'Bearer $current' ? current : await _session.renew();
      options.extra[_again] = true;
      options.headers['Authorization'] = 'Bearer $token';
      handler.resolve(await _dio.fetch(options)); // safe: the server refused the first one before doing anything
    } on SessionEnded catch (e) {
      handler.next(_ended(options, e));
    } on DioException catch (e) {
      handler.next(e);
    }
  }

  static DioException _ended(RequestOptions options, SessionEnded e) =>
      DioException(requestOptions: options, error: e, message: 'Please log in again to continue.');
}
