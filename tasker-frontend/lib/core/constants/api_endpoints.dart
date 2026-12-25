import 'package:flutter/foundation.dart';

/// Every address the app uses on the server (docs/API.md).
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
  static String jobById(String id) => 'jobs/$id';
  static String jobAction(String id, String action) => 'jobs/$id/$action';
  static String providers(String id) => 'jobs/$id/providers';
  static String invitations(String id) => 'jobs/$id/invitations';
  static String questions(String id) => 'jobs/$id/questions';
  static const String requests = 'me/requests';
  static const String availability = 'me/availability';
  static const String areas = 'areas';
  static String photos(String jobId) => 'jobs/$jobId/photos';

  static const String myPrices = 'me/prices';
  static const String application = 'me/application';
  static const String applicationFiles = 'me/application/files';

  static const String support = 'support';
  static const String earnings = 'me/earnings';
  static const String payoutNumber = 'me/payout-number';
  static const String payoutNumberLost = 'me/payout-number/lost';

  static const String adminQueue = 'admin/queue';
  static const String adminApprovals = 'admin/approvals';
  static String adminCase(String id) => 'admin/cases/$id';
  static String adminJob(String id) => 'admin/jobs/$id';
  static String adminPayoutNumber(String id) => 'admin/payout-numbers/$id';

  static const String adminProviders = 'admin/providers';
  static const String adminSettings = 'admin/settings';

  static String payments(String jobId) => 'jobs/$jobId/payments';
  static String refunds(String jobId) => 'jobs/$jobId/refunds';
  static String code(String jobId) => 'jobs/$jobId/code';
  static String shoppingList(String jobId) => 'jobs/$jobId/shopping-list';
  static String workAreaPhotos(String jobId) => 'jobs/$jobId/work-area-photos';
  static String contact(String jobId) => 'jobs/$jobId/contact';
}
