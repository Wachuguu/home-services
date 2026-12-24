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
  static const _jobsKey = 'jobs';
  static const _codesKey = 'start_codes';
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
    await _storage.delete(key: _jobsKey);
    await _storage.delete(key: _codesKey);
  }

  /// My jobs as the server last showed them, for a moment without signal (SYS-03).
  Future<void> saveJobs(List<Map<String, dynamic>> jobs, DateTime at) =>
      _storage.write(key: _jobsKey, value: jsonEncode({'at': at.toIso8601String(), 'jobs': jobs}));

  Future<({DateTime at, List<Map<String, dynamic>> jobs})?> getJobs() async {
    final saved = await _storage.read(key: _jobsKey);
    if (saved == null) return null;
    final data = jsonDecode(saved) as Map<String, dynamic>;
    return (at: DateTime.parse(data['at']), jobs: List<Map<String, dynamic>>.from(data['jobs']));
  }

  /// The client's start codes, because there may be no signal at the door.
  Future<void> saveCode(String jobId, String? code) async {
    final codes = await _codes();
    if (codes[jobId] == code) return;
    code == null ? codes.remove(jobId) : codes[jobId] = code;
    await _storage.write(key: _codesKey, value: jsonEncode(codes));
  }

  Future<String?> getCode(String jobId) async => (await _codes())[jobId] as String?;

  Future<Map<String, dynamic>> _codes() async {
    final saved = await _storage.read(key: _codesKey);
    return saved == null ? {} : jsonDecode(saved) as Map<String, dynamic>;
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
