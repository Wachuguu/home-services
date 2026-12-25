import 'package:flutter_riverpod/flutter_riverpod.dart';
import '../../core/constants/api_endpoints.dart';
import '../../core/network/dio_client.dart';
import '../auth/presentation/controllers/auth_controller.dart';
import '../provider/presentation/provider_data.dart' show ask;

/// What a provider earned. Paid = refund + commission + what the provider gets.
class Earnings {
  final int sentKes, sentJobs, newNumberHours;

  /// Partly hidden, for example "0744 ••• 444".
  final String payoutNumber;

  /// After a new number: nothing is sent before this.
  final DateTime? payoutsFrom;

  /// The old number was lost, and our team compares the ID.
  final bool numberIsChecked;
  final List<Earning> jobs;

  Earnings.fromJson(Map<String, dynamic> json)
      : sentKes = json['sentThisMonthKes'],
        sentJobs = json['sentThisMonthJobs'],
        newNumberHours = json['newNumberHours'],
        payoutNumber = json['payoutNumber'],
        payoutsFrom = _time(json['payoutsFrom']),
        numberIsChecked = json['numberIsChecked'],
        jobs = [for (final line in json['jobs']) Earning.fromJson(line)];

  Earning? of(String jobId) => jobs.where((job) => job.jobId == jobId).firstOrNull;

  static DateTime? _time(Object? text) => text == null ? null : DateTime.parse(text as String);
}

class Earning {
  final String jobId, title;
  final int paidKes, refundKes, commissionKes, youGetKes;

  /// WAITING_FOR_CLIENT, UNDER_REVIEW, NEW_NUMBER, ON_ITS_WAY, DELAYED or SENT.
  final String state;
  final DateTime? until;
  final String? receipt;
  final bool newProvider;

  Earning.fromJson(Map<String, dynamic> json)
      : jobId = json['jobId'],
        title = [json['service'], if (json['size'] != null) json['size'], if (json['hours'] != null) '${json['hours']} hours'].join(', '),
        paidKes = json['paidKes'],
        refundKes = json['refundKes'],
        commissionKes = json['commissionKes'],
        youGetKes = json['youGetKes'],
        state = json['state'],
        until = Earnings._time(json['until']),
        receipt = json['receipt'],
        newProvider = json['newProvider'];
}

final earningsProvider = FutureProvider.autoDispose<Earnings>((ref) async {
  ref.watch(userIdProvider);
  return Earnings.fromJson((await ask(() => ref.read(dioClientProvider).get(ApiEndpoints.earnings))).data);
});
