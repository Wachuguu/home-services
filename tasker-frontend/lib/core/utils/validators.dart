import 'package:flutter/widgets.dart';

class Validators {
  /// The server also refuses common passwords. There are no rules about symbols.
  static String? validateNewPassword(String? value) {
    if (value == null || value.characters.length < 10) return 'Use at least 10 characters. A few words together work well.';
    return null;
  }

  /// Accepts 0712 345 678, 712345678, 254712345678 and +254712345678.
  /// Returns +254712345678, or null if it is not a Kenyan mobile number.
  static String? kenyanPhone(String? value) {
    final digits = (value ?? '').replaceAll(RegExp(r'[\s()-]'), '');
    final match = RegExp(r'^(?:\+?254|0)?([17]\d{8})$').firstMatch(digits);
    return match == null ? null : '+254${match.group(1)}';
  }

  static String? validatePhone(String? value) {
    if (value == null || value.trim().isEmpty) return 'Phone number is required';
    if (kenyanPhone(value) == null) return 'Enter a Kenyan mobile number, for example 0712 345 678';
    return null;
  }

  static String? validateRequired(String? value, String fieldName) {
    if (value == null || value.isEmpty) return '$fieldName is required';
    return null;
  }
}

/// "0712 ••• 678", when others may see the screen.
String maskedPhone(String phone) {
  final parts = localPhone(phone).split(' ');
  return parts.length == 3 ? '${parts[0]} ••• ${parts[2]}' : phone;
}

/// "0712 345 678", the way people in Kenya write it.
String localPhone(String phone) {
  final full = Validators.kenyanPhone(phone);
  if (full == null) return phone;
  final n = '0${full.substring(4)}';
  return '${n.substring(0, 4)} ${n.substring(4, 7)} ${n.substring(7)}';
}
