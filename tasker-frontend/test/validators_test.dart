import 'package:flutter_test/flutter_test.dart';
import 'package:tasker_frontend/core/utils/validators.dart';

/// What the sign-up form accepts.
void main() {
  test('every common way to write a Kenyan mobile number gives the same number', () {
    for (final typed in ['0712345678', '712345678', '254712345678', '+254 712 345 678', '0712-345-678']) {
      expect(Validators.kenyanPhone(typed), '+254712345678', reason: typed);
    }
    expect(Validators.kenyanPhone('0110 123 456'), '+254110123456');
  });

  test('anything else is refused with an example', () {
    for (final typed in ['', '12345', '0212345678', '+14155550123', '07123456789', 'abc']) {
      expect(Validators.kenyanPhone(typed), isNull, reason: typed);
      expect(Validators.validatePhone(typed), isNotNull, reason: typed);
    }
  });
}
