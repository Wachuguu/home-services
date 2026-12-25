import 'dart:convert';
import 'dart:typed_data';

import 'package:dio/dio.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_secure_storage/flutter_secure_storage.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:tasker_frontend/app/app.dart';
import 'package:tasker_frontend/core/location/location.dart';
import 'package:tasker_frontend/core/network/dio_client.dart';
import 'package:tasker_frontend/core/photos/photos.dart';

/// A job as the server shows it to its client, before a provider is chosen.
const testJob = <String, dynamic>{
  'id': 'j1', 'status': 'REQUESTED', 'serviceId': 1, 'service': 'House cleaning', 'pricingType': 'FIXED', 'size': '1 bedroom',
  'startsAt': '2027-01-06T07:00:00Z', 'area': 'Ongata Rongai', 'estate': 'Olekasasi', 'landmark': 'Blue gate',
  'client': {'id': 'u1', 'name': 'Amina'}, 'steps': ['CHOOSE_PROVIDER', 'CANCEL'],
};

/// A provider's application as an admin sees it.
const adminDetails = <String, dynamic>{
  'provider': {'providerId': 'p9', 'fullName': 'Mary Atieno', 'phoneNumber': '+254711000005', 'status': 'PENDING', 'submittedAt': '2027-01-03T07:00:00Z', 'suspended': false},
  'phoneVerified': true, 'photos': ['ID_BACK', 'ID_FRONT', 'SELFIE'], 'openJobs': 0,
  'referees': [{'name': 'J. Otieno', 'phoneNumber': '+254711000006'}, {'name': 'P. Njeri', 'phoneNumber': '+254711000007'}],
  'services': [{'name': 'House cleaning, 1 bedroom', 'priceKes': 2500}],
};

/// The smallest possible picture.
final onePixel = base64Decode('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==');

/// Answers the app's requests the way the real server does, and can lose the signal.
class FakeServer implements HttpClientAdapter {
  bool offline = false;

  /// The request arrives, but its answer gets lost on the way back.
  bool loseJobAnswers = false;
  bool sessionEnded = false;
  bool phoneVerified = true;
  String role = 'CLIENT';
  bool approved = true;
  Map<String, dynamic> application = {'status': 'NONE', 'photos': []};
  Map<String, dynamic>? job;
  Map<String, dynamic>? choiceRefusal;
  Map<String, dynamic>? paymentRefusal;
  bool losePaymentAnswers = false;
  List<Map<String, dynamic>> payments = [];
  List<Map<String, dynamic>> refunds = [];
  Map<String, dynamic>? contact;

  /// The start code of the job, and what the phone says about where it is.
  String? code;
  Map<String, dynamic>? place;
  int _wrongCodes = 0;
  Map<String, dynamic>? cancelCost;
  Map<String, dynamic>? cancelRefusal;

  /// The shopping list, and an answer to refuse the report "nobody is here".
  List<Map<String, dynamic>> shopping = [];
  Map<String, dynamic>? reportRefusal;
  /// Answers for pages without a place of their own, by address.
  Map<String, Object> pages = {};

  /// The job after a step such as "quote", and an answer to refuse the next step.
  Map<String, Map<String, dynamic>> after = {};
  Map<String, dynamic>? stepRefusal;
  List<Map<String, dynamic>>? prices;
  List<Map<String, dynamic>> providers = [
    {'providerId': 'p1', 'name': 'Mary', 'rating': 4.8, 'reviews': 12, 'distanceKm': 2, 'priceKes': 2500}
  ];
  Map<String, dynamic>? loginAnswer;
  String access = 'access-1';
  String refresh = 'refresh-1';
  int renewals = 0;
  final List<RequestOptions> requests = [];

  Iterable<RequestOptions> to(String path) => requests.where((r) => r.path == path);

  /// From now on the access token the app holds is too old.
  void expireAccess() => access = 'access-${renewals + 2}';

