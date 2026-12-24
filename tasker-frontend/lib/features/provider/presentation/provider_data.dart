import 'package:dio/dio.dart';
import 'package:flutter/widgets.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import '../../../core/constants/api_endpoints.dart';
import '../../../core/network/api_error.dart';
import '../../../core/network/dio_client.dart';
import '../../auth/presentation/controllers/auth_controller.dart';

/// One thing a provider can put a price on, with the range an admin allows.
class PriceLine {
  PriceLine.fromJson(Map<String, dynamic> json)
      : serviceId = json['serviceId'],
        service = json['service'],
        pricingType = json['pricingType'],
        sizeId = json['sizeId'],
        size = json['size'],
        minKes = json['minKes'],
        maxKes = json['maxKes'],
        priceKes = json['priceKes'];

  final int serviceId, minKes, maxKes;
  final String service, pricingType;
  final int? sizeId, priceKes;
  final String? size;

  String get name => size ?? (pricingType == 'HOURLY' ? '1 hour' : 'Call-out fee');
}

/// The provider's own application. NONE means that nothing was sent yet.
typedef Application = ({String status, String? reason, Set<String> photos});

final pricesProvider = FutureProvider.autoDispose<List<PriceLine>>((ref) async {
  if (ref.watch(userIdProvider) == null) return [];
  final answer = await ask(() => ref.read(dioClientProvider).get(ApiEndpoints.myPrices));
  return [for (final line in answer.data) PriceLine.fromJson(line)];
});

final applicationProvider = FutureProvider.autoDispose<Application>((ref) async {
  ref.watch(userIdProvider);
  final data = (await ask(() => ref.read(dioClientProvider).get(ApiEndpoints.application))).data;
  return (status: data['status'] as String, reason: data['reason'] as String?, photos: {...List<String>.from(data['photos'] ?? [])});
});

/// Every failure becomes words for people.
Future<T> ask<T>(Future<T> Function() call) async {
  try {
    return await call();
  } on DioException catch (e) {
    throw ApiError.from(e);
  }
}

/// What a provider typed next to each line. An empty line means "I do not offer this".
class PriceInputs {
  final Map<PriceLine, TextEditingController> fields = {};

  TextEditingController of(PriceLine line) =>
      fields.entries.where((e) => e.key.serviceId == line.serviceId && e.key.sizeId == line.sizeId).firstOrNull?.value ??
      (fields[line] = TextEditingController(text: line.priceKes?.toString() ?? ''));

  static int? read(String text) => int.tryParse(text.replaceAll(RegExp(r'[,\s]'), ''));

  /// Checks one field. The server checks again.
  static bool allowed(PriceLine line, String text) {
    if (text.trim().isEmpty) return true;
    final price = read(text);
    return price != null && price >= line.minKes && price <= line.maxKes;
  }

  bool get valid => fields.entries.every((e) => allowed(e.key, e.value.text));

  List<Map<String, dynamic>> get body => [
        for (final MapEntry(key: line, value: field) in fields.entries)
          if (read(field.text) case final price?) {'serviceId': line.serviceId, 'sizeId': line.sizeId, 'priceKes': price}
      ];

  void dispose() {
    for (final field in fields.values) {
      field.dispose();
    }
  }
}
