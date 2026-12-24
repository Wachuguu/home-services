/// What the server knows about paying for one job. [chargeId] and [dueKes] are empty when nothing has to be paid.
class PaymentOverview {
  final String? chargeId;
  final int? dueKes;
  final bool testMode;
  final List<Payment> payments;

  PaymentOverview.fromJson(Map<String, dynamic> json)
      : chargeId = json['chargeId'],
        dueKes = json['dueKes'],
        testMode = json['testMode'] ?? false,
        payments = [for (final p in json['payments'] ?? []) Payment.fromJson(p)];

  Payment? get newest => payments.firstOrNull;
}

/// One request to M-Pesa. [state] is SENDING, ENTER_PIN, CHECKING, REVIEW, PAID or FAILED.
class Payment {
  final String chargeId;
  final String state;
  final int amountKes;
  final String phone;
  final String? receipt;
  final String? reason;

  Payment.fromJson(Map<String, dynamic> json)
      : chargeId = json['chargeId'] ?? '',
        state = json['state'],
        amountKes = json['amountKes'],
        phone = json['phoneNumber'],
        receipt = json['receipt'],
        reason = json['reason'];

  /// M-Pesa's result is not known yet, so nobody should pay again.
  bool get isOpen => state != 'PAID' && state != 'FAILED';
}

/// Money on its way back. [state] is WAITING, SENT, DELAYED or DONE.
class Refund {
  final String state;
  final int amountKes;
  final String phone;
  final String? receipt;

  Refund.fromJson(Map<String, dynamic> json)
      : state = json['state'],
        amountKes = json['amountKes'],
        phone = json['phoneNumber'],
        receipt = json['receipt'];
}
