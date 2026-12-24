import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import '../../../../core/constants/api_endpoints.dart';
import '../../../../core/network/api_error.dart';
import '../../../../core/network/dio_client.dart';
import '../../../auth/presentation/controllers/auth_controller.dart';
import '../../domain/payment.dart';

final paymentRemoteDsProvider = Provider<PaymentRemoteDs>((ref) => PaymentRemoteDs(ref.watch(dioClientProvider)));

final paymentsProvider = FutureProvider.autoDispose.family<PaymentOverview, String>((ref, jobId) {
  ref.watch(userIdProvider);
  return ref.read(paymentRemoteDsProvider).payments(jobId);
});

final refundsProvider = FutureProvider.autoDispose.family<List<Refund>, String>((ref, jobId) {
  ref.watch(userIdProvider);
  return ref.read(paymentRemoteDsProvider).refunds(jobId);
});

class PaymentRemoteDs {
  PaymentRemoteDs(this._dio);

  final Dio _dio;

  /// Asks M-Pesa to send a prompt to this phone. No amount: the server knows the agreed price.
  /// The same [key] never sends a second prompt, so a retry after a lost answer is safe.
  Future<void> ask(String jobId, {required String chargeId, required String phone, required String key}) =>
      _try(() => _dio.post(ApiEndpoints.payments(jobId),
          data: {'chargeId': chargeId, 'phoneNumber': phone}, options: Options(headers: {'Idempotency-Key': key})));

  Future<PaymentOverview> payments(String jobId) async =>
      PaymentOverview.fromJson((await _try(() => _dio.get(ApiEndpoints.payments(jobId)))).data);

  Future<List<Refund>> refunds(String jobId) async =>
      [for (final refund in (await _try(() => _dio.get(ApiEndpoints.refunds(jobId)))).data as List) Refund.fromJson(refund)];

  static Future<T> _try<T>(Future<T> Function() call) async {
    try {
      return await call();
    } on DioException catch (e) {
      throw ApiError.from(e);
    }
  }
}
