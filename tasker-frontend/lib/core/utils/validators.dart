class Validators {
  static String? validateEmail(String? value) {
    if (value == null || value.isEmpty) return 'Email is required';
    final regex = RegExp(r'^[^@]+@[^@]+\.[^@]+');
    if (!regex.hasMatch(value)) return 'Enter a valid email';
    return null;
  }

  static String? validatePassword(String? value) {
    if (value == null || value.isEmpty) return 'Password is required';
    if (value.length < 8) return 'Password must be at least 8 characters';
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
