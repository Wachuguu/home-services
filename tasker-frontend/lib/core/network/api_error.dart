import 'package:dio/dio.dart';

/// What went wrong, in words for people. The server writes the message (see docs/API.md).
class ApiError implements Exception {
  const ApiError(this.message, {this.code, this.fields = const {}, this.offline = false});

  factory ApiError.from(Object error) {
    if (error is ApiError) return error;
    if (error is! DioException) return const ApiError('Something went wrong. Please try again.');
    final data = error.response?.data;
    if (data is Map && data['message'] != null) {
      return ApiError(data['message'].toString(),
          code: data['code']?.toString(),
          fields: {for (final field in (data['fields'] as Map? ?? {}).entries) '${field.key}': '${field.value}'});
    }
    if (error.response != null) return const ApiError('Something went wrong on our side. Please try again.');
    if (error.type == DioExceptionType.unknown && error.message != null) return ApiError(error.message!);
    return const ApiError('No connection. Check your internet and try again.', offline: true);
  }

  final String message;
  final String? code;
  final Map<String, String> fields;

  /// The server gave no answer at all.
  final bool offline;

  @override
  String toString() => message;
}
