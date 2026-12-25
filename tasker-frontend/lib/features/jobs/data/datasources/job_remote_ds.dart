import 'dart:typed_data';

import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import '../../../../core/constants/api_endpoints.dart';
import '../../../../core/location/location.dart';
import '../../../../core/network/api_error.dart';
import '../../../../core/network/dio_client.dart';
import '../../../../core/photos/photos.dart';
import '../../domain/models/job.dart';
import '../../domain/models/provider_match.dart';

final jobRemoteDsProvider = Provider<JobRemoteDs>((ref) => JobRemoteDs(ref.watch(dioClientProvider)));

/// Everything the app asks the server about jobs. Every failure is an [ApiError] with words for people.
class JobRemoteDs {
  JobRemoteDs(this._dio);

  final Dio _dio;

  /// The same [key] never makes a second job, so a retry after a lost answer is safe.
  Future<Job> request(Map<String, dynamic> body, String key) => _job('POST', ApiEndpoints.jobs, body: body, key: key);

  /// Only answered for a paid job. The server records each look.
  Future<Contact> contact(String id) async => Contact.fromJson((await _call('GET', ApiEndpoints.contact(id))).data);

  Future<Job> job(String id) => _job('GET', ApiEndpoints.jobById(id));

  Future<List<Job>> mine() => _list(ApiEndpoints.jobs, Job.fromJson);

  /// Requests waiting for this provider's answer.
  Future<List<Job>> requests() => _list(ApiEndpoints.requests, Job.fromJson);

  Future<List<ProviderMatch>> providers(String id) => _list(ApiEndpoints.providers(id), ProviderMatch.fromJson);

  /// [shownPrice] is what the client saw. The server refuses if it changed.
  Future<Job> choose(String id, String providerId, int shownPrice) =>
      _job('POST', ApiEndpoints.invitations(id), body: {'providerId': providerId, 'shownPrice': shownPrice});

  /// Another size or time, while nobody is being asked.
  Future<Job> change(String id, Map<String, dynamic> body) => _job('PATCH', ApiEndpoints.jobById(id), body: body);

  Future<void> addPhoto(String id, Uint8List photo) => sendPhoto(_dio, ApiEndpoints.photos(id), photo);

  Future<void> removePhoto(String id, String photoId) => _call('DELETE', '${ApiEndpoints.photos(id)}/$photoId');

  Future<void> takeRequestBack(String id) => _call('DELETE', '${ApiEndpoints.invitations(id)}/current');

  /// A step that needs nothing else, such as accept, no-show or more-work.
  Future<void> act(String id, String action) => _call('POST', ApiEndpoints.jobAction(id, action));

  // ---- the visit

  /// For the client only. Null when there is none (any more).
  Future<String?> code(String id) async {
    try {
      return (await _call('GET', ApiEndpoints.code(id))).data['code'];
    } on ApiError catch (e) {
      if (e.code == 'NO_CODE') return null;
      rethrow;
    }
  }

  Future<void> setOff(String id, Place? place) => _call('POST', ApiEndpoints.jobAction(id, 'set-off'), body: {'location': place?.toJson()});

  Future<void> arrive(String id, String code, Place? place, {required bool withoutLocation}) => _call('POST', ApiEndpoints.jobAction(id, 'arrive'),
      body: {'code': code, 'location': place?.toJson(), 'withoutLocation': withoutLocation});

  Future<void> addWorkAreaPhoto(String id, Uint8List photo) => sendPhoto(_dio, ApiEndpoints.workAreaPhotos(id), photo);

  Future<CancelCost> cancelCost(String id) async => CancelCost.fromJson((await _call('GET', ApiEndpoints.jobAction(id, 'cancel-preview'))).data);

  /// [shownRefund] is what the client saw. The server refuses if it changed.
  Future<void> cancel(String id, {int? shownRefund, bool providerAskedMe = false}) =>
      _call('POST', ApiEndpoints.jobAction(id, 'cancel'), body: {'shownRefund': shownRefund, if (providerAskedMe) 'providerAskedMe': true});

  /// The provider is at the door and nobody opens. The client gets an SMS.
  Future<void> nobodyHere(String id, Place? place, {required bool withoutLocation}) => _call('POST', ApiEndpoints.jobAction(id, 'client-not-available'),
      body: {'location': place?.toJson(), 'withoutLocation': withoutLocation});

  Future<void> callTapped(String id) => _call('POST', ApiEndpoints.jobAction(id, 'client-not-available/call-tapped'));

  Future<void> reportNobodyHere(String id) => _call('POST', ApiEndpoints.jobAction(id, 'client-not-available/submit'));

  /// What the client says about that report. Only our team reads it.
  Future<void> answerReport(String id, String text) => _call('POST', ApiEndpoints.jobAction(id, 'client-not-available/answer'), body: {'text': text});

