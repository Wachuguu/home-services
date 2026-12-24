import 'dart:convert';
import 'dart:math';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_secure_storage/flutter_secure_storage.dart';

final secureStorageProvider = Provider<SecureStorageService>((ref) {
  return SecureStorageService(const FlutterSecureStorage());
});

class SecureStorageService {
  SecureStorageService(this._storage);

  final FlutterSecureStorage _storage;

  static const _refreshKey = 'refresh_token';
  static const _userKey = 'user';
  static const _deviceKey = 'device_id';

  Future<void> saveRefreshToken(String token) => _storage.write(key: _refreshKey, value: token);

  Future<String?> getRefreshToken() => _storage.read(key: _refreshKey);

  /// The last known profile, so the app opens at once and also without signal.
  Future<void> saveUser(Map<String, dynamic> user) => _storage.write(key: _userKey, value: jsonEncode(user));

  Future<Map<String, dynamic>?> getUser() async {
    final saved = await _storage.read(key: _userKey);
    return saved == null ? null : jsonDecode(saved) as Map<String, dynamic>;
  }

  Future<bool> hasLogin() async => await _storage.containsKey(key: _userKey) || await getRefreshToken() != null;

  Future<void> forgetLogin() async {
    await _storage.delete(key: _refreshKey);
    await _storage.delete(key: _userKey);
  }

  /// A random number for this installation. It stays after logout, so the next login here is not "a new device".
  Future<String> deviceId() async {
    final saved = await _storage.read(key: _deviceKey);
    if (saved != null) return saved;
    final random = Random.secure();
    final id = [for (var i = 0; i < 16; i++) random.nextInt(256).toRadixString(16).padLeft(2, '0')].join();
    await _storage.write(key: _deviceKey, value: id);
    return id;
  }
}
