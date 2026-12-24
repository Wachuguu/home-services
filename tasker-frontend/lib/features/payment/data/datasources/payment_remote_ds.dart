import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import '../../../../core/constants/api_endpoints.dart';
import '../../../../core/network/api_error.dart';
import '../../../../core/network/dio_client.dart';

final paymentRemoteDsProvider = Provider<PaymentRemoteDs>((ref) => PaymentRemoteDs(ref.watch(dioClientProvider)));

class PaymentRemoteDs {
  PaymentRemoteDs(this._dio);

  final Dio _dio;

  /// Asks M-Pesa to send a prompt to this phone. No amount: the server knows the agreed price.
  /// Success means "the prompt was sent", never "paid".
  Future<void> askForPayment(String jobId, String phoneNumber) async {
    try {
      await _dio.post(ApiEndpoints.initiatePayment, data: {'jobId': jobId, 'phoneNumber': phoneNumber});
    } on DioException catch (e) {
      throw ApiError.from(e);
    }
  }
}