  // ---- the work

  /// The price for the labour, after looking at the job.
  Future<void> sendPrice(String id, int labour, String note) => _call('POST', ApiEndpoints.jobAction(id, 'quote'), body: {'labour': labour, if (note.isNotEmpty) 'note': note});

  Future<void> leaveWithoutPrice(String id, String text) => _call('POST', ApiEndpoints.jobAction(id, 'leave-without-quote'), body: {'text': text});

  /// Another size, more hours or more labour. The server works out the amount.
  Future<void> sendChange(String id, String type, {int? sizeId, int? hours, int? labour, String? reason, Uint8List? photo}) =>
      sendPhoto(_dio, ApiEndpoints.jobAction(id, 'changes'), photo,
          fields: {'type': type, if (sizeId != null) 'sizeId': '$sizeId', if (hours != null) 'hours': '$hours', if (labour != null) 'labour': '$labour', if (reason != null) 'reason': reason});

  Future<void> approve(String id, String changeId) => _call('POST', ApiEndpoints.jobAction(id, 'changes/$changeId/approve'));

  Future<void> takeBack(String id, String changeId) => _call('POST', ApiEndpoints.jobAction(id, 'changes/$changeId/withdraw'));

  /// [reason] and [visitConfirmed] are only for the price of the labour.
  Future<void> refuse(String id, String changeId, {String? reason, bool visitConfirmed = false}) =>
      _call('POST', ApiEndpoints.jobAction(id, 'changes/$changeId/decline'), body: {if (reason != null) ...{'reason': reason, 'visitConfirmed': visitConfirmed}});

  Future<void> suggestReturn(String id, DateTime time) => _call('POST', ApiEndpoints.jobAction(id, 'return-visit'), body: {'time': time.toUtc().toIso8601String()});

  /// [shown] is the time on the screen. The server refuses if it changed.
  Future<void> agreeToReturn(String id, DateTime shown) =>
      _call('POST', ApiEndpoints.jobAction(id, 'return-visit/accept'), body: {'time': shown.toUtc().toIso8601String()});

  /// A photo is always optional.
  Future<void> finish(String id, Uint8List? photo) => photo == null ? act(id, 'finish') : sendPhoto(_dio, ApiEndpoints.jobAction(id, 'finish'), photo);

  // ---- after the work

  /// [kind] is NOT_FINISHED, BROKEN, CASH, UNSAFE or OTHER. Only OTHER needs words.
  Future<void> reportProblem(String id, String kind, String words) =>
      _call('POST', ApiEndpoints.jobAction(id, 'problem'), body: {'kind': kind, if (words.isNotEmpty) 'reason': words});

  /// Words or one photo, so on weak data only the missing part is sent again.
  Future<void> tell(String id, {String? words, Uint8List? photo}) =>
      sendPhoto(_dio, ApiEndpoints.jobAction(id, 'evidence'), photo, fields: {if (words != null) 'text': words});

  Future<void> reportRequest(String id, String text) => _call('POST', ApiEndpoints.jobAction(id, 'report-request'), body: {'text': text});

  // ---- the shopping list

  Future<ShoppingList> shoppingList(String id) async => ShoppingList.fromJson((await _call('GET', ApiEndpoints.shoppingList(id))).data);

  Future<void> writeShoppingList(String id, List<ShoppingLine> lines) => _call('PUT', ApiEndpoints.shoppingList(id),
      body: {'items': [for (final line in lines) {'name': line.name, 'quantity': line.quantity}]});

  Future<void> tick(String id, String lineId, bool bought) => _call('PATCH', '${ApiEndpoints.shoppingList(id)}/$lineId', body: {'bought': bought});

  Future<void> ask(String id, String questionId) =>
      _call('POST', ApiEndpoints.questions(id), body: {'questionId': int.parse(questionId)});

  Future<void> answer(String id, String questionId, String answer) =>
      _call('POST', '${ApiEndpoints.questions(id)}/$questionId/answer', body: {'answer': answer});

  /// Areas we serve, for clients whose phone gives no location.
  Future<List<({int id, String name})>> areas() =>
      _list(ApiEndpoints.areas, (json) => (id: json['id'] as int, name: json['name'] as String));

  Future<Job> _job(String method, String path, {Object? body, String? key}) async =>
      Job.fromJson((await _call(method, path, body: body, key: key)).data);

  Future<List<T>> _list<T>(String path, T Function(Map<String, dynamic>) read) async =>
      [for (final item in (await _call('GET', path)).data as List) read(item)];

  Future<Response<dynamic>> _call(String method, String path, {Object? body, String? key}) async {
    try {
      return await _dio.request(path, data: body,
          options: Options(method: method, headers: {if (key != null) 'Idempotency-Key': key}));
    } on DioException catch (e) {
      throw ApiError.from(e);
    }
  }
}
