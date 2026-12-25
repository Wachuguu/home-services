import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import '../../../../core/constants/api_endpoints.dart';
import '../../../../core/network/dio_client.dart';

final authRemoteDsProvider = Provider<AuthRemoteDs>((ref) {
  return AuthRemoteDs(ref.watch(dioClientProvider));
});

/// Sign-up, login, SMS codes and password reset on the server.
class AuthRemoteDs {
  AuthRemoteDs(this._dio);

  final Dio _dio;

  Future<Map<String, dynamic>> _post(String path, [Map<String, dynamic>? body]) async {
    final response = await _dio.post(path, data: body);
    final data = response.data;
    return data is Map<String, dynamic> ? data : {};
  }

  Future<Map<String, dynamic>> register(Map<String, dynamic> person) => _post(ApiEndpoints.register, person);

  Future<Map<String, dynamic>> login(String phone, String password, String deviceId) =>
      _post(ApiEndpoints.login, {'phoneNumber': phone, 'password': password, 'deviceId': deviceId});

  Future<Map<String, dynamic>> loginWithCode(String challengeId, String code) =>
      _post(ApiEndpoints.loginCode, {'challengeId': challengeId, 'code': code});

  /// Only in the demo: a new made-up account.
  Future<Map<String, dynamic>> startDemo(String as) => _post('demo/start', {'as': as});

  Future<void> askForReset(String phone) => _post(ApiEndpoints.passwordReset, {'phoneNumber': phone});

  Future<void> reset(String phone, String code, String password, String deviceId) =>
      _post(ApiEndpoints.passwordResetConfirm,
          {'phoneNumber': phone, 'code': code, 'newPassword': password, 'deviceId': deviceId});

  Future<void> sendPhoneCode() => _post(ApiEndpoints.phoneCode);

  Future<void> verifyPhone(String code) => _post(ApiEndpoints.phoneVerify, {'code': code});

  Future<Map<String, dynamic>> me() async => (await _dio.get(ApiEndpoints.me)).data;
}
