import 'dart:async';

import 'package:dio/dio.dart';
import 'package:flutter/foundation.dart';

import '../constants/api_endpoints.dart';
import '../storage/secure_storage_service.dart';

/// The server said this login no longer counts. Nothing else means that, and no signal never does.
class SessionEnded implements Exception {}

/// Holds the login and renews it silently.
///
/// The access token lives 15 minutes and stays in memory only. On Android the refresh token is in the
/// phone's protected storage. On the website it is in a cookie that this code cannot read.
class Session {
  Session(this._plain, this._storage);

  /// Without the interceptor, so that a renewal never waits for itself.
  final Dio _plain;
  final SecureStorageService _storage;

  /// Called when the server ended the login.
  VoidCallback? onEnded;

  String? _access;
  DateTime? _renewAt;
  Future<String>? _renewal;
  int _login = 0; // goes up at every login and logout, so a late answer cannot bring an old login back

  /// Renew a little before the 15 minutes are over, so nothing stops halfway.
  static const _useFor = Duration(minutes: 13);

  String? get access => _access;

  Future<void> start(Map<String, dynamic> answer) async {
    _login++;
    await _keep(answer);
  }

  /// A token that still works, or null when nobody is logged in.
  Future<String?> token() async {
    final renewAt = _renewAt;
    if (_access != null && renewAt != null && DateTime.now().isBefore(renewAt)) return _access;
    if (!await _storage.hasLogin()) return null;
    return renew();
  }

  /// Many screens may ask at the same time. They all wait for the same renewal.
  Future<String> renew() => _renewal ??= _renew().whenComplete(() => _renewal = null);

  Future<String> _renew() async {
    final login = _login;
    final refresh = kIsWeb ? null : await _storage.getRefreshToken();
    try {
      final answer = await _plain.post(ApiEndpoints.refresh, data: {'refreshToken': refresh});
      if (login != _login) throw SessionEnded();
      await _keep(answer.data);
      return _access!;
    } on DioException catch (e) {
      if (e.response?.statusCode != 401) rethrow;
      if (login == _login) {
        _forgetAccess();
        onEnded?.call();
      }
      throw SessionEnded();
    }
  }

  /// Works without signal too: this phone forgets the login, and the server is told if possible.
  Future<void> end() async {
    _login++;
    final access = _access;
    final refresh = kIsWeb ? null : await _storage.getRefreshToken();
    _forgetAccess();
    await _storage.forgetLogin();
    unawaited(_plain
        .post(ApiEndpoints.logout,
            data: {'refreshToken': refresh},
            options: Options(headers: access == null ? null : {'Authorization': 'Bearer $access'}))
        .then<void>((_) {}, onError: (_) {}));
  }

  Future<void> _keep(Map<String, dynamic> answer) async {
    final refresh = answer['refreshToken'] as String?;
    if (refresh != null) await _storage.saveRefreshToken(refresh); // first, because the old one stops working
    _access = answer['accessToken'] as String;
    _renewAt = DateTime.now().add(_useFor);
  }

  void _forgetAccess() {
    _access = null;
    _renewAt = null;
  }
}