  Map<String, dynamic> get _loggedIn =>
      {'accessToken': access, 'refreshToken': refresh, 'userId': 'u1', 'role': role, 'fullName': 'Amina'};

  @override
  Future<ResponseBody> fetch(RequestOptions options, Stream<Uint8List>? body, Future<void>? cancel) async {
    requests.add(options);
    await Future<void>.delayed(const Duration(milliseconds: 5));
    if (loseJobAnswers && options.method == 'POST' && options.path == 'jobs') {
      throw DioException.connectionError(requestOptions: options, reason: 'no signal');
    }
    if (offline) throw DioException.connectionError(requestOptions: options, reason: 'no signal');
    switch (options.path) {
      case 'services':
        return _json(200, [
          {'id': 1, 'name': 'House cleaning', 'description': 'Your home cleaned', 'iconName': 'cleaning', 'fromKes': 1000, 'pricingType': 'FIXED',
            'sizes': [{'id': 7, 'name': '1 bedroom', 'expectedHours': 3}], 'questions': []}
        ]);
      case 'support':
        return _json(200, {'phone': '0722 123 456'});
      case 'areas':
        return _json(200, [{'id': 1, 'name': 'Ongata Rongai'}]);
      case 'auth/login':
        if (loginAnswer != null) return _json(202, loginAnswer!);
        sessionEnded = false;
        return _json(200, _loggedIn);
      case 'auth/login/code':
      case 'auth/register':
      case 'demo/start':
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
    if (options.method == 'GET' && pages[options.path] != null) return _json(200, pages[options.path]!);
    switch ((options.method, options.path)) {
      case ('PUT', 'me/payout-number'):
        return ResponseBody.fromString('', options.data['code'] == null ? 202 : 200);
      case ('POST', 'me/payout-number/lost'):
        return ResponseBody.fromString('', (options.data as FormData).fields.any((f) => f.key == 'code') ? 200 : 202);
      case ('GET', 'me'):
        return _json(200, {'id': 'u1', 'fullName': 'Amina', 'phoneNumber': '+254711000001', 'role': role, 'isAvailable': true, 'approved': approved, 'phoneVerified': phoneVerified, 'rating': 0, 'totalReviews': 0});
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
        return _json(201, testJob);
      case ('GET', 'me/requests'):
      case ('GET', 'jobs'):
        return _json(200, [if (job != null) job]);
      case ('GET', 'jobs/j1'):
      case ('POST', 'jobs/j1/accept'):
        return _json(200, job ?? testJob);
      case ('GET', 'jobs/j1/providers'):
        return _json(200, providers);
      case ('POST', 'jobs/j1/invitations'):
        return choiceRefusal != null ? _json(409, choiceRefusal!) : _json(200, job ?? testJob);
      case ('GET', 'jobs/j1/payments'):
        final change = job?['work']?['change'];
        final due = job?['status'] == 'ACCEPTED' ? 2500 : change?['status'] == 'APPROVED' ? change['dueKes'] : null;
        return _json(200, {'chargeId': due == null ? null : 'c1', 'dueKes': due, 'testMode': true, 'payments': payments});
      case ('POST', 'jobs/j1/payments'):
        if (losePaymentAnswers) throw DioException.connectionError(requestOptions: options, reason: 'no signal');
        if (paymentRefusal != null) return _json(503, paymentRefusal!);
        payments = [
          {'id': 'p2', 'chargeId': 'c1', 'state': 'ENTER_PIN', 'amountKes': 2500, 'phoneNumber': options.data['phoneNumber'], 'reason': null, 'receipt': null},
          ...payments
        ];
        return _json(202, payments.first);
      case ('GET', 'jobs/j1/refunds'):
        return _json(200, refunds);
      case ('GET', 'jobs/j1/code'):
        return code == null ? _json(409, {'code': 'NO_CODE', 'message': 'No code.'}) : _json(200, {'code': code!});
      case ('GET', 'jobs/j1/cancel-preview'):
        return _json(200, cancelCost!);
      case ('POST', 'jobs/j1/cancel'):
        return cancelRefusal != null ? _json(409, cancelRefusal!) : _json(200, job!);
      case ('POST', 'jobs/j1/arrive'):
        if (options.data['code'] != code) {
          _wrongCodes++;
          final message = 'That code is not right. You have ${5 - _wrongCodes} tries left. Ask the client to read it again.';
          return _json(400, {'code': 'INVALID_INPUT', 'message': message, 'fields': {'code': message}});
        }
        if (options.data['location'] == null && options.data['withoutLocation'] != true) {
          return _json(409, {'code': 'LOCATION_MISSING', 'message': 'We could not see where you are. Turn on location and try again.'});
        }
        return _json(200, job!);
      case ('POST', 'jobs/j1/client-not-available'):
        if (options.data['location'] == null && options.data['withoutLocation'] != true) {
          return _json(409, {'code': 'LOCATION_MISSING', 'message': 'We could not see where you are. Turn on location and try again.'});
        }
        return _json(200, job!);
      case ('POST', 'jobs/j1/client-not-available/submit'):
        return reportRefusal != null ? _json(409, reportRefusal!) : _json(200, job!);
      case ('GET', 'jobs/j1/shopping-list'):
        return _json(200, _shoppingList);
      case ('PUT', 'jobs/j1/shopping-list'):
        shopping = [for (final (i, line) in (options.data['items'] as List).indexed) {'id': 's$i', ...line as Map<String, dynamic>, 'bought': false}];
        return _json(200, _shoppingList);
      case ('PATCH', final path) when path.startsWith('jobs/j1/shopping-list/'):
        shopping = [for (final line in shopping) path.endsWith('/${line['id']}') ? {...line, 'bought': options.data['bought']} : line];
        return _json(200, _shoppingList);
      case ('POST', 'jobs/j1/client-not-available/call-tapped'):
      case ('POST', 'jobs/j1/client-not-available/answer'):
      case ('POST', 'jobs/j1/no-show'):
      case ('POST', 'jobs/j1/set-off'):
        return _json(200, job!);
      case ('POST', 'jobs/j1/work-area-photos'):
        return _json(201, {'id': 'w1'});
      case ('GET', 'jobs/j1/contact'):
        return contact == null ? _json(409, {'code': 'CONTACT_CLOSED', 'message': 'Closed.'}) : _json(200, contact!);
      case ('GET', 'me/prices'):
        return _json(200, prices ?? [
          {'serviceId': 1, 'service': 'House cleaning', 'pricingType': 'FIXED', 'sizeId': 7, 'size': '1 bedroom', 'minKes': 1500, 'maxKes': 4200, 'priceKes': null},
          {'serviceId': 2, 'service': 'Cleaning help', 'pricingType': 'HOURLY', 'sizeId': null, 'size': null, 'minKes': 250, 'maxKes': 600, 'priceKes': 350},
        ]);
      case ('GET', 'me/application'):
        return _json(200, application);
      case ('POST', 'me/application/files'):
        application = {...application, 'photos': [...application['photos'], options.queryParameters['kind']]};
        return ResponseBody.fromString('', 204);
      case ('POST', 'me/application'):
        application = {...application, 'status': 'PENDING'};
        return ResponseBody.fromString('', 201);
      case ('POST', 'jobs/j1/photos'):
        return loseJobAnswers ? _json(500, {}) : _json(201, {'id': 'x1'});
      case ('PATCH', 'jobs/j1'):
        return _json(200, job ?? testJob);
      case ('GET', 'admin/queue'):
        return _json(200, [{'kind': 'APPLICATION', 'group': 'PEOPLE', 'id': 'p9', 'name': 'Mary Atieno', 'dueAt': '2027-01-04T07:00:00Z'}]);
      case ('GET', 'admin/providers/p9'):
        return _json(200, adminDetails);
      case ('GET', 'admin/settings'):
        return _json(200, [{'key': 'late_cancel_kes', 'description': 'Late cancellation fee, KES', 'value': 300, 'startingValue': 300, 'lowest': 150, 'highest': 600}]);
      case ('GET', final path) when path.contains('/files/') || path.contains('/photos/'):
        return ResponseBody.fromBytes(onePixel, 200, headers: {Headers.contentTypeHeader: ['image/png']});
      case ('POST', final path) when path.startsWith('jobs/j1/'):
        if (stepRefusal != null) return _json(409, stepRefusal!);
        job = after[path.substring('jobs/j1/'.length)] ?? job;
        return _json(200, job!);
      default:
        return _json(200, []);
    }
  }

  Map<String, dynamic> get _shoppingList =>
      {'warning': 'Pay the shop directly. Cash you give the provider for materials is not protected.', 'items': shopping};

  static ResponseBody _json(int status, Object body) => ResponseBody.fromString(jsonEncode(body), status,
      headers: {Headers.contentTypeHeader: [Headers.jsonContentType]});

  @override
  void close({bool force = false}) {}
}

/// This phone is already logged in.
void savedLogin({String role = 'CLIENT', bool approved = true}) => FlutterSecureStorage.setMockInitialValues({
      'refresh_token': 'refresh-1',
      'device_id': 'd1',
      'user': jsonEncode({'id': 'u1', 'fullName': 'Amina', 'phoneNumber': '+254711000001', 'role': role, 'isAvailable': true, 'approved': approved}),
    });

/// The text field with this name above it.
Finder field(String label) => find.byKey(ValueKey(label));

/// Opens the login page from the welcome page.
Future<void> goToLogin(WidgetTester tester) async {
  await tester.tap(find.text('I already have an account'));
  await wait(tester, steps: 6);
}

/// Fills in the booking form for a one-bedroom home tomorrow at 9:00. The test phone gives no location.
Future<void> fillBooking(WidgetTester tester) async {
  if (find.text('Choose an area instead').evaluate().isNotEmpty) {
    await tester.tap(find.text('Choose an area instead'));
    await wait(tester, steps: 5);
  }
  await tester.tap(find.text('1 bedroom'));
  await tester.tap(find.text('Choose a day and time'));
  await wait(tester, steps: 5);
  await tester.tap(find.text('OK'));
  await wait(tester, steps: 5);
  await tester.tap(find.text('OK'));
  await wait(tester, steps: 5);
  await tester.enterText(field('Estate'), 'Olekasasi');
  await tester.enterText(field('Landmark'), 'Blue gate');
  await tester.ensureVisible(find.text('See who can come'));
  await wait(tester, steps: 3);
  await tester.tap(find.text('See who can come'));
  await wait(tester);
}

/// Opens the whole app on the fake server.
Future<ProviderContainer> openApp(WidgetTester tester, FakeServer server, {Size size = const Size(540, 1200)}) async {
  tester.view.physicalSize = size * 2;
  tester.view.devicePixelRatio = 2;
  addTearDown(tester.view.reset);
  final container = ProviderContainer(overrides: [
    httpAdapterProvider.overrideWithValue(server),
    photoPickerProvider.overrideWithValue((_) async => onePixel),
    placeFinderProvider.overrideWithValue(() async => server.place == null ? null : Place.fromJson(server.place!)),
  ]);
  addTearDown(container.dispose);
  await tester.pumpWidget(UncontrolledProviderScope(container: container, child: const HomeServicesApp()));
  await wait(tester);
  return container;
}

/// Some things keep moving, such as a loading circle, so wait a fixed time instead of waiting for stillness.
Future<void> wait(WidgetTester tester, {int steps = 15}) async {
  for (var i = 0; i < steps; i++) {
    await tester.pump(const Duration(milliseconds: 100));
  }
}
