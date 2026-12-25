import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import '../../../../core/config/demo.dart';
import '../../../../core/network/api_error.dart';
import '../../../../core/network/dio_client.dart';
import '../../../../core/storage/secure_storage_service.dart';
import '../../data/datasources/auth_remote_ds.dart';
import '../../domain/models/user.dart';

/// A code is still needed. [setupKey] is set when an admin has no authenticator app connected yet.
typedef CodeStep = ({String kind, String challengeId, String? setupKey});

/// True while someone must log in again to go on. The screen they were on stays open underneath.
final loginNeededAgainProvider = StateProvider<bool>((ref) => false);

/// Who is logged in, or null. Only a real logout, or the server ending the login, changes that.
class AuthController extends AsyncNotifier<User?> {
  AuthRemoteDs get _server => ref.read(authRemoteDsProvider);
  SecureStorageService get _storage => ref.read(secureStorageProvider);

  @override
  Future<User?> build() async {
    ref.read(sessionProvider).onEnded = () {
      // A demo account cannot log in again. The demo was cleaned, so back to the start.
      if (Demo.on) {
        unawaited(logout());
      } else {
        ref.read(loginNeededAgainProvider.notifier).state = true;
      }
    };
    final saved = await _storage.getUser();
    if (saved == null) return null;
    unawaited(Future(updateProfile)); // opens at once; no signal is not a problem
    return User.fromJson(saved);
  }

  /// Asks the server for the profile again, for example after a phone number was confirmed.
  Future<void> updateProfile() async {
    try {
      final before = state.valueOrNull?.id;
      final profile = await _server.me();
      if (state.valueOrNull?.id == before && before != null) await _show(profile);
    } catch (_) {
      // Keep what we have. If the login really ended, the session says so itself.
    }
  }

  Future<void> _show(Map<String, dynamic> profile) async {
    await _storage.saveUser(profile);
    state = AsyncData(User.fromJson(profile));
  }

  /// Returns the next step when a code is needed, or null when the person is in.
  Future<CodeStep?> login(String phone, String password) async {
    try {
      return await _finish(await _server.login(phone, password, await _storage.deviceId()));
    } catch (e) {
      throw ApiError.from(e);
    }
  }

  Future<void> loginWithCode(String challengeId, String code) async {
    try {
      await _finish(await _server.loginWithCode(challengeId, code));
    } catch (e) {
      throw ApiError.from(e);
    }
  }

  Future<void> register({required String fullName, required String phone, required String password, required String role}) async {
    try {
      await _finish(await _server.register({
        'fullName': fullName,
        'phoneNumber': phone,
        'password': password,
        'role': role,
        'deviceId': await _storage.deviceId(),
      }));
    } catch (e) {
      throw ApiError.from(e);
    }
  }

  /// Only in the demo.
  Future<void> startDemo(String as) async {
    try {
      await _finish(await _server.startDemo(as));
    } catch (e) {
      throw ApiError.from(e);
    }
  }

  Future<CodeStep?> _finish(Map<String, dynamic> answer) async {
    final next = answer['next'];
    if (next != null) return (kind: next as String, challengeId: answer['challengeId'] as String, setupKey: answer['setupKey'] as String?);
    await ref.read(sessionProvider).start(answer);
    // Enough to open the app, even if the signal drops now. The full profile follows.
    await _show({'id': answer['userId'], 'fullName': answer['fullName'], 'role': answer['role']});
    ref.read(loginNeededAgainProvider.notifier).state = false;
    unawaited(updateProfile());
    return null;
  }

  Future<void> logout() async {
    await ref.read(sessionProvider).end();
    ref.read(loginNeededAgainProvider.notifier).state = false;
    state = const AsyncData(null);
  }
}

final authControllerProvider = AsyncNotifierProvider<AuthController, User?>(() => AuthController());

/// Changes when another person logs in, so that nobody sees the last person's jobs.
final userIdProvider = Provider<String?>((ref) => ref.watch(authControllerProvider.select((user) => user.valueOrNull?.id)));
