import 'package:flutter/foundation.dart';

class ApiEndpoints {
  static String get baseUrl {
    const envUrl = String.fromEnvironment('API_BASE_URL');
    if (envUrl.isNotEmpty) {
      return envUrl.endsWith('/') ? envUrl : '$envUrl/';
    }
    if (kReleaseMode) {
      // The website is served from the same address as the server.
      if (kIsWeb) return '/api/v1/';
      throw StateError('Build the app with --dart-define=API_BASE_URL=https://...');
    }
    // An Android emulator reaches this computer at 10.0.2.2.
    final host = !kIsWeb && defaultTargetPlatform == TargetPlatform.android ? '10.0.2.2' : 'localhost';
    return 'http://$host:8080/api/v1/';
  }
  
  static const String register = 'auth/register';
  static const String login = 'auth/login';
  static const String loginCode = 'auth/login/code';
  static const String refresh = 'auth/refresh';
  static const String logout = 'auth/logout';
  static const String passwordReset = 'auth/password-reset';
  static const String passwordResetConfirm = 'auth/password-reset/confirm';

  static const String me = 'me';
  static const String phoneCode = 'me/phone/code';
  static const String phoneVerify = 'me/phone/verify';
  
  static const String categories = 'services';
  
  static const String jobs = 'jobs';
  static const String myJobs = 'jobs/my-jobs';
  
  static String jobById(String id) => 'jobs/$id';
  static String matchProvider(String id) => 'jobs/$id/match';
  static String startJob(String id) => 'jobs/$id/start';
  static String completeJob(String id) => 'jobs/$id/complete';
  static String cancelJob(String id) => 'jobs/$id/cancel';
  
  static const String nearbyProviders = 'providers/nearby';
  
  static const String initiatePayment = 'payments/initiate';
  static String paymentByJobId(String jobId) => 'payments/$jobId';
}
