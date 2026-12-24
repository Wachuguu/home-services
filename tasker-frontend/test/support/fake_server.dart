import 'dart:convert';
import 'dart:typed_data';

import 'package:dio/dio.dart';
import 'package:flutter/widgets.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:tasker_frontend/app/app.dart';
import 'package:tasker_frontend/core/network/dio_client.dart';

/// Answers the app's requests the way the real server does, and can lose the signal.
class FakeServer implements HttpClientAdapter {
  bool offline = false;
  bool sessionEnded = false;
  bool phoneVerified = true;
  Map<String, dynamic>? loginAnswer;
  String access = 'access-1';
  String refresh = 'refresh-1';
  int renewals = 0;
  final List<RequestOptions> requests = [];

  Iterable<RequestOptions> to(String path) => requests.where((r) => r.path == path);

  /// From now on the access token the app holds is too old.
  void expireAccess() => access = 'access-${renewals + 2}';

  Map<String, dynamic> get _loggedIn =>
      {'accessToken': access, 'refreshToken': refresh, 'userId': 'u1', 'role': 'CLIENT', 'fullName': 'Amina'};

  @override
  Future<ResponseBody> fetch(RequestOptions options, Stream<Uint8List>? body, Future<void>? cancel) async {
    requests.add(options);
    await Future<void>.delayed(const Duration(milliseconds: 5));
    if (offline) throw DioException.connectionError(requestOptions: options, reason: 'no signal');
    switch (options.path) {
      case 'services':
        return _json(200, [
          {'id': 1, 'name': 'House cleaning', 'description': 'Your home cleaned', 'iconName': 'cleaning', 'basePrice': 1000}
        ]);
      case 'auth/login':
        if (loginAnswer != null) return _json(202, loginAnswer!);
        sessionEnded = false;
        return _json(200, _loggedIn);
      case 'auth/login/code':
      case 'auth/register':
        return _json(200, _loggedIn);
      case 'auth/logout':
        return ResponseBody.fromString('', 204);
      case 'auth/refresh':
        if (sessionEnded || options.data['refreshToken'] != refresh) {
          return _json(401, {'code': 'SESSION_ENDED', 'message': 'Please log in again to continue.'});
        }
        renewals++;
        access = 'access-${renewals + 1}';
        refresh = 'refresh-${renewals + 1}';
        return _json(200, {'accessToken': access, 'refreshToken': refresh});
    }
    if (sessionEnded || options.headers['Authorization'] != 'Bearer $access') {
      return _json(401, {'code': 'NOT_LOGGED_IN', 'message': 'Please log in to continue.'});
    }
    switch ((options.method, options.path)) {
      case ('GET', 'me'):
        return _json(200, {'id': 'u1', 'fullName': 'Amina', 'phoneNumber': '+254711000001', 'role': 'CLIENT'});
      case ('POST', 'me/phone/code'):
        return ResponseBody.fromString('', 202);
      case ('POST', 'me/phone/verify'):
        if (options.data['code'] != '123456') {
          return _json(400, {'code': 'WRONG_CODE', 'message': 'That code is not right.'});
        }
        phoneVerified = true;
        return ResponseBody.fromString('', 204);
      case ('POST', 'jobs'):
        if (!phoneVerified) {
          return _json(409, {'code': 'PHONE_NOT_VERIFIED', 'message': 'Confirm your phone number first.'});
        }
        return _json(201, {'id': 'j1', 'title': options.data['title'], 'status': 'REQUESTED'});
      default:
        return _json(200, []);
    }
  }

  static ResponseBody _json(int status, Object body) => ResponseBody.fromString(jsonEncode(body), status,
      headers: {Headers.contentTypeHeader: [Headers.jsonContentType]});

  @override
  void close({bool force = false}) {}
}

/// Opens the whole app on the fake server.
Future<ProviderContainer> openApp(WidgetTester tester, FakeServer server) async {
  tester.view.physicalSize = const Size(1080, 2400);
  tester.view.devicePixelRatio = 2;
  addTearDown(tester.view.reset);
  final container = ProviderContainer(overrides: [httpAdapterProvider.overrideWithValue(server)]);
  addTearDown(container.dispose);
  await tester.pumpWidget(UncontrolledProviderScope(container: container, child: const HomeServicesApp()));
  await wait(tester);
  return container;
}

/// The background moves all the time, so wait a fixed time instead of waiting for stillness.
Future<void> wait(WidgetTester tester, {int steps = 15}) async {
  for (var i = 0; i < steps; i++) {
    await tester.pump(const Duration(milliseconds: 100));
  }
}
